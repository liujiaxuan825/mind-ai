import { createRouter, createWebHistory, RouteRecordRaw } from 'vue-router'
import { useUserStore } from '@/stores/user'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/Login.vue'),
    meta: { title: '登录', requiresAuth: false }
  },
  {
    path: '/register',
    name: 'Register',
    component: () => import('@/views/Register.vue'),
    meta: { title: '注册', requiresAuth: false }
  },
  {
    path: '/',
    component: () => import('@/layout/index.vue'),
    redirect: '/chat',
    meta: { requiresAuth: true },
    children: [
      {
        path: 'chat',
        name: 'Chat',
        component: () => import('@/views/Chat.vue'),
        meta: { title: 'AI对话' }
      },
      {
        path: 'knowledge',
        name: 'Knowledge',
        component: () => import('@/views/Knowledge.vue'),
        meta: { title: '知识库管理' }
      },
      {
        path: 'knowledge/:kbId',
        name: 'KnowledgeDetail',
        component: () => import('@/views/Document.vue'),
        meta: { title: '文档管理' }
      },
      {
        path: 'search',
        name: 'Search',
        component: () => import('@/views/Search.vue'),
        meta: { title: '检索' }
      },
      {
        path: 'profile',
        name: 'Profile',
        component: () => import('@/views/Profile.vue'),
        meta: { title: '个人中心' }
      },
      {
        path: 'admin/role',
        name: 'RoleAdmin',
        component: () => import('@/views/admin/Role.vue'),
        meta: { title: '角色管理', requiresAdmin: true }
      },
      {
        path: 'admin/permission',
        name: 'PermissionAdmin',
        component: () => import('@/views/admin/Permission.vue'),
        meta: { title: '权限管理', requiresAdmin: true }
      },
      {
        path: 'admin/rbac',
        name: 'RbacAdmin',
        component: () => import('@/views/admin/Rbac.vue'),
        meta: { title: 'RBAC管理', requiresAdmin: true }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    redirect: '/chat'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(async (to, _from, next) => {
  const userStore = useUserStore()
  const token = localStorage.getItem('satoken')

  document.title = `${to.meta.title || 'Mind AI'} - 智能知识库系统`

  if (to.meta.requiresAuth !== false && !token) {
    next('/login')
  } else if (to.path === '/login' && token) {
    next('/')
  } else {
    if (token && !userStore.userInfo) {
      try {
        await userStore.fetchUserInfo()
      } catch (error) {
        userStore.logout()
        next('/login')
        return
      }
    }
    // 动态菜单：F5 刷新或直接进入需要权限的页面时，菜单是空的，主动拉一次
    if (token && (!userStore.menus || userStore.menus.length === 0)) {
      try {
        await userStore.fetchMenus()
      } catch (error) {
        // 菜单获取失败不拦截导航，让侧边栏显示为空即可
        console.warn('动态菜单加载失败，侧边栏可能为空:', error)
      }
    }
    if (to.meta.requiresAdmin && !userStore.isAdmin) {
      next('/chat')
      return
    }
    next()
  }
})

export default router
