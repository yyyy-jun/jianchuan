/**
 * 后端服务器地址管理
 *
 * - Web 端：始终走同源 /api，由 Nginx / Vite 代理转发，不涉及用户填写
 * - 桌面端：后端 IP 不固定，由用户在登录页填写
 *   - 勾选"记住服务器地址" → 存 localStorage，下次启动自动带出
 *   - 不勾选 → 存 sessionStorage，仅本次运行有效，重启后需重新填写
 */
export const IS_DESKTOP = import.meta.env.VITE_DESKTOP === '1'

const PERSIST_KEY = 'jianchuan_server'
const SESSION_KEY = 'jianchuan_server_session'
/** 打包时可通过 .env.desktop 预置一个默认地址，留空则必须手填 */
const BUILD_DEFAULT = import.meta.env.VITE_API_BASE || ''

function readLocal(key) {
  try { return localStorage.getItem(key) || '' } catch { return '' }
}

function readSession() {
  try { return sessionStorage.getItem(SESSION_KEY) || '' } catch { return '' }
}

/**
 * 把用户输入整理成标准 base URL
 *
 * 支持的写法：192.168.0.103、192.168.0.103:8080、http://192.168.0.103:8080、http://192.168.0.103:8080/api
 * 统一输出：http://192.168.0.103:8080/api（协议缺省 http，端口缺省 8080，路径缺省 /api）
 *
 * @returns {string} 合法时返回标准地址，非法时返回空串
 */
export function normalizeServer(input) {
  let raw = String(input || '').trim()
  if (!raw) return ''
  if (!/^https?:\/\//i.test(raw)) raw = 'http://' + raw

  let url
  try { url = new URL(raw) } catch { return '' }
  if (!url.hostname) return ''

  const protocol = url.protocol === 'https:' ? 'https:' : 'http:'
  const port = url.port || (protocol === 'https:' ? '443' : '8080')
  let path = url.pathname.replace(/\/+$/, '')
  if (!path) path = '/api'

  return `${protocol}//${url.hostname}:${port}${path}`
}

/** 已"记住"的服务器地址（仅桌面端） */
export function getSavedServer() {
  return IS_DESKTOP ? readLocal(PERSIST_KEY) : ''
}

/** 当前生效的 API 根地址；桌面端未配置时返回空串 */
export function getApiBase() {
  if (!IS_DESKTOP) return BUILD_DEFAULT || '/api'
  return readSession() || readLocal(PERSIST_KEY) || normalizeServer(BUILD_DEFAULT) || ''
}

/**
 * 设置当前生效的服务器地址
 *
 * @param {string} input - 用户输入的地址
 * @param {boolean} persist - 是否长期记住（localStorage）
 * @returns {string} 标准化后的地址，非法时为空串
 */
export function setApiBase(input, persist) {
  const normalized = normalizeServer(input)
  if (!normalized) return ''
  try {
    sessionStorage.setItem(SESSION_KEY, normalized)
    if (persist) localStorage.setItem(PERSIST_KEY, normalized)
    else localStorage.removeItem(PERSIST_KEY)
  } catch { /* 存储不可用时仅本次内存生效 */ }
  return normalized
}

/** 把 API 根地址换算成 WebSocket 地址（http→ws，https→wss） */
export function toWsUrl(apiBase) {
  const parsed = new URL(apiBase, 'http://localhost')
  const proto = parsed.protocol === 'https:' ? 'wss:' : 'ws:'
  return `${proto}//${parsed.host}/api/ws/chat`
}
