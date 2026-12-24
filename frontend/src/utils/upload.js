/**
 * 文件分块上传工具
 *
 * 发送方用：select file → 切 10MB 块 → 逐块 PUT 到 /api/upload/chunk
 */

import axios from 'axios'
import { uuid } from './uuid.js'
import { getApiBase } from './server.js'

const CHUNK_SIZE = 10 * 1024 * 1024 // 10MB

/**
 * 把文件切成块并行上传，返回 Promise（带进度回调）。
 *
 * @param {File} file - HTML input 选的文件
 * @param {string} senderId - 发送方 userId
 * @param {Function} onProgress - (uploadedBytes, totalBytes) => void
 * @returns {Promise<{fileId, fileName, fileSize, diskName}>} diskName 为服务器真实落盘文件名
 */
export async function uploadFile(file, senderId, onProgress) {
  const fileId = uuid()
  const totalSize = file.size
  const totalChunks = Math.ceil(totalSize / CHUNK_SIZE)

  let uploaded = 0
  let chunkIndex = 0
  let diskName = null

  for (chunkIndex = 0; chunkIndex < totalChunks; chunkIndex++) {
    const start = chunkIndex * CHUNK_SIZE
    const end = Math.min(start + CHUNK_SIZE, totalSize)
    const chunkBlob = file.slice(start, end)

    const fd = new FormData()
    fd.append('fileId', fileId)
    fd.append('chunkIndex', chunkIndex)
    fd.append('totalChunks', totalChunks)
    fd.append('chunkSize', CHUNK_SIZE)
    fd.append('senderId', String(senderId))
    if (chunkIndex === 0) {
      fd.append('fileName', file.name)
      fd.append('fileSize', totalSize)
    }
    fd.append('file', chunkBlob, `${file.name}.part${chunkIndex}`)

    const token = localStorage.getItem('jianchuan_token')
    const resp = await axios.post(`${getApiBase()}/upload/chunk`, fd, {
      headers: {
        'Content-Type': 'multipart/form-data',
        'Authorization': 'Bearer ' + token
      }
    })
    if (resp.data?.diskName) diskName = resp.data.diskName

    uploaded += chunkBlob.size
    if (onProgress) onProgress(uploaded, totalSize)
  }

  return { fileId, fileName: file.name, fileSize: totalSize, diskName: diskName || file.name }
}

/**
 * 下载已接收的文件（浏览器原生下载，走服务器中转）。
 */
export function downloadFromServer(fileName) {
  const token = localStorage.getItem('jianchuan_token')
  const url = `${getApiBase()}/download?fileName=${encodeURIComponent(fileName)}&token=${encodeURIComponent(token || '')}`
  const a = document.createElement('a')
  a.href = url
  a.download = fileName
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
}
