// =====================================================================
// 应用全局状态（Pinia Store）
// 集中管理：本机信息、设备列表、聊天消息、文件传输任务
// =====================================================================

import { defineStore } from 'pinia'
import { ref } from 'vue'
import { getMe, listOnlineDevices, getConfig } from '../api'
import { socket } from '../utils/websocket'
import { uuid } from '../utils/file'

export const useAppStore = defineStore('app', () => {

  // ========== 本机信息 ==========
  const self = ref(null)        // { deviceId, deviceName, ip, port }
  const config = ref(null)       // { chunkSize, downloadDir, discoverPort }
  const connected = ref(false)   // WebSocket 是否连接

  // ========== 设备列表 ==========
  const devices = ref([])        // 在线设备 [{ deviceId, deviceName, ip, port, online }]

  // ========== 聊天 ==========
  /**
   * 消息按会话分组存储：
   * { [peerDeviceId]: [ {type, from, to, content, timestamp, ...} ] }
   * 每个 peer 对应一个聊天窗口的历史
   */
  const conversations = ref({})
  /** 当前选中的聊天对象 deviceId */
  const currentPeerId = ref(null)

  // ========== 文件传输任务 ==========
  /**
   * 正在发送/接收的文件列表
   * { fileId, fileName, fileSize, direction:'send'|'recv', status:'pending'|'sending'|'done'|'failed'|'canceled', progress(0-100), peerDeviceId }
   */
  const fileTasks = ref([])

  // =====================================================================
  // 初始化
  // =====================================================================

  /** 应用启动时调用：拉本机信息 → 建立 WebSocket → 拉设备列表 */
  async function init() {
    try {
      // 0. 从 localStorage 读 deviceId / deviceName（首次访问会是空）
      const savedDeviceId = localStorage.getItem('jianchuan_deviceId')
      const savedDeviceName = localStorage.getItem('jianchuan_deviceName')

      // 1. 拉本机信息（后端从我们的 HTTP 请求里拿真实客户端 IP！）
      //    带 X-Device-Id 头让后端复用已有的 deviceId
      self.value = await getMe(savedDeviceId, savedDeviceName)

      // 2. 后端返回新的 deviceId（首次访问会生成新的），存回 localStorage 持久化
      localStorage.setItem('jianchuan_deviceId', self.value.deviceId)
      localStorage.setItem('jianchuan_deviceName', self.value.deviceName)

      // 3. 拉服务端配置
      config.value = await getConfig()

      // 4. 建立 WebSocket
      await connectSocket()

      // 5. 拉一次设备列表
      await refreshDevices()

      // 6. 定时刷新设备列表
      setInterval(refreshDevices, 5000)

    } catch (e) {
      console.error('[简传] 初始化失败:', e)
    }
  }

  async function connectSocket() {
    if (!self.value) return

    socket.onConnect = () => { connected.value = true }
    socket.onDisconnect = () => { connected.value = false }

    // 注册各类消息处理器
    socket.on('AUTH_OK', () => console.log('[简传] 已认证'))

    // 普通聊天
    socket.on('CHAT', (msg) => {
      addMessage(msg.from, msg)
      // 如果收到的不是当前会话的，标记未读（简单处理：前端根据 from 判断）
    })

    // 文件请求
    socket.on('FILE_REQUEST', (msg) => {
      addMessage(msg.from, msg)
      // 触发 UI 弹窗（由 App.vue watch fileTasks 变化来显示）
      fileTasks.value.push({
        fileId: msg.fileId,
        fileName: msg.fileName,
        fileSize: msg.fileSize,
        direction: 'recv',
        status: 'pending',
        progress: 0,
        peerDeviceId: msg.from
      })
    })

    // 对方同意接收 → 开始发送
    socket.on('FILE_ACCEPT', (msg) => {
      const task = fileTasks.value.find(t => t.fileId === msg.fileId)
      if (task) {
        task.status = 'sending'
        // 触发实际的文件发送逻辑（由组件 watch 状态变化处理）
      }
    })

    // 对方拒绝
    socket.on('FILE_REJECT', (msg) => {
      const task = fileTasks.value.find(t => t.fileId === msg.fileId)
      if (task) {
        task.status = 'rejected'
      }
    })

    // 进度同步
    socket.on('FILE_PROGRESS', (msg) => {
      const task = fileTasks.value.find(t => t.fileId === msg.fileId)
      if (task && msg.fileSize > 0) {
        task.progress = Math.round((msg.transferred / msg.fileSize) * 100)
      }
    })

    // 传输完成
    socket.on('FILE_DONE', (msg) => {
      const task = fileTasks.value.find(t => t.fileId === msg.fileId)
      if (task) {
        task.status = 'done'
        task.progress = 100
      }
      addMessage(msg.from, msg)
    })

    // 对方取消
    socket.on('FILE_CANCEL', (msg) => {
      const task = fileTasks.value.find(t => t.fileId === msg.fileId)
      if (task) {
        task.status = 'canceled'
      }
    })

    // 对方离线
    socket.on('FILE_ERROR', (msg) => {
      const task = fileTasks.value.find(t => t.fileId === msg.fileId)
      if (task) {
        task.status = 'failed'
        task.error = msg.content
      }
    })

    socket.connect(self.value.deviceId, self.value.deviceName)
  }

  async function refreshDevices() {
    try {
      const list = await listOnlineDevices()
      // 过滤掉自己
      devices.value = list.filter(d => d.deviceId !== self.value?.deviceId)
    } catch (e) {
      console.warn('[简传] 刷新设备列表失败:', e.message)
    }
  }

  // =====================================================================
  // 聊天相关
  // =====================================================================

  /** 添加一条消息到对应会话 */
  function addMessage(peerId, message) {
    if (!conversations.value[peerId]) {
      conversations.value[peerId] = []
    }
    conversations.value[peerId].push(message)

    // 如果收到消息但当前不在这个会话，不做复杂未读管理（简单够用）
  }

  /** 发送聊天文本 */
  function sendChatText(peerId, content) {
    const msg = {
      type: 'CHAT',
      from: self.value.deviceId,
      to: peerId,
      content,
      timestamp: Date.now()
    }
    socket.send(msg)
    addMessage(peerId, msg)   // 自己这边也记一条（显示在聊天窗口）
  }

  /** 切换当前聊天对象 */
  function setCurrentPeer(peerId) {
    currentPeerId.value = peerId
  }

  /** 获取某个会话的历史消息 */
  function getHistory(peerId) {
    return conversations.value[peerId] || []
  }

  // =====================================================================
  // 文件相关
  // =====================================================================

  /**
   * 发送文件请求（等对方同意）
   * 真正的分块上传由 App.vue 里 watcher 处理
   */
  function requestSendFile(peerId, file) {
    const fileId = uuid()

    // 先加一个 pending 的 task
    fileTasks.value.push({
      fileId,
      fileName: file.name,
      fileSize: file.size,
      direction: 'send',
      status: 'pending',       // pending 等待对方同意
      progress: 0,
      peerDeviceId: peerId,
      file                    // 暂存 File 对象，后面上传要用
    })

    // 先加到对方会话里（显示文件请求气泡）
    addMessage(peerId, {
      type: 'FILE_REQUEST',
      from: self.value.deviceId,
      to: peerId,
      fileId,
      fileName: file.name,
      fileSize: file.size,
      timestamp: Date.now()
    })

    // 发 WebSocket 请求给对方
    socket.send({
      type: 'FILE_REQUEST',
      from: self.value.deviceId,
      to: peerId,
      fileId,
      fileName: file.name,
      fileSize: file.size,
      timestamp: Date.now()
    })

    return fileId
  }

  /** 接收方同意接收 */
  function acceptFile(fileId) {
    const task = fileTasks.value.find(t => t.fileId === fileId)
    if (task) task.status = 'receiving'

    socket.send({
      type: 'FILE_ACCEPT',
      from: self.value.deviceId,
      to: task?.peerDeviceId,
      fileId,
      timestamp: Date.now()
    })
  }

  /** 接收方拒绝 */
  function rejectFile(fileId) {
    const task = fileTasks.value.find(t => t.fileId === fileId)
    if (task) task.status = 'rejected'

    socket.send({
      type: 'FILE_REJECT',
      from: self.value.deviceId,
      to: task?.peerDeviceId,
      fileId,
      timestamp: Date.now()
    })
  }

  /** 取消传输 */
  function cancelFile(fileId) {
    const task = fileTasks.value.find(t => t.fileId === fileId)
    if (task) task.status = 'canceled'

    socket.send({
      type: 'FILE_CANCEL',
      from: self.value.deviceId,
      to: task?.peerDeviceId,
      fileId,
      timestamp: Date.now()
    })
  }

  /** 更新文件任务进度 */
  function updateFileProgress(fileId, progress, transferred) {
    const task = fileTasks.value.find(t => t.fileId === fileId)
    if (task) {
      task.progress = progress
      if (transferred) task.transferred = transferred
    }
  }

  /** 从 fileTasks 移除已完成的 */
  function removeDoneTask(fileId) {
    const idx = fileTasks.value.findIndex(t => t.fileId === fileId)
    if (idx >= 0) fileTasks.value.splice(idx, 1)
  }

  return {
    // state
    self, config, connected,
    devices,
    conversations, currentPeerId,
    fileTasks,

    // actions
    init, refreshDevices,
    sendChatText, setCurrentPeer, getHistory,
    requestSendFile, acceptFile, rejectFile, cancelFile,
    updateFileProgress, removeDoneTask
  }
})
