/**
 * 简传桌面端客户端升级模块（主进程）
 *
 * 升级不走公网：由单位内网 Nginx 的 /update/ 目录托管两个文件：
 *   - version.json       版本清单（version / fileName / size / sha512 / notes / publishedAt）
 *   - 简传-Setup-x.y.z.exe  electron-builder 产出的 NSIS 安装包
 *
 * 流程：检查清单 → 比对语义化版本 → 流式下载安装包（.part + sha512 校验）
 *      → 调用 NSIS 静默安装（/S /D=<当前安装目录>）→ 退出由安装完成后拉起新版本。
 *
 * 升级配置独立存 userData/update-settings.json，与归档目录配置互不影响。
 */
const fs = require('node:fs')
const fsp = fs.promises
const path = require('node:path')
const crypto = require('node:crypto')
const { spawn } = require('node:child_process')
const { Readable, Transform } = require('node:stream')
const { pipeline } = require('node:stream/promises')
const { app, ipcMain, BrowserWindow } = require('electron')

const DEFAULT_SETTINGS = {
  /** 升级源地址，例如 http://192.168.0.103:8088/update/；留空时由渲染进程按后端地址推导后传回 */
  updateUrl: '',
  /** 启动后自动检查更新 */
  autoCheck: true
}

let settings = null
let installing = false
/** 启动自动检查结果暂存：渲染进程可能还在登录页，进入聊天页后再来取走 */
let pendingAvailable = null

function settingsPath() {
  return path.join(app.getPath('userData'), 'update-settings.json')
}

function loadSettings() {
  if (settings) return settings
  settings = { ...DEFAULT_SETTINGS }
  try {
    const raw = JSON.parse(fs.readFileSync(settingsPath(), 'utf8'))
    settings = { ...settings, ...raw }
  } catch {
    /* 首次运行没有配置文件，使用默认值 */
  }
  return settings
}

function saveSettings() {
  fs.mkdirSync(path.dirname(settingsPath()), { recursive: true })
  fs.writeFileSync(settingsPath(), JSON.stringify(settings, null, 2), 'utf8')
}

function ensureSlash(url) {
  return String(url || '').trim().replace(/\/+$/, '') + '/'
}

/** 规范化升级源地址：只接受 http/https；允许用户只填 host:port，默认补 http:// */
function normalizeUpdateUrl(input) {
  let raw = String(input || '').trim()
  if (!raw) return ''
  if (!/^https?:\/\//i.test(raw)) raw = 'http://' + raw
  let u
  try {
    u = new URL(raw)
  } catch {
    return ''
  }
  if (!u.hostname) return ''
  let p = u.pathname.replace(/\/+$/, '')
  if (!p) p = '/update'
  return `${u.protocol}//${u.host}${p}/`
}

/** 安装包文件名只允许普通文件名，杜绝路径穿越 */
function safeInstallerName(name) {
  const base = path.basename(String(name || '').trim())
  if (!base || base !== String(name || '').trim() || /[\\/:*?"<>|]/.test(base)) {
    throw new Error('更新清单中的安装包文件名不合法')
  }
  return base
}

/** 语义化版本对比：返回 1 / 0 / -1 */
function compareVersion(a, b) {
  const pa = String(a || '0').replace(/^v/i, '').split(/[.\-+]/).map(x => parseInt(x, 10) || 0)
  const pb = String(b || '0').replace(/^v/i, '').split(/[.\-+]/).map(x => parseInt(x, 10) || 0)
  const len = Math.max(pa.length, pb.length)
  for (let i = 0; i < len; i++) {
    const x = pa[i] || 0
    const y = pb[i] || 0
    if (x !== y) return x > y ? 1 : -1
  }
  return 0
}

function sha512Hex(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha512')
    const stream = fs.createReadStream(filePath)
    stream.on('error', reject)
    stream.on('data', chunk => hash.update(chunk))
    stream.on('end', () => resolve(hash.digest('hex')))
  })
}

function downloadsDir() {
  const dir = path.join(app.getPath('userData'), 'updates')
  fs.mkdirSync(dir, { recursive: true })
  return dir
}

function broadcast(channel, payload) {
  for (const win of BrowserWindow.getAllWindows()) {
    if (!win.isDestroyed()) win.webContents.send(channel, payload)
  }
}

async function fetchManifest(updateUrl) {
  const base = normalizeUpdateUrl(updateUrl)
  if (!base) throw new Error('未配置升级源地址')
  const manifestUrl = new URL('version.json', base).href
  let res
  try {
    res = await fetch(manifestUrl, { cache: 'no-store', signal: AbortSignal.timeout(10000) })
  } catch (e) {
    throw new Error(`无法连接升级服务器（${base}）：${e.message || e.name}`)
  }
  if (!res.ok) throw new Error(`获取版本清单失败：HTTP ${res.status}`)
  let data
  try {
    data = await res.json()
  } catch {
    throw new Error('版本清单不是合法的 JSON')
  }
  if (!data || !data.version || !data.fileName) throw new Error('版本清单缺少 version / fileName')
  return {
    base,
    manifestUrl,
    manifest: {
      version: String(data.version),
      fileName: safeInstallerName(data.fileName),
      size: Number(data.size) || 0,
      sha512: String(data.sha512 || '').toLowerCase(),
      notes: String(data.notes || ''),
      publishedAt: String(data.publishedAt || ''),
      minVersion: data.minVersion ? String(data.minVersion) : ''
    }
  }
}

/** 检查更新：只读，不下载 */
async function checkUpdate(updateUrl) {
  const url = updateUrl || loadSettings().updateUrl
  const { base, manifest } = await fetchManifest(url)
  const currentVersion = app.getVersion()
  const hasUpdate = compareVersion(manifest.version, currentVersion) > 0
  const tooOld = !!manifest.minVersion && compareVersion(currentVersion, manifest.minVersion) < 0
  return {
    currentVersion,
    hasUpdate,
    tooOld,
    minVersion: manifest.minVersion,
    latest: manifest,
    updateUrl: base,
    downloadUrl: new URL(encodeURIComponent(manifest.fileName), base).href
  }
}

/** 下载安装包并校验 sha512；已存在且校验通过则直接复用 */
async function downloadUpdate(updateUrl) {
  const info = await checkUpdate(updateUrl)
  const { latest, updateUrl: base } = info
  const target = path.join(downloadsDir(), latest.fileName)
  const part = target + '.part'

  // 已有完整包：大小与 sha512 都匹配就直接复用
  try {
    const st = await fsp.stat(target)
    if ((!latest.size || st.size === latest.size) && (!latest.sha512 || (await sha512Hex(target)) === latest.sha512)) {
      broadcast('update:progress', { phase: 'done', percent: 100, received: st.size, total: st.size })
      return { ok: true, filePath: target, version: latest.version, size: st.size, reused: true }
    }
  } catch {
    /* 尚未下载过 */
  }

  const url = new URL(encodeURIComponent(latest.fileName), base).href
  let res
  try {
    res = await fetch(url, { cache: 'no-store', signal: AbortSignal.timeout(30 * 60 * 1000) })
  } catch (e) {
    throw new Error(`下载安装包失败：${e.message || e.name}`)
  }
  if (!res.ok || !res.body) throw new Error(`下载安装包失败：HTTP ${res.status}`)

  const total = Number(res.headers.get('content-length')) || latest.size || 0
  let received = 0
  let lastEmit = 0
  const hash = crypto.createHash('sha512')

  // 用 Transform 边计数/哈希/报进度边透传，避免给可读流再挂 data 监听导致与 pipeline 争抢数据
  const meter = new Transform({
    transform(chunk, _enc, callback) {
      try {
        hash.update(chunk)
        received += chunk.length
        const now = Date.now()
        if (now - lastEmit >= 200 || (total && received >= total)) {
          lastEmit = now
          broadcast('update:progress', {
            phase: 'download',
            received,
            total,
            percent: total ? Math.min(100, Math.round((received / total) * 100)) : 0
          })
        }
        callback(null, chunk)
      } catch (e) {
        callback(e)
      }
    }
  })

  await pipeline(Readable.fromWeb(res.body), meter, fs.createWriteStream(part))
  const digest = hash.digest('hex').toLowerCase()

  if (latest.size && received !== latest.size) {
    await fsp.rm(part, { force: true })
    throw new Error(`安装包大小不一致：期望 ${latest.size} 字节，实际 ${received} 字节`)
  }
  if (latest.sha512 && digest !== latest.sha512) {
    await fsp.rm(part, { force: true })
    throw new Error('安装包校验失败（sha512 不一致），已删除损坏文件')
  }
  await fsp.rm(target, { force: true })
  await fsp.rename(part, target)
  broadcast('update:progress', { phase: 'done', percent: 100, received, total: total || received })
  return { ok: true, filePath: target, version: latest.version, size: received, reused: false }
}

/** 静默安装：NSIS /S + /D=<当前安装目录>，随后退出当前进程 */
async function installUpdate(updateUrl) {
  if (installing) return { ok: false, message: '正在安装更新，请稍候' }
  const info = await checkUpdate(updateUrl)
  const filePath = path.join(downloadsDir(), info.latest.fileName)
  try {
    await fsp.access(filePath)
  } catch {
    return { ok: false, message: '安装包尚未下载完成' }
  }

  installing = true
  const installDir = path.dirname(app.getPath('exe'))
  try {
    const child = spawn(filePath, ['/S', `/D=${installDir}`], {
      detached: true,
      stdio: 'ignore',
      windowsHide: true
    })
    child.on('error', err => console.error('[简传升级] 启动安装程序失败:', err))
    child.unref()
  } catch (e) {
    installing = false
    throw new Error('启动安装程序失败：' + (e.message || e))
  }

  // 给安装程序留出启动时间，再退出当前实例
  setTimeout(() => app.quit(), 400)
  return { ok: true, installing: true, version: info.latest.version, installDir }
}

/** 启动后静默检查一次（仅在配置了升级源且开启自动检查时） */
async function autoCheckOnStartup() {
  const s = loadSettings()
  if (!s.autoCheck || !s.updateUrl) return
  try {
    const info = await checkUpdate(s.updateUrl)
    if (info.hasUpdate) {
      pendingAvailable = info
      broadcast('update:available', info)
    }
  } catch (e) {
    console.warn('[简传升级] 启动自动检查失败:', e.message)
  }
}

function registerUpdaterIpc() {
  // 允许渲染进程在未配置升级源时，按当前后端地址推导后同步过来（仅内存，不强制落盘）
  ipcMain.handle('update:get-config', () => ({ ...loadSettings(), currentVersion: app.getVersion() }))

  ipcMain.handle('update:set-config', (_, patch = {}) => {
    const next = { ...loadSettings() }
    if (patch.updateUrl !== undefined) next.updateUrl = normalizeUpdateUrl(patch.updateUrl)
    if (patch.autoCheck !== undefined) next.autoCheck = !!patch.autoCheck
    settings = next
    saveSettings()
    return { ...settings, currentVersion: app.getVersion() }
  })

  // 取走启动自动检查暂存的新版本信息（取一次即清空）
  ipcMain.handle('update:get-pending', () => {
    const info = pendingAvailable
    pendingAvailable = null
    return info
  })

  // updateUrl 缺省时使用已保存的升级源；渲染进程可按当前后端地址推导后传入
  ipcMain.handle('update:check', async (_, updateUrl) => checkUpdate(updateUrl))
  ipcMain.handle('update:download', async (_, updateUrl) => downloadUpdate(updateUrl))
  ipcMain.handle('update:install', async (_, updateUrl) => installUpdate(updateUrl))
}

module.exports = { registerUpdaterIpc, autoCheckOnStartup, normalizeUpdateUrl, compareVersion }
