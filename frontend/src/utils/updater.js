/**
 * 简传桌面端客户端升级工具（渲染进程侧封装）
 *
 * - 只有 Electron 桌面端存在 window.jianchuanUpdater，Web 端全部返回空操作
 * - 升级源地址优先取用户配置；未配置时按当前后端地址自动推导：
 *     后端 192.168.0.103:8080 → 同机 Nginx 8088 的 /update/
 *     已经走 Nginx 8088          → 同源 /update/
 */
import { getApiBase } from './server.js'

function bridge() {
  return typeof window !== 'undefined' ? window.jianchuanUpdater : null
}

export function isDesktopUpdater() {
  return !!bridge()?.isDesktopUpdater
}

/** 按后端地址推导升级源地址（Nginx /update/ 目录） */
export function deriveUpdateUrl(apiBase) {
  const envUrl = import.meta.env.VITE_UPDATE_URL
  if (envUrl) return String(envUrl).trim()
  let raw = String(apiBase || '').trim()
  if (!raw) return ''
  if (!/^https?:\/\//i.test(raw)) {
    if (raw.startsWith('/')) return '' // 同源相对路径（Web 端），无法推导出独立升级源
    raw = 'http://' + raw
  }
  let u
  try {
    u = new URL(raw)
  } catch {
    return ''
  }
  if (!u.hostname) return ''
  const port = u.port || (u.protocol === 'https:' ? '443' : '80')
  // 后端直连端口 8080 → 升级文件由同机 Nginx 8088 托管
  const updatePort = port === '8080' ? '8088' : port
  const host = u.hostname.includes(':') ? `[${u.hostname}]` : u.hostname
  const suffix = (u.protocol === 'http:' && updatePort === '80') || (u.protocol === 'https:' && updatePort === '443')
    ? ''
    : `:${updatePort}`
  return `${u.protocol}//${host}${suffix}/update/`
}

/** 生效的升级源地址：用户配置优先，否则按当前后端地址推导 */
export async function resolveUpdateUrl(savedConfig) {
  const b = bridge()
  if (!b) return ''
  let cfg = savedConfig
  if (!cfg) {
    try {
      cfg = await b.getConfig()
    } catch {
      cfg = null
    }
  }
  if (cfg?.updateUrl) return cfg.updateUrl
  return deriveUpdateUrl(getApiBase())
}

export async function getConfig() {
  const b = bridge()
  if (!b) return null
  return b.getConfig()
}

/** 取走启动自动检查暂存的新版本信息 */
export async function takePending() {
  const b = bridge()
  if (!b) return null
  return b.getPending()
}

export async function saveConfig(patch) {
  const b = bridge()
  if (!b) return null
  return b.setConfig(patch)
}

export async function checkUpdate() {
  const b = bridge()
  if (!b) return null
  const url = await resolveUpdateUrl()
  if (!url) throw new Error('未配置升级源地址：请先连接后端，或在升级设置中填写')
  return b.check(url)
}

export async function downloadUpdate() {
  const b = bridge()
  if (!b) return null
  const url = await resolveUpdateUrl()
  if (!url) throw new Error('未配置升级源地址')
  return b.download(url)
}

export async function installUpdate() {
  const b = bridge()
  if (!b) return null
  const url = await resolveUpdateUrl()
  if (!url) throw new Error('未配置升级源地址')
  return b.install(url)
}

/** 订阅下载进度，返回取消订阅函数 */
export function onProgress(handler) {
  const b = bridge()
  if (!b) return () => {}
  return b.onProgress(handler)
}

/** 订阅启动自动检查结果，返回取消订阅函数 */
export function onAvailable(handler) {
  const b = bridge()
  if (!b) return () => {}
  return b.onAvailable(handler)
}
