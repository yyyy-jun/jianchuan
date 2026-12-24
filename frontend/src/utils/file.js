// =====================================================================
// 文件工具函数
// =====================================================================

/** 格式化文件大小（字节 → 人类可读） */
export function formatSize(bytes) {
  if (bytes < 1024) return bytes + ' B'
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB'
  if (bytes < 1024 * 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + ' MB'
  return (bytes / 1024 / 1024 / 1024).toFixed(2) + ' GB'
}

/** 生成 UUID（纯前端，给 fileId 用） */
export function uuid() {
  return 'xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx'.replace(/x/g, () =>
    Math.floor(Math.random() * 16).toString(16)
  )
}

/** 格式化时间戳 */
export function formatTime(ts) {
  const d = new Date(ts || Date.now())
  const h = String(d.getHours()).padStart(2, '0')
  const m = String(d.getMinutes()).padStart(2, '0')
  return `${h}:${m}`
}

/** 格式化完整日期时间 */
export function formatDateTime(ts) {
  const d = new Date(ts || Date.now())
  const pad = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

/** 计算文件的分块信息（返回数组） */
export function calcChunks(file, chunkSize = 10 * 1024 * 1024) {
  const totalChunks = Math.ceil(file.size / chunkSize)
  const chunks = []
  for (let i = 0; i < totalChunks; i++) {
    const start = i * chunkSize
    const end = Math.min(start + chunkSize, file.size)
    chunks.push({
      index: i,
      blob: file.slice(start, end)
    })
  }
  return chunks
}
