import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { loginApi, meApi, registerApi, myPermissions, updateMyProfile } from '../api'

/**
 * 用户状态
 * - 登录成功后把 token + 用户信息存 localStorage
 * - 刷新页面自动恢复登录态
 * - 同时拉取当前用户的权限点集合，供 UI 判断是否禁用按钮/输入框
 */
export const useUserStore = defineStore('user', () => {
  const token = ref(localStorage.getItem('jianchuan_token') || '')
  const userInfo = ref(null)
  /** 当前用户拥有的权限点（如 ["chat:send", "file:upload"]），管理员自动包含全部 */
  const permissions = ref([])

  const role = computed(() => userInfo.value?.roleCode || '')
  const roleName = computed(() => userInfo.value?.roleName || '')
  const nickname = computed(() => userInfo.value?.nickname || userInfo.value?.username || '未登录')
  const username = computed(() => userInfo.value?.username || '')
  /** 是否全局超级管理员 */
  const isSuperAdmin = computed(() => userInfo.value?.isSuperAdmin === true)
  /** 兼容旧字段：isAdmin 等同于 isSuperAdmin */
  const isAdmin = isSuperAdmin

  /** 是否拥有某权限点。超级管理员永远 true。 */
  function hasPermission(perm) {
    if (isSuperAdmin.value) return true
    return permissions.value.includes(perm)
  }

  /** 拉取最新权限点 */
  async function refreshPermissions() {
    if (!token.value) return
    try {
      const res = await myPermissions()
      permissions.value = res.data || []
    } catch (e) {
      console.warn('[user] 拉取权限失败', e)
    }
  }

  // ========== 登录 ==========
  async function login(username, password) {
    const res = await loginApi(username, password)
    // 后端业务错误使用 HTTP 200 + code=-1 返回，必须在这里转成异常
    if (res.code !== 0) throw res.msg || '登录失败'
    token.value = res.data.token
    userInfo.value = res.data.user
    localStorage.setItem('jianchuan_token', token.value)
    localStorage.setItem('jianchuan_user', JSON.stringify(userInfo.value))
    await refreshPermissions()
    return res.data
  }

  // ========== 注册 ==========
  async function register(username, password, nickname) {
    return await registerApi(username, password, nickname)
  }

  // ========== 从 Token 恢复用户信息 ==========
  async function restore() {
    const savedUser = localStorage.getItem('jianchuan_user')
    if (savedUser) {
      userInfo.value = JSON.parse(savedUser)
    }
    // 再拉一次 /auth/me 确保最新
    if (token.value) {
      try {
        const res = await meApi()
        userInfo.value = res.data
        localStorage.setItem('jianchuan_user', JSON.stringify(res.data))
        await refreshPermissions()
      } catch (e) {
        // Token 可能过期
        logout()
      }
    }
  }

  // ========== 个人中心：修改自己的显示名称 ==========
  async function updateNickname(nickname) {
    const res = await updateMyProfile(nickname)
    if (res.code !== 0) throw new Error(res.msg || '保存失败')
    userInfo.value = res.data
    localStorage.setItem('jianchuan_user', JSON.stringify(res.data))
    return res.data
  }

  // ========== 登出 ==========
  function logout() {
    token.value = ''
    userInfo.value = null
    permissions.value = []
    localStorage.removeItem('jianchuan_token')
    localStorage.removeItem('jianchuan_user')
  }

  return { token, userInfo, role, roleName, nickname, username, isAdmin, isSuperAdmin, permissions, hasPermission, refreshPermissions, login, register, restore, updateNickname, logout }
})
