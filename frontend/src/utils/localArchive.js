/**
 * 桌面端本机归档桥接
 *
 * 仅桌面端（Electron preload 注入 window.jianchuanFS）可用。
 * Web 端所有方法返回空值，调用方须先用 isLocalArchive() 判断。
 */
import { getApiBase } from './server.js'

export function isLocalArchive() {
  return typeof window !== 'undefined' && !!window.jianchuanFS?.isDesktopArchive
}

function bridge() {
  return isLocalArchive() ? window.jianchuanFS : null
}

export function getConfig() {
  return bridge()?.getConfig() || Promise.resolve(null)
}

export function chooseDir(which) {
  return bridge()?.chooseDir(which) || Promise.resolve(null)
}

export function setConfig(patch) {
  return bridge()?.setConfig(patch) || Promise.resolve(null)
}

export function openDir(which) {
  return bridge()?.openDir(which) || Promise.resolve(null)
}

export function stats() {
  return bridge()?.stats() || Promise.resolve(null)
}

export function appendMessage(conversationKey, message) {
  if (!conversationKey || !message) return Promise.resolve(null)
  return bridge()?.appendMessage({ conversationKey, message }) || Promise.resolve(null)
}

export function loadHistory(conversationKey, beforeId = null, limit = 30) {
  return bridge()?.loadHistory({ conversationKey, beforeId, limit }) || Promise.resolve({ items: [], hasMore: false })
}

export function resolveFile(relativePath) {
  if (!relativePath) return Promise.resolve(null)
  return bridge()?.resolveFile({ relativePath }) || Promise.resolve(null)
}

export function openFile(relativePath) {
  if (!relativePath) return Promise.resolve(null)
  return bridge()?.openFile({ relativePath }) || Promise.resolve(null)
}

/** 把前端消息对象转为可写入 JSONL 的纯数据记录 */
export function toArchiveRecord(conversationKey, msg) {
  return {
    clientMsgId: msg.clientMsgId || null,
    serverId: msg.serverId != null ? msg.serverId : null,
    conversationKey,
    from: msg.originalFrom != null ? String(msg.originalFrom) : (msg.from === 'me' ? null : String(msg.from || '')),
    to: msg.to != null ? String(msg.to) : null,
    groupId: msg.groupId != null ? msg.groupId : null,
    senderName: msg.senderName || null,
    type: msg.type || 'CHAT',
    contentType: msg.contentType || null,
    content: msg.content || null,
    fileId: msg.fileId || null,
    fileName: msg.fileName || null,
    diskName: msg.diskName || null,
    fileSize: msg.fileSize != null ? msg.fileSize : null,
    fileRelPath: msg.fileRelPath || null,
    timestamp: msg.timestamp || Date.now()
  }
}

/** 从本机 JSONL 记录还原成 buildLocalMessage 可识别的原始消息 */
export function archiveRecordToRaw(rec) {
  return {
    id: rec.serverId != null ? rec.serverId : null,
    clientMsgId: rec.clientMsgId,
    from: rec.from,
    to: rec.to || null,
    groupId: rec.groupId != null ? rec.groupId
      : (rec.to && String(rec.to).startsWith('G:') ? Number(String(rec.to).slice(2)) : null),
    senderName: rec.senderName,
    type: rec.type === 'IMAGE' ? 'CHAT' : rec.type,
    contentType: rec.type === 'IMAGE' ? 'IMAGE' : rec.contentType,
    content: rec.content,
    fileId: rec.fileId,
    fileName: rec.fileName,
    diskName: rec.diskName || null,
    fileSize: rec.fileSize,
    fileRelPath: rec.fileRelPath,
    timestamp: rec.timestamp,
    localArchive: true
  }
}

/** 把聊天中的图片/文件流式拉回本机 fileDir，返回相对路径 */
export async function saveChatFile({ fileId, fileName, diskName, conversationKey, fileSize, timestamp }) {
  const b = bridge()
  if (!b || !fileName) return null
  const apiBase = getApiBase()
  const token = localStorage.getItem('jianchuan_token') || ''
  if (!apiBase) return null
  try {
    return await b.saveChatFile({
      apiBase, token, fileId, fileName, diskName, conversationKey, fileSize, timestamp
    })
  } catch (e) {
    console.warn('[简传归档] 下载文件到本机失败:', e)
    return null
  }
}
