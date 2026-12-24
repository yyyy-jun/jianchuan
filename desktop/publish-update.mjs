import { createHash } from 'node:crypto'
import { copyFile, mkdir, readFile, readdir, rename, rm, stat, writeFile } from 'node:fs/promises'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

/**
 * 简传桌面端升级包一键发布（npm run publish:update）
 *
 * 把 electron-builder 打出的 NSIS 安装包发布到 Nginx 的 /update/ 目录：
 *   1. 计算安装包大小与 sha512
 *   2. 生成 version.json（桌面端启动检查/手动检查都读它）
 *   3. 复制安装包到 update-repo，并清理旧版本安装包
 *
 * 用法：
 *   node publish-update.mjs [--dir=release_final] [--notes="更新说明"]
 *   也可加 --version=1.0.1 --repo=D:/workspace/简传/update-repo
 *
 * 默认：
 *   - 版本号取 desktop/package.json 的 version
 *   - 发布目录取 D:/workspace/简传/update-repo（对应 Nginx location /update/）
 *   - 自动在 desktop 下寻找包含 简传-Setup-<version>.exe 的最新输出目录
 */

const here = path.dirname(fileURLToPath(import.meta.url))
const projectRoot = path.dirname(here)

function parseArgs(argv) {
  const args = {}
  for (const item of argv.slice(2)) {
    const m = /^--([^=]+)(?:=([\s\S]*))?$/.exec(item)
    if (m) args[m[1]] = m[2] ?? 'true'
  }
  return args
}

const args = parseArgs(process.argv)

function formatSize(bytes) {
  if (bytes >= 1024 ** 3) return (bytes / 1024 ** 3).toFixed(2) + ' GB'
  if (bytes >= 1024 ** 2) return (bytes / 1024 ** 2).toFixed(1) + ' MB'
  if (bytes >= 1024) return (bytes / 1024).toFixed(0) + ' KB'
  return bytes + ' B'
}

async function findInstaller(version, explicitDir) {
  const fileName = `简传-Setup-${version}.exe`
  if (explicitDir) {
    const p = path.resolve(here, explicitDir, fileName)
    await stat(p)
    return p
  }
  const candidates = ['release_final', 'release_verify', 'release']
  for (const dir of candidates) {
    const p = path.join(here, dir, fileName)
    try {
      await stat(p)
      return p
    } catch {
      /* 继续找 */
    }
  }
  // 兜底：扫描 desktop 下所有 release* 目录
  const entries = await readdir(here, { withFileTypes: true })
  for (const entry of entries) {
    if (!entry.isDirectory() || !entry.name.startsWith('release')) continue
    const p = path.join(here, entry.name, fileName)
    try {
      await stat(p)
      return p
    } catch {
      /* 忽略 */
    }
  }
  throw new Error(`未找到安装包 ${fileName}，请先执行 npm run pack（或通过 --dir= 指定输出目录）`)
}

async function sha512(filePath) {
  const hash = createHash('sha512')
  hash.update(await readFile(filePath))
  return hash.digest('hex')
}

const pkg = JSON.parse(await readFile(path.join(here, 'package.json'), 'utf8'))
const version = String(args.version || pkg.version || '').trim()
if (!/^\d+\.\d+\.\d+/.test(version)) throw new Error(`版本号不合法：${version}`)

const repoDir = path.resolve(args.repo || process.env.JIANCHUAN_UPDATE_REPO || path.join(projectRoot, 'update-repo'))
const installerPath = await findInstaller(version, args.dir)
const installer = await stat(installerPath)
const fileName = path.basename(installerPath)

const digest = await sha512(installerPath)
const notes = String(args.notes || process.env.JIANCHUAN_UPDATE_NOTES || '')

await mkdir(repoDir, { recursive: true })

// 复制安装包到升级仓库（先 copy 到临时文件再改名，避免下载到半个包）
const targetExe = path.join(repoDir, fileName)
const tmpExe = targetExe + '.tmp'
await copyFile(installerPath, tmpExe)
await rm(targetExe, { force: true })
await rename(tmpExe, targetExe)

const manifest = {
  version,
  fileName,
  size: installer.size,
  sha512: digest,
  notes: notes || `简传桌面端 v${version} 更新`,
  publishedAt: new Date().toISOString(),
  minVersion: args.minVersion ? String(args.minVersion) : undefined
}
const targetManifest = path.join(repoDir, 'version.json')
const tmpManifest = targetManifest + '.tmp'
await writeFile(tmpManifest, JSON.stringify(manifest, null, 2), 'utf8')
await rename(tmpManifest, targetManifest)

// 清理旧版本安装包，只保留当前版本（节省磁盘）
const all = await readdir(repoDir)
let removed = 0
for (const name of all) {
  if (name.startsWith('简传-Setup-') && name.endsWith('.exe') && name !== fileName) {
    await rm(path.join(repoDir, name), { force: true })
    removed++
  }
}

console.log('======================================')
console.log('  简传桌面端升级包已发布')
console.log('  版本:      ' + version)
console.log('  安装包:    ' + fileName + ' (' + formatSize(installer.size) + ')')
console.log('  SHA-512:   ' + digest.slice(0, 24) + '…')
console.log('  发布目录:  ' + repoDir)
console.log('  清理旧包:  ' + removed + ' 个')
console.log('  访问地址:  http://<服务器>:8088/update/version.json')
console.log('======================================')
