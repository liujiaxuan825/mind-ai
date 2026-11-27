import request from '@/utils/request'
import type {
  UserLoginDTO,
  UserRegisterDTO,
  UserLoginVO,
  UserVO,
  UserAvatarDTO,
  MenuVO
} from '@/types'

/**
 * 用户登录
 * POST /user/login
 */
export const userLogin = (data: UserLoginDTO) => {
  return request<UserLoginVO>({
    url: '/user/login',
    method: 'POST',
    data
  })
}

/**
 * 用户注册
 * POST /user/register
 */
export const userRegister = (data: UserRegisterDTO) => {
  return request<void>({
    url: '/user/register',
    method: 'POST',
    data
  })
}

/**
 * 用户登出
 * POST /user/logout
 */
export const userLogout = () => {
  return request<void>({
    url: '/user/logout',
    method: 'POST'
  })
}

/**
 * 获取当前用户信息
 * GET /user/me
 */
export const getMe = () => {
  return request<UserVO>({
    url: '/user/me',
    method: 'GET'
  })
}

/**
 * 更新当前用户头像
 * POST /user/avatar
 */
export const updateAvatar = (avatarUrl: string) => {
  const data: UserAvatarDTO = { avatarUrl }
  return request<void>({
    url: '/user/avatar',
    method: 'POST',
    data
  })
}

/**
 * 用户列表（仅管理员）
 * GET /user/list
 */
export const listUsers = () => {
  return request<UserVO[]>({
    url: '/user/list',
    method: 'GET'
  })
}

/**
 * 获取当前登录用户的动态菜单树
 * GET /menu/mine
 * - 普通用户：AI对话 / 知识库 / 全局搜索 / 个人中心
 * - 管理员：多出"系统管理"目录（角色管理 / 权限管理 / RBAC管理）
 */
export const getMenus = () => {
  return request<MenuVO[]>({
    url: '/menu/mine',
    method: 'GET'
  })
}

// listMyPermissions 已移至 @/api/rbac，返回类型为 PermissionVO[]
