/**
 * 简传桌面端 preload —— 渲染进程与本地归档主进程之间的受控桥接
 *
 * 只暴露固定 IPC 通道，不暴露 require / fs / node 能力。
 * 渲染进程通过 window.jianchuanFS 判断当前是否为桌面端本地归档模式。
 */
const { contextBridge, ipcRenderer } = require('electron')

contextBridge.exposeInMainWorld('jianchuanFS', {
  isDesktopArchive: true,

  /** 读取归档配置：{ enabled, messageDir, fileDir, autoDownloadFiles, warnSizeGB } */
  getConfig: () => ipcRenderer.invoke('archive:get-config'),

  /** 弹原生目录选择器：which = 'messageDir' | 'fileDir' */
  chooseDir: (which) => ipcRenderer.invoke('archive:choose-dir', which),

  /** 保存配置（含目录校验） */
  setConfig: (patch) => ipcRenderer.invoke('archive:set-config', patch),

  /** 在系统资源管理器中打开目录 */
  openDir: (which) => ipcRenderer.invoke('archive:open-dir', which),

  /** 追加一条已规范化消息到本机 messages.jsonl（按 clientMsgId / serverId 去重） */
  appendMessage: (payload) => ipcRenderer.invoke('archive:append-message', payload),

  /** 从服务端把聊天文件流式下载到本机 fileDir */
  saveChatFile: (payload) => ipcRenderer.invoke('archive:save-chat-file', payload),

  /** 读取本机历史消息 */
  loadHistory: (payload) => ipcRenderer.invoke('archive:load-history', payload),

  /** 获取本机文件的 file:// URL（供图片与文件展示） */
  resolveFile: (payload) => ipcRenderer.invoke('archive:resolve-file', payload),

  /** 用系统默认程序打开本机文件 */
  openFile: (payload) => ipcRenderer.invoke('archive:open-file', payload),

  /** 统计消息目录与文件目录的占用 */
  stats: () => ipcRenderer.invoke('archive:stats')
})

/** 客户端升级受控桥：监听下载进度与启动自动检查结果，返回取消监听函数 */
function subscribe(channel, handler) {
  const listener = (_event, payload) => {
    try {
      handler(payload)
    } catch (e) {
      console.error('[简传升级] 事件回调异常:', e)
    }
  }
  ipcRenderer.on(channel, listener)
  return () => ipcRenderer.removeListener(channel, listener)
}

contextBridge.exposeInMainWorld('jianchuanUpdater', {
  isDesktopUpdater: true,

  /** 读取升级配置：{ updateUrl, autoCheck, currentVersion } */
  getConfig: () => ipcRenderer.invoke('update:get-config'),

  /** 保存升级配置：{ updateUrl?, autoCheck? } */
  setConfig: (patch) => ipcRenderer.invoke('update:set-config', patch),

  /** 取走启动自动检查暂存的新版本信息（避免登录页期间错过事件） */
  getPending: () => ipcRenderer.invoke('update:get-pending'),

  /** 检查更新（updateUrl 为空则用已保存配置） */
  check: (updateUrl) => ipcRenderer.invoke('update:check', updateUrl),

  /** 下载安装包（流式 + sha512 校验） */
  download: (updateUrl) => ipcRenderer.invoke('update:download', updateUrl),

  /** 静默安装并退出当前客户端 */
  install: (updateUrl) => ipcRenderer.invoke('update:install', updateUrl),

  /** 下载进度：{ phase, received, total, percent } */
  onProgress: (handler) => subscribe('update:progress', handler),

  /** 启动自动检查发现新版本：与 check 返回结构一致 */
  onAvailable: (handler) => subscribe('update:available', handler)
})
