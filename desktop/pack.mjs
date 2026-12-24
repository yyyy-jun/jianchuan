import { spawn } from 'node:child_process'
import { access, mkdir, rm, writeFile } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * 一键打包脚本（npm run pack）
 *
 * 做两件事，避免在 Windows 上踩坑：
 * 1. 固定 Electron / electron-builder 的国内镜像与项目内缓存目录，
 *    避免向 %LOCALAPPDATA% 写入被拒绝。
 * 2. 预置 winCodeSign：该压缩包内含 macOS 符号链接，
 *    Windows 普通账户解压会因权限失败，这里排除 darwin/linux 后手动解压。
 */

const here = path.dirname(fileURLToPath(import.meta.url))
const cacheRoot = path.join(here, '.builder-cache')
const binaryMirror = 'https://npmmirror.com/mirrors/electron-builder-binaries/'

process.env.ELECTRON_MIRROR = 'https://npmmirror.com/mirrors/electron/'
process.env.ELECTRON_BUILDER_BINARIES_MIRROR = binaryMirror
process.env.ELECTRON_CACHE = path.join(here, '.electron-cache')
process.env.electron_config_cache = process.env.ELECTRON_CACHE
process.env.ELECTRON_BUILDER_CACHE = cacheRoot

const winCodeSignDir = path.join(cacheRoot, 'winCodeSign', '2.6.0')
const signtoolPath = path.join(winCodeSignDir, 'windows-10', 'x64', 'signtool.exe')

async function ensureWinCodeSign() {
  try {
    await access(signtoolPath)
    return
  } catch {
    // 缓存缺失，下面重新准备
  }

  const archiveUrl = `${binaryMirror}winCodeSign-2.6.0/winCodeSign-2.6.0.7z`
  const archivePath = path.join(cacheRoot, 'winCodeSign-2.6.0.7z')
  await mkdir(cacheRoot, { recursive: true })

  console.log(`[简传] 下载 winCodeSign：${archiveUrl}`)
  const response = await fetch(archiveUrl)
  if (!response.ok) throw new Error(`下载 winCodeSign 失败：HTTP ${response.status}`)
  await writeFile(archivePath, Buffer.from(await response.arrayBuffer()))

  const sevenZip = path.join(here, 'node_modules', '7zip-bin', 'win', 'x64', '7za.exe')
  await rm(winCodeSignDir, { recursive: true, force: true })
  await new Promise((resolve, reject) => {
    const child = spawn(
      sevenZip,
      ['x', archivePath, `-o${winCodeSignDir}`, '-y', '-xr!darwin', '-xr!linux', '-x!*.DS_Store'],
      { stdio: 'inherit' }
    )
    child.on('exit', code => (code === 0 ? resolve() : reject(new Error(`解压 winCodeSign 失败，退出码 ${code}`))))
    child.on('error', reject)
  })
  await rm(archivePath, { force: true })
  await access(signtoolPath)
  console.log('[简传] winCodeSign 准备完成')
}

await ensureWinCodeSign()

// 可选输出目录覆盖：node pack.mjs --out=release_v101（release 被占用时使用）
const outArg = process.argv.find(item => item.startsWith('--out='))
const outDir = outArg ? outArg.slice('--out='.length).trim() : ''
const builderArgs = ['--win', 'nsis']
if (outDir) builderArgs.push(`--config.directories.output=${outDir}`)

const builderBin = path.join(here, 'node_modules', '.bin', process.platform === 'win32' ? 'electron-builder.cmd' : 'electron-builder')
const builder = spawn(builderBin, builderArgs, {
  stdio: 'inherit',
  env: process.env,
  shell: process.platform === 'win32'
})
builder.on('exit', code => process.exit(code ?? 1))
builder.on('error', error => {
  console.error('[简传] 启动 electron-builder 失败：', error.message)
  process.exit(1)
})
