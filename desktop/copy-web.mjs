import { cp, rm, access } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * 把 frontend 的桌面模式构建产物复制到 desktop/web，
 * electron-builder 只会打包 desktop 目录内的文件。
 *
 * 使用前先执行：cd frontend && npm run build:desktop
 */

const here = path.dirname(fileURLToPath(import.meta.url))
const src = path.resolve(here, '..', 'frontend', 'dist-desktop')
const dest = path.resolve(here, 'web')

try {
  await access(path.join(src, 'index.html'))
} catch {
  console.error(`[简传] 未找到桌面构建产物：${src}`)
  console.error('[简传] 请先在 frontend 目录执行：npm run build:desktop')
  process.exit(1)
}

await rm(dest, { recursive: true, force: true })
await cp(src, dest, { recursive: true })
console.log(`[简传] 已复制 ${src} -> ${dest}`)
