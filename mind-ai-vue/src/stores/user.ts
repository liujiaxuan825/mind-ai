import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import type { UserVO, MenuVO } from '@/types'
import { getMe, userLogout, getMenus, userLogin } from '@/api/user'
import type { UserLoginDTO } from '@/types'

export const useUserStore = defineStore('user', () => {
  const token = ref<string>(localStorage.getItem('satoken') || '')
  const userInfo = ref<UserVO | null>(null)
  /** 动态菜单树（由后端按角色过滤返回） */
  const menus = ref<MenuVO[]>([])

  const isLoggedIn = computed(() => !!token.value)
  const isAdmin = computed(() => !!userInfo.value?.roleCodes?.includes('ADMIN'))

  const setToken = (newToken: string) => {
    token.value = newToken
    localStorage.setItem('satoken', newToken)
  }

  const setUserInfo = (info: UserVO) => {
    userInfo.value = info
  }

  const setMenus = (list: MenuVO[]) => {
    menus.value = list || []
  }

  /** 单独拉取菜单（进入layout或刷新时调用） */
  const fetchMenus = async () => {
    try {
      const list = await getMenus()
      setMenus(list)
      return list
    } catch (error) {
      console.error('获取用户菜单失败:', error)
      menus.value = []
      throw error
    }
  }

  const fetchUserInfo = async () => {
    try {
      const info = await getMe()
      userInfo.value = info
      return info
    } catch (error) {
      console.error('获取用户信息失败:', error)
      throw error
    }
  }

  /**
   * 登录并一次性初始化：token + 用户信息 + 动态菜单。
   * 登录返回里已有 menus；若前端需要强制刷新菜单可调用 fetchMenus。
   */
  const login = async (dto: UserLoginDTO) => {
    const resp = await userLogin(dto)
    setToken(resp.token)
    if (resp.userInfo) setUserInfo(resp.userInfo)
    if (resp.menus && resp.menus.length > 0) {
      setMenus(resp.menus)
    } else {
      // 兜底：登录没返回菜单（如旧版本后端/网关缓存），单独再拉一次
      try {
        await fetchMenus()
      } catch {
        // ignore: 侧边栏展示空即可
      }
    }
    return resp
  }

  const logout = async () => {
    try {
      await userLogout()
    } catch (error) {
      console.error('登出接口调用失败:', error)
    } finally {
      token.value = ''
      userInfo.value = null
      menus.value = []
      localStorage.removeItem('satoken')
    }
  }

  return {
    token,
    userInfo,
    menus,
    isLoggedIn,
    isAdmin,
    setToken,
    setUserInfo,
    setMenus,
    fetchUserInfo,
    fetchMenus,
    login,
    logout
  }
})
