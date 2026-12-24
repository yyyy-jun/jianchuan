// =====================================================================
// HTTP API 封装
// 所有 REST 请求统一走 axios 实例，baseURL 自动适配生产/开发
//
// 关键设计：
// - 本机请求（/api/devices/me、列表刷新等）→ 走默认实例（baseURL: /api）
// - 给对方发文件 → 必须用对方的完整 URL（如 http://192.168.0.102:8080/api）
//   不能走相对路径 /api/upload/chunk —— 那样会发到自己后端去
// =====================================================================
import axios from 'axios'
import { IS_DESKTOP, getApiBase } from '../utils/server.js'

/**
 * API 根地址（运行时解析）
 * - Web / 开发环境：相对路径 '/api'，由 Nginx 或 Vite 代理转发
 * - 桌面客户端：登录页填写的服务器地址，如 http://192.168.0.103:8080/api
 */
export { IS_DESKTOP, getApiBase }

const api = axios.create({
  baseURL: getApiBase(),
  timeout: 30000,
  headers: { 'Content-Type': 'application/json' }
})

// ★ 所有请求自动带客户端标识头 + JWT Token
api.interceptors.request.use((config) => {
  // 桌面端服务器地址可能在登录后发生变化，每次请求都重新取
  config.baseURL = getApiBase()
  const deviceId = localStorage.getItem('jianchuan_deviceId')
  const deviceName = localStorage.getItem('jianchuan_deviceName')
  const token = localStorage.getItem('jianchuan_token')
  if (deviceId) config.headers['X-Device-Id'] = deviceId
  if (deviceName) config.headers['X-Device-Name'] = deviceName
  if (token) config.headers['Authorization'] = 'Bearer ' + token
  return config
})

api.interceptors.response.use(
  (res) => res.data,
  (err) => {
    // 401 未授权 → 清 token 跳登录页
    if (err.response?.status === 401) {
      localStorage.removeItem('jianchuan_token')
      localStorage.removeItem('jianchuan_user')
      if (IS_DESKTOP) {
        // 桌面端是 file:// + hash 路由，不能直接改 pathname
        if (!location.hash.startsWith('#/login')) location.hash = '#/login'
      } else if (location.pathname !== '/login') {
        location.href = '/login'
      }
    }
    console.error('[API] 请求失败:', err.message)
    return Promise.reject(err)
  }
)

// ========== 设备相关 ==========

/**
 * 获取本机（准确说是"这个浏览器所在机器"）信息
 *
 * 后端核心逻辑：
 * request.getRemoteAddr() → 拿到发起请求的客户端真实 IP
 * request header X-Device-Id → 前端 localStorage 里存的设备 ID
 *
 * 这两个组合起来就是"这个浏览器是谁、在哪台机器上"
 */
export const getMe = () => api.get('/devices/me')

/** 获取所有已知设备 */
export const listDevices = () => api.get('/devices')

/** 获取在线设备 */
export const listOnlineDevices = () => api.get('/devices/online')

/** 获取服务端配置 */
export const getConfig = () => api.get('/devices/config')

/** 主动向指定 IP 发送 UDP 探测包（绕过广播） */
export const probeDevice = (ip) => api.get('/devices/probe', { params: { ip } })

/** 手动添加设备到列表 */
export const addDevice = (ip, port = 8080) => api.post('/devices/add', null, { params: { ip, port } })

/**
 * 构造对方机器的完整后端 URL
 * 比如 peer.ip=192.168.0.102, peer.port=8080 → http://192.168.0.102:8080/api
 *
 * 为什么要单独写一个 helper？
 * 因为局域网传输里，"本机后端"和"对方后端"是两台不同的服务器，
 * 前端需要同时和两台通信（自己的用来查状态，对方的用来收文件）。
 */
export function buildPeerBaseUrl(peer) {
  if (!peer || !peer.ip) return null
  const port = peer.port || 8080
  return `http://${peer.ip}:${port}/api`
}

// ========== 文件上传 ==========
//
// ★★★ 关键：uploadChunk 必须发往"接收方的后端"，不是自己的！★★★
// 发送方 101 要把文件 POST 到接收方 102 的 http://192.168.0.102:8080/api/upload/chunk

/**
 * 上传单个文件分块
 *
 * @param {Object} opts
 * @param {string} opts.fileId         - 文件唯一 ID
 * @param {string} opts.fileName       - 文件名（仅首块）
 * @param {number} opts.fileSize       - 文件总大小（仅首块）
 * @param {number} opts.chunkIndex     - 当前分块序号
 * @param {number} opts.totalChunks    - 总分块数
 * @param {number} opts.chunkSize      - 分块大小
 * @param {string} opts.senderId       - 发送方 deviceId
 * @param {Blob}   opts.file           - 分块二进制
 * @param {string} opts.targetBaseUrl  - ★ 接收方后端的 base URL，如 "http://192.168.0.102:8080/api"
 *                                       不传就发到自己后端（调试用）
 * @param {Function} opts.onProgress   - 上传进度回调
 */
export const uploadChunk = ({ fileId, fileName, fileSize, chunkIndex, totalChunks, chunkSize, senderId, file, targetBaseUrl, onProgress }) => {
  const form = new FormData()
  form.append('fileId', fileId)
  form.append('fileName', fileName)
  form.append('fileSize', fileSize)
  form.append('chunkIndex', chunkIndex)
  form.append('totalChunks', totalChunks)
  form.append('chunkSize', chunkSize)
  form.append('senderId', senderId)
  form.append('file', file)

  // ★ 关键：用对方的 baseURL 创建一个一次性 axios 实例
  // 绝对不能用默认 api 实例（baseURL: /api），那会发到自己后端！
  const uploadClient = axios.create({
    baseURL: targetBaseUrl || '/api',
    timeout: 60000
  })

  return uploadClient.post('/upload/chunk', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
    onUploadProgress: (e) => {
      if (onProgress && e.total > 0) {
        onProgress(Math.round((e.loaded / e.total) * 100))
      }
    }
  }).then(res => res.data)
}

/** 查询某个文件接收进度（续传用） */
export const getUploadStatus = (fileId) => api.get('/upload/status', { params: { fileId } })

/** 取消接收 */
export const cancelUpload = (fileId) => api.post('/upload/cancel', null, { params: { fileId } })

// ========== 文件下载 ==========

/** 获取下载目录文件列表 */
export const listDownloads = () => api.get('/download/list')

/** 文件下载 URL 构造（直接 <a> 下载，不走 axios） */
export const getDownloadUrl = (fileName) => `${getApiBase()}/download?fileName=${encodeURIComponent(fileName)}`

// ========== 认证相关 ==========
export const loginApi = (username, password) =>
  api.post('/auth/login', { username, password })
export const registerApi = (username, password, nickname) =>
  api.post('/auth/register', { username, password, nickname })
export const meApi = () => api.get('/auth/me')
/** 个人中心：修改自己的显示名称（昵称） */
export const updateMyProfile = (nickname) => api.put('/auth/profile', { nickname })
/** 个人中心：修改自己的密码（需校验原密码） */
export const changeMyPassword = (oldPassword, newPassword) => api.put('/auth/password', { oldPassword, newPassword })
export const onlineUsersApi = () => api.get('/auth/online-users')
export const logoutApi = () => api.post('/auth/logout')

// ========== 用户管理（需要 SUPER_ADMIN 或部分分组管理员） ==========
export const listUsers = () => api.get('/users')
export const createUser = (data) => api.post('/users', data)  // {username, password, nickname, groupId, roleId}
export const updateUserStatus = (id, status) => api.put(`/users/${id}/status`, { status })
export const resetUserPassword = (id, password) => api.put(`/users/${id}/password`, { password })
export const deleteUser = (id) => api.delete(`/users/${id}`)
export const updateUser = (id, nickname, status) => api.put(`/users/${id}`, { nickname, status })
export const setUserGroup = (id, groupId) => api.put(`/users/${id}/group`, { groupId })
export const setUserRole = (id, roleId) => api.put(`/users/${id}/role`, { roleId })
/** 简易用户列表（任何登录用户可拉，用于分享文件选人） */
export const listSimpleUsers = () => api.get('/users/simple')

// ========== 聊天群 / 历史消息 ==========
/** 我所在的聊天群（任何登录用户可拉） */
export const listChatGroups = () => api.get('/chat/groups')
/** 创建聊天群：name + memberIds（创建者自动入群，无需重复传自己） */
export const createChatGroup = (name, memberIds) => api.post('/chat/groups', { name, memberIds })
/** 群主解散群聊（群内历史消息一并删除） */
export const dissolveChatGroup = (id) => api.delete(`/chat/groups/${id}`)
/** 普通成员退出群聊 */
export const quitChatGroup = (id) => api.delete(`/chat/groups/${id}/members/me`)
/** 历史消息：传 peerId（私聊）或 groupId（群聊），二者只能传一个；beforeId 为游标 */
export const getChatHistory = (params) => api.get('/chat/history', { params })
/** 删除自己发送的消息（逻辑删除） */
export const deleteChatMessage = (id) => api.delete(`/chat/messages/${id}`)

// ========== 角色管理 ==========
/** 列出所有角色（任何登录用户可拉） */
export const listRoles = () => api.get('/roles')
export const createRole = (data) => api.post('/roles', data)
export const updateRole = (id, data) => api.put(`/roles/${id}`, data)
export const deleteRole = (id) => api.delete(`/roles/${id}`)

// ========== 分组管理 ==========
/** 列出所有分组（含权限点、成员数） */
export const listGroups = () => api.get('/groups')
/** 列出所有可用权限点（[{value, label}]） */
export const listPermissions = () => api.get('/groups/permissions')
/** 当前登录用户拥有的权限点列表 */
export const myPermissions = () => api.get('/groups/my-permissions')
/** 创建分组 */
export const createGroup = (data) => api.post('/groups', data)
/** 更新分组 */
export const updateGroup = (id, data) => api.put(`/groups/${id}`, data)
/** 删除分组 */
export const deleteGroup = (id) => api.delete(`/groups/${id}`)
/** 设置分组管理员 */
export const setGroupAdmin = (id, adminUserId) => api.put(`/groups/${id}/admin`, { adminUserId })
/** 列出分组成员 */
export const listGroupMembers = (id) => api.get(`/groups/${id}/members`)
/** 添加成员到分组 */
export const addGroupMember = (id, userId) => api.post(`/groups/${id}/members`, { userId })
/** 从分组移除成员 */
export const removeGroupMember = (id, userId) => api.delete(`/groups/${id}/members/${userId}`)

// ========== 系统工具 ==========
export const openDownloadFolder = () => api.get('/system/open-folder')
export const getDownloadDir = () => api.get('/system/download-dir')
/** 拉取公开系统配置（无需登录，Login 页用） */
export const getSystemConfig = () => api.get('/system/config')
/** 切换注册开关（仅 ADMIN） */
export const setRegisterEnabled = (enabled) => api.put('/system/config/register', { enabled })

/** 构造带 JWT token 的下载 URL（用于 <img> / <a> 等不能带 Authorization header 的场景） */
export function buildAuthedDownloadUrl(fileName) {
  const token = localStorage.getItem('jianchuan_token') || ''
  return `${getApiBase()}/download?fileName=${encodeURIComponent(fileName)}&token=${encodeURIComponent(token)}`
}

// ========== 文件中心 ==========

/** 上传文件（FormData），scope：PRIVATE / PUBLIC / DEPT */
export function fcUpload(file, parentId, onProgress, scope = 'PRIVATE') {
  const form = new FormData()
  form.append('file', file)
  const params = {}
  if (parentId) params.parentId = parentId
  if (scope && scope !== 'PRIVATE') params.scope = scope
  return api.post('/files/upload', form, {
    params,
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 10 * 60 * 1000,  // 大文件 10 分钟
    onUploadProgress: (e) => {
      if (onProgress && e.total > 0) onProgress(Math.round((e.loaded / e.total) * 100))
    }
  })
}

/** 文件中心列表查询参数：目录 + 文件名 / 上传人 / 上传日期范围 */
function fcListParams(parentId, filters = {}) {
  const params = {}
  if (parentId) params.parentId = parentId
  if (filters.name?.trim()) params.name = filters.name.trim()
  if (filters.ownerName?.trim()) params.ownerName = filters.ownerName.trim()
  if (filters.startDate) params.startDate = filters.startDate
  if (filters.endDate) params.endDate = filters.endDate
  return params
}

/** 列出我在某目录下的子节点（私有空间） */
export const fcList = (parentId, filters) => api.get('/files/list', { params: fcListParams(parentId, filters) })

/** 公开文件夹（所有登录用户可见） */
export const fcPublicList = (parentId, filters) => api.get('/files/public/list', { params: fcListParams(parentId, filters) })

/** 本部门文件夹（同部门用户可见） */
export const fcDeptList = (parentId, filters) => api.get('/files/dept/list', { params: fcListParams(parentId, filters) })

/** 我收到的分享 */
export const fcSharedToMe = () => api.get('/files/shared-to-me')

/** 面包屑路径 */
export const fcBreadcrumb = (nodeId) => api.get('/files/breadcrumb', { params: nodeId ? { nodeId } : {} })

/** 新建目录，scope：PRIVATE / PUBLIC / DEPT */
export const fcMkdir = (name, parentId, scope = 'PRIVATE') => api.post('/files/mkdir', { name, parentId, scope })

/** 重命名 */
export const fcRename = (id, name) => api.put(`/files/${id}/rename`, { name })

/** 删除 */
export const fcDelete = (id) => api.delete(`/files/${id}`)

/** 分享 */
export const fcShare = (id, toUserIds) => api.post(`/files/${id}/share`, { toUserIds })

/** 查看某文件的分享列表 */
export const fcListShares = (id) => api.get(`/files/${id}/shares`)

/** 取消分享 */
export const fcUnshare = (id, toUserId) => api.delete(`/files/${id}/shares/${toUserId}`)

/** 构造文件中心下载 URL（带 token） */
export function fcDownloadUrl(id) {
  const token = localStorage.getItem('jianchuan_token') || ''
  return `${getApiBase()}/files/download/${id}?token=${encodeURIComponent(token)}`
}

export default api
