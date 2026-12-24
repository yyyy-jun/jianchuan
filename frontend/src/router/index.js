import { createRouter, createWebHistory, createWebHashHistory } from 'vue-router'
import { useUserStore } from '../stores/user'

// ========== 路由表 ==========
// meta.requiresAuth = true → 必须登录
// meta.requiresAdmin = true → 必须管理员
const routes = [
  {
    path: '/login',
    name: 'Login',
    component: () => import('../views/Login.vue'),
    meta: { title: '登录' }
  },
  {
    path: '/',
    component: () => import('../views/Main.vue'),
    meta: { requiresAuth: true, title: '简传' },
    children: [
      { path: '', redirect: '/chat' },
      {
        path: 'chat',
        name: 'Chat',
        component: () => import('../views/Chat.vue'),
        meta: { title: '聊天 / 传文件' }
      },
      {
        path: 'files',
        name: 'FileCenter',
        component: () => import('../views/FileCenter.vue'),
        meta: { title: '文件中心' }
      },
      {
        path: 'users',
        name: 'UserManage',
        component: () => import('../views/UserManage.vue'),
        meta: { requiresAdmin: true, title: '用户管理' }
      }
    ]
  },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

// 桌面客户端从 file:// 加载，必须用 hash 路由；Web 端保持 history 路由
const IS_DESKTOP = import.meta.env.VITE_DESKTOP === '1'

const router = createRouter({
  history: IS_DESKTOP ? createWebHashHistory() : createWebHistory(),
  routes
})

// ========== 路由守卫 ==========
router.beforeEach((to, from, next) => {
  const user = useUserStore()

  // 1. 需要登录但没 token → 跳 /login
  if (to.meta.requiresAuth && !user.token) {
    return next({ path: '/login', query: { redirect: to.fullPath } })
  }

  // 2. 需要管理员但不是 SUPER_ADMIN → 退回首页
  if (to.meta.requiresAdmin && !user.isSuperAdmin) {
    return next({ path: '/' })
  }

  // 3. 已登录访问 /login → 直接跳首页
  if (to.path === '/login' && user.token) {
    return next({ path: '/' })
  }

  next()
})

export default router
