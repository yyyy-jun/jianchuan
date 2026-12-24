/**
 * WebSocket 管理器 —— 单例，全应用共享一个连接
 *
 * <h3>流程</h3>
 * <pre>
 * connect(token) → /ws/chat
 *   → 收到 CONNECTED
 *   → 发 AUTH（带 token）
 *   → 收到 AUTH_OK → 保存 userId，开始正常收发
 *
 * 断线自动重连（指数退避 3s→6s→12s→15s 封顶，持续重试；被顶下线后停止）
 * 心跳 PING 每 20 秒发一次
 *
 * <h3>单端在线</h3>
 * 同一账号只允许一个端在线。新端登录后，服务端向旧连接推送 KICKED 并关闭（close code 4001）。
 * 收到 KICKED 后本端置 kicked=true：不再自动重连，并把 KICKED 事件广播给页面（Chat.vue 弹下线提示）。
 * </pre>
 */

import { getApiBase, toWsUrl, IS_DESKTOP } from './server.js'

let ws = null
let reconnectCount = 0
let heartbeatTimer = null
let reconnectTimer = null
let kicked = false             // 是否已被其他端顶下线（被顶后不再自动重连）
let pendingReject = null       // connect() 的 reject，用于被顶/认证失败时结束等待
let onMessageCallbacks = []  // [{ fn, type?, any: boolean }]

const RECONNECT_INTERVAL = 3000
const RECONNECT_INTERVAL_MAX = 15000
const HEARTBEAT_INTERVAL = 20000

/**
 * 构造 WebSocket 地址
 * - Web / 开发：同源 /ws/chat（由 Nginx / Vite 代理到后端 /api/ws/chat）
 * - 桌面客户端：由登录页填写的服务器地址推导 ws://IP:8080/api/ws/chat
 */
function buildWsUrl() {
  const apiBase = getApiBase()
  if (/^https?:\/\//i.test(apiBase)) return toWsUrl(apiBase)
  const proto = location.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${proto}//${location.host}/ws/chat`
}

export function connect(token) {
  if (ws && ws.readyState === WebSocket.OPEN) return Promise.resolve(ws)
  // 主动发起连接（首次进入 / 重新登录后）→ 清除被顶下线状态
  kicked = false

  return new Promise((resolve, reject) => {
    const url = buildWsUrl()
    pendingReject = reject

    try {
      ws = new WebSocket(url)
    } catch (e) {
      pendingReject = null
      reject(e)
      return
    }

    ws.onopen = () => {
      console.log('[简传] WebSocket 已连接')
      reconnectCount = 0
    }

    ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(ev.data)
        handleMessage(msg, token, resolve)
      } catch (e) {
        console.warn('[简传] 解析消息失败:', ev.data)
      }
    }

    ws.onerror = (e) => {
      console.warn('[简传] WebSocket 错误', e)
    }

    ws.onclose = () => {
      stopHeartbeat()
      if (kicked) {
        console.log('[简传] WebSocket 已被顶下线，不再重连')
        return
      }
      console.log('[简传] WebSocket 断开，准备重连')
      scheduleReconnect(token)
    }
  })
}

function handleMessage(msg, token, resolve) {
  if (msg.type === 'CONNECTED') {
    // 连接建立 → 立即发 AUTH，声明端类型（桌面端消息不入 MySQL）
    sendRaw({ type: 'AUTH', token, clientType: IS_DESKTOP ? 'DESKTOP' : 'WEB' })
    return
  }

  if (msg.type === 'AUTH_OK') {
    console.log('[简传] WebSocket 认证成功 userId=' + msg.userId)
    pendingReject = null
    startHeartbeat()
    resolve && resolve(ws)
    // 通知 Chat.vue 等
    emit(msg)
    return
  }

  // 被其他端顶下线 / 认证失败：终止连接，不自动重连，通知页面弹提示
  if (msg.type === 'KICKED' || msg.type === 'AUTH_FAIL') {
    handleTerminated(msg)
    return
  }

  if (msg.type === 'PONG') return

  emit(msg)
}

/** 连接被服务端终止（顶下线 / 认证失败）：置 kicked、停心跳与重连、reject 等待中的 connect、广播事件 */
function handleTerminated(msg) {
  kicked = true
  stopHeartbeat()
  if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null }
  const oldWs = ws
  ws = null
  const frame = msg.type === 'AUTH_FAIL'
    ? { ...msg, type: 'KICKED', content: msg.content || '登录状态已失效，请重新登录' }
    : msg
  emit(frame)
  if (pendingReject) {
    const reject = pendingReject
    pendingReject = null
    reject(new Error(frame.content || '已在其他端登录'))
  }
  try { oldWs && oldWs.close() } catch (e) { /* 忽略 */ }
}

function emit(msg) {
  for (const c of onMessageCallbacks) {
    try { c.fn(msg) } catch (e) { console.warn('[简传] 消息回调异常', e) }
  }
}

function scheduleReconnect(token) {
  if (reconnectTimer) clearTimeout(reconnectTimer)
  // 已被其他端顶下线时不再重连；其余情况持续重连（指数退避 3s→6s→12s→15s 封顶），不再尝试 5 次就放弃
  if (kicked) return
  reconnectCount++
  const delay = Math.min(RECONNECT_INTERVAL * Math.pow(2, Math.min(reconnectCount - 1, 3)), RECONNECT_INTERVAL_MAX)
  reconnectTimer = setTimeout(() => connect(token), delay)
}

function startHeartbeat() {
  stopHeartbeat()
  heartbeatTimer = setInterval(() => {
    if (ws && ws.readyState === WebSocket.OPEN) {
      sendRaw({ type: 'PING' })
    }
  }, HEARTBEAT_INTERVAL)
}

function stopHeartbeat() {
  if (heartbeatTimer) { clearInterval(heartbeatTimer); heartbeatTimer = null }
}

export function disconnect() {
  stopHeartbeat()
  if (reconnectTimer) { clearTimeout(reconnectTimer); reconnectTimer = null }
  pendingReject = null
  if (ws) { ws.close(); ws = null }
}

export function isKicked() {
  return kicked
}

export function isConnected() {
  return ws && ws.readyState === WebSocket.OPEN
}

/** 发送原始 WS 消息（内部用，也对外导出方便自定义消息类型如 IMAGE） */
export function sendRaw(obj) {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify(obj))
    return true
  }
  return false
}

/**
 * 发送聊天文本
 * @param {string|number} to - 私聊为对方 userId；群聊为 "G:群ID"
 * @param {string} text - 文本内容
 * @param {string} [clientMsgId] - 客户端消息 ID，服务端据此去重并回 CHAT_ACK
 */
export function sendChat(to, text, clientMsgId) {
  return sendRaw({
    type: 'CHAT',
    from: getCurrentUserId(),
    to: String(to),
    content: text,
    contentType: 'TEXT',
    clientMsgId,
    timestamp: Date.now()
  })
}

/** 发送文件 offer */
export function sendFileOffer(toUserId, fileId, fileName, fileSize) {
  sendRaw({
    type: 'FILE_OFFER',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId, fileName, fileSize,
    timestamp: Date.now()
  })
}

/** 接受文件（接收方发） */
export function sendFileAccept(toUserId, fileId) {
  sendRaw({
    type: 'FILE_ACCEPT',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId,
    timestamp: Date.now()
  })
}

/** 拒绝文件 */
export function sendFileReject(toUserId, fileId, reason) {
  sendRaw({
    type: 'FILE_REJECT',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId, content: reason || '对方拒绝',
    timestamp: Date.now()
  })
}

/** 文件已就绪（发送方说"我已上传到服务器，下载地址 x"） */
export function sendFileReady(toUserId, fileId, fileName, fileSize) {
  sendRaw({
    type: 'FILE_READY',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId, fileName, fileSize,
    timestamp: Date.now()
  })
}

export function sendFileProgress(toUserId, fileId, transferred, fileSize) {
  sendRaw({
    type: 'FILE_PROGRESS',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId, transferred, fileSize,
    timestamp: Date.now()
  })
}

export function sendFileDone(toUserId, fileId, fileName) {
  sendRaw({
    type: 'FILE_DONE',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId, fileName,
    timestamp: Date.now()
  })
}

export function sendFileError(toUserId, fileId, reason) {
  sendRaw({
    type: 'FILE_ERROR',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId, content: reason,
    timestamp: Date.now()
  })
}

export function sendFileCancel(toUserId, fileId) {
  sendRaw({
    type: 'FILE_CANCEL',
    from: getCurrentUserId(),
    to: String(toUserId),
    fileId,
    timestamp: Date.now()
  })
}

// ========== 事件订阅 ==========

/**
 * 订阅 WebSocket 消息
 * @param {Function} fn - 回调
 * @param {string} [type] - 只接收某个 type 的消息（可选）
 * @param {boolean} [any] - true = 不管 type 全收
 */
export function onMessage(fn, type = null, any = false) {
  const entry = { fn, type, any }
  onMessageCallbacks.push(entry)
  return () => {
    onMessageCallbacks = onMessageCallbacks.filter(c => c !== entry)
  }
}

function getCurrentUserId() {
  const u = localStorage.getItem('jianchuan_user')
  if (!u) return null
  const id = JSON.parse(u).id
  return id == null ? null : String(id)   // 统一转 String，避免 Number vs String 比较失败
}
