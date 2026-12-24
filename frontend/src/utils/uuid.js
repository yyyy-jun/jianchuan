/** 简单 UUID（前端生成 fileId 用） */
export function uuid() {
  return 'f' + Date.now().toString(16) + Math.random().toString(16).slice(2, 10)
}
