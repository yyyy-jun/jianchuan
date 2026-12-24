/**
 * 简传桌面端本地归档模块
 *
 * 桌面端聊天记录与聊天文件全部落在本机，由用户分别设置两个目录：
 *   - messageDir: {messageDir}/{会话键}/{yyyyMM}/messages.jsonl（只追加）
 *   - fileDir:    {fileDir}/{会话键}/{yyyyMM}/{fileId}_{fileName}
 *
 * 配置保存在 app.getPath('userData')/settings.json，与归档目录分开，
 * 这样用户换盘或重装前直接拷走归档目录即可，配置不会随目录丢失。
 */
const fs = require('node:fs')
const fsp = fs.promises
const path = require('node:path')
const { Readable } = require('node:stream')
const { pipeline } = require('node:stream/promises')
const { pathToFileURL } = require('node:url')
const { app, dialog, shell, ipcMain } = require('electron')

const DEFAULT_CONFIG = {
  enabled: true,
  messageDir: '',
  fileDir: '',
  autoDownloadFiles: true,
  warnSizeGB: 5
}

let config = null
const seenCache = new Map() // jsonl 绝对路径 → Set(去重键)

function configPath() {
  return path.join(app.getPath('userData'), 'settings.json')
}

function defaultDirs() {
  const root = path.join(app.getPath('documents'), '简传归档')
  return {
    messageDir: path.join(root, 'messages'),
    fileDir: path.join(root, 'files')
  }
}

function loadConfig() {
  const defaults = { ...DEFAULT_CONFIG, ...defaultDirs() }
  try {
    const raw = fs.readFileSync(configPath(), 'utf8')
    const saved = JSON.parse(raw)
    config = { ...defaults, ...saved }
  } catch {
    config = defaults
    saveConfig()
  }
  return config
}

function saveConfig() {
  try {
    fs.mkdirSync(path.dirname(configPath()), { recursive: true })
    fs.writeFileSync(configPath(), JSON.stringify(config, null, 2), 'utf8')
  } catch (e) {
    console.error('[简传归档] 保存配置失败:', e)
    throw new Error('保存配置失败：' + e.message)
  }
}

/** 会话键只允许字母数字与 _ -（Windows 目录名不能含冒号），避免路径穿越 */
function safeSegment(value) {
  return String(value || 'default').replace(/[^a-zA-Z0-9_\-]/g, '_').slice(0, 100)
}

function safeFileName(value) {
  return String(value || 'file').replace(/[\\/:*?"<>|]/g, '_').slice(0, 180)
}

function yyyyMM(timestamp) {
  const d = new Date(timestamp || Date.now())
  return `${d.getFullYear()}${String(d.getMonth() + 1).padStart(2, '0')}`
}

/** 校验相对路径确实落在 base 目录内 */
function resolveUnder(base, relativePath) {
  const abs = path.resolve(base, String(relativePath || ''))
  const normalizedBase = path.resolve(base)
  if (abs !== normalizedBase && !abs.startsWith(normalizedBase + path.sep)) {
    throw new Error('非法文件路径')
  }
  return abs
}

/** 校验目录可用：非根目录/系统目录、可创建、可写 */
function validateDir(dir) {
  const resolved = path.resolve(String(dir || '').trim())
  if (!resolved) throw new Error('目录不能为空')
  const parsed = path.parse(resolved)
  if (resolved === parsed.root) throw new Error('不能选择磁盘根目录')
  if (/^[a-zA-Z]:\\(Windows|Program Files|Program Files \(x86\)|Users\\Public)(\\|$)/i.test(resolved)) {
    throw new Error('不能选择系统目录')
  }
  fs.mkdirSync(resolved, { recursive: true })
  const probe = path.join(resolved, '.jianchuan-write-test')
  fs.writeFileSync(probe, 'ok')
  fs.unlinkSync(probe)
  return resolved
}

function freeSpaceGB(dir) {
  try {
    const st = fs.statfsSync(dir)
    return (st.bavail * st.bsize) / (1024 ** 3)
  } catch {
    return null
  }
}

/** 读取某个 jsonl 已写入的去重键，避免重复追加 */
async function loadSeenKeys(filePath) {
  if (seenCache.has(filePath)) return seenCache.get(filePath)
  const set = new Set()
  try {
    const text = await fsp.readFile(filePath, 'utf8')
    for (const line of text.split('\n')) {
      if (!line.trim()) continue
      try {
        const m = JSON.parse(line)
        const key = dedupKey(m)
        if (key) set.add(key)
      } catch { /* 忽略损坏行 */ }
    }
  } catch (e) {
    if (e.code !== 'ENOENT') console.warn('[简传归档] 读取去重索引失败:', e.message)
  }
  seenCache.set(filePath, set)
  return set
}

function dedupKey(msg) {
  if (!msg) return null
  if (msg.clientMsgId) return 'c:' + msg.clientMsgId
  if (msg.serverId != null) return 's:' + msg.serverId
  return msg.uid ? 'u:' + msg.uid : null
}

/** 追加一条消息到本机 messages.jsonl */
async function appendMessage(payload) {
  if (!config.enabled) return { skipped: true, reason: 'disabled' }
  const message = payload?.message
  if (!message) return { skipped: true, reason: 'empty' }
  const key = safeSegment(payload.conversationKey)
  const ts = message.timestamp || Date.now()
  const dir = path.join(config.messageDir, key, yyyyMM(ts))
  await fsp.mkdir(dir, { recursive: true })
  const filePath = path.join(dir, 'messages.jsonl')

  const seen = await loadSeenKeys(filePath)
  const dk = dedupKey(message)
  if (dk && seen.has(dk)) return { skipped: true, reason: 'duplicate', path: filePath }
  if (dk) seen.add(dk)

  const line = JSON.stringify({ ...message, archivedAt: Date.now() }) + '\n'
  await fsp.appendFile(filePath, line, 'utf8')
  return { skipped: false, path: filePath }
}

/** 读取本机某个会话的历史消息（按时间升序，支持游标分页） */
async function loadHistory(payload) {
  const key = safeSegment(payload?.conversationKey)
  const limit = Math.min(Math.max(Number(payload?.limit) || 30, 1), 100)
  const beforeId = payload?.beforeId != null ? Number(payload.beforeId) : null
  const sessionDir = path.join(config.messageDir, key)

  let files = []
  try {
    const months = await fsp.readdir(sessionDir, { withFileTypes: true })
    files = months
      .filter(d => d.isDirectory())
      .map(d => path.join(sessionDir, d.name, 'messages.jsonl'))
  } catch (e) {
    if (e.code === 'ENOENT') return { items: [], hasMore: false }
    throw e
  }

  let all = []
  for (const file of files) {
    try {
      const text = await fsp.readFile(file, 'utf8')
      for (const line of text.split('\n')) {
        if (!line.trim()) continue
        try { all.push(JSON.parse(line)) } catch { /* 忽略损坏行 */ }
      }
    } catch (e) {
      if (e.code !== 'ENOENT') console.warn('[简传归档] 读取历史失败:', file, e.message)
    }
  }

  const sortKey = m => Number(m.serverId || m.timestamp || 0)
  all.sort((a, b) => sortKey(a) - sortKey(b))
  if (beforeId != null) all = all.filter(m => sortKey(m) < beforeId)
  const hasMore = all.length > limit
  return { items: hasMore ? all.slice(-limit) : all, hasMore }
}

/** 把聊天文件从服务端流式下载到本机 fileDir */
async function saveChatFile(payload) {
  if (!config.enabled) return { skipped: true, reason: 'disabled' }
  const { apiBase, token, fileId, fileName, diskName, conversationKey, fileSize } = payload || {}
  if (!apiBase || !fileName) throw new Error('缺少下载地址或文件名')
  // 服务端真实落盘名（重名会带 (1) 序号），没有时回退原始文件名
  const remoteName = diskName || fileName

  const key = safeSegment(conversationKey)
  const ts = payload?.timestamp || Date.now()
  const dir = path.join(config.fileDir, key, yyyyMM(ts))
  await fsp.mkdir(dir, { recursive: true })

  const destName = `${safeFileName(fileId || 'file')}_${safeFileName(fileName)}`
  const dest = path.join(dir, destName)
  const part = dest + '.part'

  try {
    const st = await fsp.stat(dest)
    if (st.size > 0 && (!fileSize || st.size === Number(fileSize))) {
      return { relativePath: path.relative(config.fileDir, dest).replace(/\\/g, '/'), absolutePath: dest, skipped: true }
    }
  } catch { /* 文件不存在，继续下载 */ }

  const url = `${String(apiBase).replace(/\/+$/, '')}/download?fileName=${encodeURIComponent(remoteName)}&token=${encodeURIComponent(token || '')}`
  const headers = token ? { Authorization: 'Bearer ' + token } : {}
  const res = await fetch(url, { headers })
  if (!res.ok || !res.body) throw new Error('HTTP ' + res.status)

  try {
    await pipeline(Readable.fromWeb(res.body), fs.createWriteStream(part))
    const partStat = await fsp.stat(part)
    if (fileSize && Number(fileSize) > 0 && partStat.size !== Number(fileSize)) {
      throw new Error(`文件大小不匹配：期望 ${fileSize}，实际 ${partStat.size}`)
    }
    try { await fsp.unlink(dest) } catch { /* 目标不存在 */ }
    await fsp.rename(part, dest)
  } catch (e) {
    try { await fsp.unlink(part) } catch { /* 忽略 */ }
    throw e
  }

  return {
    relativePath: path.relative(config.fileDir, dest).replace(/\\/g, '/'),
    absolutePath: dest,
    skipped: false
  }
}

/** 统计目录占用 */
async function dirStats(dir) {
  let count = 0
  let bytes = 0
  async function walk(target) {
    let entries
    try { entries = await fsp.readdir(target, { withFileTypes: true }) } catch { return }
    for (const entry of entries) {
      const full = path.join(target, entry.name)
      if (entry.isDirectory()) await walk(full)
      else if (entry.isFile()) {
        count++
        try { bytes += (await fsp.stat(full)).size } catch { /* 忽略 */ }
      }
    }
  }
  await walk(dir)
  return { count, bytes, freeGB: freeSpaceGB(dir) }
}

/** 注册全部 IPC 处理器 */
function registerArchiveIpc() {
  loadConfig()

  ipcMain.handle('archive:get-config', () => ({ ...config, freeGB: freeSpaceGB(config.fileDir) }))

  ipcMain.handle('archive:choose-dir', async (_, which) => {
    const key = which === 'fileDir' ? 'fileDir' : 'messageDir'
    const { canceled, filePaths } = await dialog.showOpenDialog({
      title: key === 'fileDir' ? '选择聊天文件保存位置' : '选择聊天消息保存位置',
      defaultPath: config[key],
      properties: ['openDirectory', 'createDirectory']
    })
    return canceled ? null : filePaths[0]
  })

  ipcMain.handle('archive:set-config', async (_, patch) => {
    const next = { ...config, ...(patch || {}) }
    if (patch?.messageDir && patch.messageDir !== config.messageDir) {
      next.messageDir = validateDir(patch.messageDir)
    }
    if (patch?.fileDir && patch.fileDir !== config.fileDir) {
      next.fileDir = validateDir(patch.fileDir)
    }
    config = next
    saveConfig()
    return { ...config, freeGB: freeSpaceGB(config.fileDir) }
  })

  ipcMain.handle('archive:open-dir', async (_, which) => {
    const key = which === 'fileDir' ? 'fileDir' : 'messageDir'
    const dir = config[key]
    await fsp.mkdir(dir, { recursive: true })
    return shell.openPath(dir)
  })

  ipcMain.handle('archive:append-message', async (_, payload) => appendMessage(payload))
  ipcMain.handle('archive:save-chat-file', async (_, payload) => saveChatFile(payload))
  ipcMain.handle('archive:load-history', async (_, payload) => loadHistory(payload))

  ipcMain.handle('archive:resolve-file', async (_, payload) => {
    const abs = resolveUnder(config.fileDir, payload?.relativePath)
    try {
      await fsp.access(abs)
      return { url: pathToFileURL(abs).href, absolutePath: abs }
    } catch {
      return null
    }
  })

  ipcMain.handle('archive:open-file', async (_, payload) => {
    const abs = resolveUnder(config.fileDir, payload?.relativePath)
    return shell.openPath(abs)
  })

  ipcMain.handle('archive:stats', async () => ({
    messages: await dirStats(config.messageDir),
    files: await dirStats(config.fileDir)
  }))
}

module.exports = { registerArchiveIpc }
