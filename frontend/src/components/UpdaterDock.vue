<template>
  <!-- 左下角版本号：桌面端可点击检查/升级；有新版本时高亮提示 -->
  <div class="version-dock-wrap">
    <button
      v-if="isDesktopUpdaterMode"
      type="button"
      class="version-dock"
      :class="{ 'has-update': hasUpdate }"
      :title="hasUpdate ? '发现新版本，点击查看并升级' : '点击检查更新'"
      @click="openUpdateDialog(!hasUpdate)"
    >
      <span v-if="hasUpdate" class="version-dock-dot"></span>
      <span class="version-dock-current">简传 v{{ displayVersion }}</span>
      <span v-if="hasUpdate" class="version-dock-new">有新版本 v{{ updateState.latest?.version }}</span>
    </button>
    <span v-else class="version-dock static" title="简传 Web 端">
      <span class="version-dock-current">简传 v{{ displayVersion }}</span>
    </span>
  </div>

  <!-- 桌面端客户端升级弹窗 -->
  <el-dialog v-if="isDesktopUpdaterMode" v-model="updateVisible" title="客户端升级" width="580px" append-to-body>
    <div class="update-body">
      <div class="update-row">
        <span class="update-label">当前版本</span>
        <span class="update-value">v{{ updateState.currentVersion || '—' }}</span>
      </div>
      <div v-if="updateState.latest" class="update-row">
        <span class="update-label">最新版本</span>
        <span class="update-value">
          v{{ updateState.latest.version }}
          <el-tag v-if="updateState.hasUpdate" type="success" size="small" style="margin-left:6px">可升级</el-tag>
          <el-tag v-else type="info" size="small" style="margin-left:6px">已是最新</el-tag>
        </span>
      </div>
      <div v-if="updateState.hasUpdate && updateState.latest.notes" class="update-notes">
        <div class="update-notes-title">更新说明</div>
        <pre class="update-notes-text">{{ updateState.latest.notes }}</pre>
      </div>
      <div v-if="updateState.hasUpdate && updateState.latest.fileName" class="update-row">
        <span class="update-label">安装包</span>
        <span class="update-value">{{ updateState.latest.fileName }}（{{ formatBytes(updateState.latest.size) }}）</span>
      </div>
      <div v-if="updateState.tooOld" class="update-warn">
        当前版本低于最低支持版本 v{{ updateState.minVersion }}，建议立即升级。
      </div>

      <div v-if="updateState.phase === 'checking'" class="update-hint-line">正在检查更新…</div>
      <div v-else-if="updateState.phase === 'latest'" class="update-ok">当前已是最新版本。</div>
      <div v-else-if="updateState.phase === 'downloading'" class="update-progress">
        <el-progress :percentage="updateState.percent" :stroke-width="14" />
        <div class="update-progress-text">
          正在下载 {{ formatBytes(updateState.received) }} / {{ formatBytes(updateState.total) }}
        </div>
      </div>
      <div v-else-if="updateState.phase === 'downloaded'" class="update-ok">
        安装包已下载并通过 SHA-512 校验，点击「安装并重启」即可完成升级。
      </div>
      <div v-else-if="updateState.phase === 'installing'" class="update-ok">
        安装程序已启动，客户端即将退出；安装完成后会自动重新打开。
      </div>
      <div v-if="updateState.error" class="update-error">{{ updateState.error }}</div>

      <div class="update-source">
        <div class="update-notes-title">升级设置</div>
        <el-form label-width="86px" size="small">
          <el-form-item label="升级源">
            <el-input v-model="updateConfig.updateUrl" :placeholder="derivedUpdateUrl || 'http://服务器:8088/update/'" clearable />
          </el-form-item>
          <el-form-item label="启动检查">
            <el-switch v-model="updateConfig.autoCheck" />
            <span class="text-muted" style="margin-left:10px; font-size:12px">启动后静默检查，发现新版本只提示、不强制升级</span>
          </el-form-item>
        </el-form>
        <div class="update-hint">
          留空则自动按当前后端地址推导（8080 → 同机 8088 的 /update/）。当前生效：{{ effectiveUpdateUrl || '尚未确定' }}
        </div>
      </div>
    </div>
    <template #footer>
      <el-button @click="updateVisible = false">关闭</el-button>
      <el-button :loading="updateState.phase === 'checking'" @click="doCheckUpdate(true)">检查更新</el-button>
      <el-button
        v-if="updateState.hasUpdate && updateState.phase !== 'downloaded' && updateState.phase !== 'installing'"
        type="primary"
        :loading="updateState.phase === 'downloading'"
        @click="doDownloadUpdate"
      >下载更新</el-button>
      <el-button
        v-if="updateState.hasUpdate && (updateState.phase === 'downloaded' || updateState.phase === 'installing')"
        type="success"
        :loading="updateState.phase === 'installing'"
        @click="doInstallUpdate"
      >安装并重启</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
/**
 * 左下角版本号 + 桌面端客户端升级（全局挂载在 Main.vue）
 *
 * - Web 端：只显示前端构建版本号（vite define __APP_VERSION__），无升级能力
 * - 桌面端：显示客户端 app.getVersion()；启动/进入主页后同步升级源并检查，
 *   发现新版本时左下角显示「有新版本 vX.Y.Z」，点击打开升级弹窗
 */
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { ElMessage, ElMessageBox, ElNotification } from 'element-plus'
import * as updater from '../utils/updater.js'
import { getApiBase } from '../utils/server.js'

const isDesktopUpdaterMode = updater.isDesktopUpdater()
// 构建时由 vite.config.js 注入的前端版本号（与 desktop/package.json 同步维护）
const webVersion = typeof __APP_VERSION__ !== 'undefined' ? __APP_VERSION__ : ''

const updateVisible = ref(false)
const derivedUpdateUrl = ref(updater.isDesktopUpdater() ? updater.deriveUpdateUrl(getApiBase()) : '')
const updateConfig = ref({ updateUrl: '', autoCheck: true })
const updateState = ref({
  currentVersion: '',
  hasUpdate: false,
  tooOld: false,
  minVersion: '',
  latest: null,
  phase: 'idle', // idle | checking | latest | available | downloading | downloaded | installing
  percent: 0,
  received: 0,
  total: 0,
  error: ''
})

const displayVersion = computed(() => updateState.value.currentVersion || webVersion || '—')
const hasUpdate = computed(() => !!updateState.value.hasUpdate)
const effectiveUpdateUrl = computed(() => {
  const custom = (updateConfig.value.updateUrl || '').trim()
  return custom || derivedUpdateUrl.value
})

function formatBytes(n) {
  const v = Number(n) || 0
  if (v >= 1024 ** 3) return (v / 1024 ** 3).toFixed(2) + ' GB'
  if (v >= 1024 ** 2) return (v / 1024 ** 2).toFixed(1) + ' MB'
  if (v >= 1024) return (v / 1024).toFixed(0) + ' KB'
  return v + ' B'
}

async function openUpdateDialog(checkNow = true) {
  if (!isDesktopUpdaterMode) return
  updateVisible.value = true
  derivedUpdateUrl.value = updater.deriveUpdateUrl(getApiBase())
  try {
    const cfg = await updater.getConfig()
    if (cfg) {
      updateState.value.currentVersion = cfg.currentVersion || updateState.value.currentVersion
      updateConfig.value.updateUrl = cfg.updateUrl || ''
      updateConfig.value.autoCheck = cfg.autoCheck !== false
    }
  } catch (e) {
    console.warn('[简传升级] 读取升级配置失败:', e)
  }
  if (checkNow) doCheckUpdate(false)
}

async function persistUpdateConfig() {
  try {
    const saved = await updater.saveConfig({
      updateUrl: updateConfig.value.updateUrl,
      autoCheck: !!updateConfig.value.autoCheck
    })
    if (saved) {
      updateConfig.value.updateUrl = saved.updateUrl || ''
      updateConfig.value.autoCheck = saved.autoCheck !== false
      derivedUpdateUrl.value = updater.deriveUpdateUrl(getApiBase())
    }
  } catch (e) {
    console.warn('[简传升级] 保存升级配置失败:', e)
  }
}

async function doCheckUpdate(saveSettings = true) {
  if (!isDesktopUpdaterMode) return
  updateState.value = { ...updateState.value, phase: 'checking', error: '' }
  try {
    if (saveSettings) await persistUpdateConfig()
    const info = await updater.checkUpdate()
    if (!info) throw new Error('升级模块不可用')
    updateState.value = {
      ...updateState.value,
      currentVersion: info.currentVersion,
      hasUpdate: !!info.hasUpdate,
      tooOld: !!info.tooOld,
      minVersion: info.minVersion || '',
      latest: info.latest,
      phase: info.hasUpdate ? 'available' : 'latest',
      percent: 0,
      received: 0,
      total: info.latest?.size || 0,
      error: ''
    }
  } catch (e) {
    updateState.value = { ...updateState.value, phase: 'idle', error: e.message || String(e) }
  }
}

async function doDownloadUpdate() {
  if (!isDesktopUpdaterMode) return
  updateState.value = {
    ...updateState.value,
    phase: 'downloading',
    percent: 0,
    received: 0,
    total: updateState.value.latest?.size || 0,
    error: ''
  }
  try {
    const res = await updater.downloadUpdate()
    if (!res?.ok) throw new Error('下载安装包失败')
    updateState.value = { ...updateState.value, phase: 'downloaded', percent: 100 }
    ElMessage.success('安装包已下载并通过校验')
  } catch (e) {
    updateState.value = { ...updateState.value, phase: 'available', error: e.message || String(e) }
  }
}

async function doInstallUpdate() {
  if (!isDesktopUpdaterMode) return
  try {
    await ElMessageBox.confirm(
      '将关闭简传并静默安装新版本，安装完成后会自动重新打开。确定现在安装吗？',
      '安装更新',
      { type: 'warning', confirmButtonText: '安装并重启', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  updateState.value = { ...updateState.value, phase: 'installing', error: '' }
  try {
    const res = await updater.installUpdate()
    if (res && res.ok === false) {
      updateState.value = { ...updateState.value, phase: 'downloaded', error: res.message || '安装失败' }
      return
    }
    ElMessage.success('安装程序已启动，客户端即将退出并重启')
  } catch (e) {
    updateState.value = { ...updateState.value, phase: 'downloaded', error: e.message || String(e) }
  }
}

function notifyUpdateAvailable(info) {
  if (!info?.hasUpdate) return
  const version = String(info.latest?.version || '')
  updateState.value = {
    ...updateState.value,
    currentVersion: info.currentVersion,
    hasUpdate: true,
    tooOld: !!info.tooOld,
    minVersion: info.minVersion || '',
    latest: info.latest
  }
  // 同一版本只弹一次通知（启动暂存结果与事件广播可能重复送达）
  if (version && version === lastNotifiedVersion) return
  lastNotifiedVersion = version
  ElNotification({
    title: `发现新版本 v${info.latest?.version}`,
    message: `当前版本 v${info.currentVersion}，点击查看更新内容`,
    type: 'info',
    duration: 8000,
    onClick: () => openUpdateDialog(false)
  })
}

let updateProgressUnsub = null
let updateAvailableUnsub = null
let lastNotifiedVersion = ''

/**
 * 首次进入主页时同步升级源并补检：
 * - 新装客户端 updateUrl 为空，主进程启动自动检查会直接跳过；
 *   这里按当前后端地址推导 /update/ 写入配置，并立即检查一次，之后每次启动都能自动检查。
 * - 已有升级源时，取走主进程在登录页期间暂存的检查结果。
 */
async function bootstrapUpdater() {
  const cfg = await updater.getConfig()
  if (!cfg) return
  const autoCheck = cfg.autoCheck !== false
  if (!cfg.updateUrl) {
    const derived = updater.deriveUpdateUrl(getApiBase())
    if (!derived) return
    const saved = await updater.saveConfig({ updateUrl: derived, autoCheck })
    updateConfig.value.updateUrl = saved?.updateUrl || derived
    derivedUpdateUrl.value = updater.deriveUpdateUrl(getApiBase())
    if (autoCheck) {
      const info = await updater.checkUpdate()
      if (info?.hasUpdate) notifyUpdateAvailable(info)
    }
    return
  }
  const pending = await updater.takePending()
  if (pending) notifyUpdateAvailable(pending)
}

function setupUpdaterSubscriptions() {
  if (!isDesktopUpdaterMode) return
  updateProgressUnsub = updater.onProgress(p => {
    if (!p || updateState.value.phase !== 'downloading') return
    updateState.value = {
      ...updateState.value,
      received: Number(p.received) || 0,
      total: Number(p.total) || updateState.value.total,
      percent: Number(p.percent) || 0
    }
  })
  updateAvailableUnsub = updater.onAvailable(info => notifyUpdateAvailable(info))
  bootstrapUpdater().catch(e => console.warn('[简传升级] 初始化检查失败:', e))
}

async function loadCurrentVersion() {
  try {
    const cfg = await updater.getConfig()
    if (cfg?.currentVersion) updateState.value.currentVersion = cfg.currentVersion
  } catch {
    /* 读取失败时退回构建版本号 */
  }
}

onMounted(() => {
  if (!isDesktopUpdaterMode) return
  loadCurrentVersion()
  setupUpdaterSubscriptions()
})

onUnmounted(() => {
  if (updateProgressUnsub) updateProgressUnsub()
  if (updateAvailableUnsub) updateAvailableUnsub()
})
</script>

<style scoped>
/* ===== 左下角版本号 ===== */
.version-dock-wrap {
  position: fixed;
  left: 12px;
  bottom: 10px;
  z-index: 1500;
  pointer-events: none;
}
.version-dock {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  border-radius: 999px;
  border: 1px solid #e4e7ed;
  background: rgba(255, 255, 255, 0.92);
  color: #909399;
  font-size: 12px;
  line-height: 1.4;
  font-family: inherit;
  cursor: pointer;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
  transition: color 0.15s, border-color 0.15s, background 0.15s;
  user-select: none;
}
.version-dock:hover {
  color: #409eff;
  border-color: #b3d8ff;
}
.version-dock.static {
  cursor: default;
}
.version-dock.static:hover {
  color: #909399;
  border-color: #e4e7ed;
}
.version-dock.has-update {
  color: #e6a23c;
  border-color: #f3d19e;
  background: #fdf6ec;
}
.version-dock.has-update:hover {
  color: #cf9236;
  border-color: #e6a23c;
}
.version-dock-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #f56c6c;
  flex: 0 0 7px;
  animation: dock-pulse 1.6s infinite;
}
@keyframes dock-pulse {
  0% { box-shadow: 0 0 0 0 rgba(245, 108, 108, 0.55); }
  70% { box-shadow: 0 0 0 6px rgba(245, 108, 108, 0); }
  100% { box-shadow: 0 0 0 0 rgba(245, 108, 108, 0); }
}
.version-dock-new {
  font-weight: 600;
}

/* ===== 客户端升级弹窗 ===== */
.update-body { font-size: 13px; color: #303133; }
.update-row { display: flex; align-items: center; margin-bottom: 10px; }
.update-label { width: 76px; flex: 0 0 76px; color: #909399; }
.update-value { flex: 1; word-break: break-all; }
.update-notes { margin: 4px 0 12px; }
.update-notes-title { font-size: 13px; font-weight: 600; color: #303133; margin-bottom: 6px; }
.update-notes-text {
  margin: 0; padding: 10px 12px; border-radius: 6px; background: #f5f7fa;
  font-family: inherit; font-size: 12px; line-height: 1.6; color: #606266;
  white-space: pre-wrap; word-break: break-word; max-height: 160px; overflow: auto;
}
.update-warn {
  margin-bottom: 10px; padding: 8px 10px; border-radius: 6px;
  background: #fdf6ec; color: #e6a23c; font-size: 12px;
}
.update-ok {
  margin-bottom: 10px; padding: 8px 10px; border-radius: 6px;
  background: #f0f9eb; color: #67c23a; font-size: 12px;
}
.update-error {
  margin-bottom: 10px; padding: 8px 10px; border-radius: 6px;
  background: #fef0f0; color: #f56c6c; font-size: 12px; word-break: break-word;
}
.update-progress { margin-bottom: 10px; }
.update-progress-text { margin-top: 6px; font-size: 12px; color: #909399; }
.update-hint-line { margin-bottom: 10px; font-size: 12px; color: #909399; }
.update-source {
  margin-top: 14px; padding-top: 12px; border-top: 1px dashed #e4e7ed;
}
.update-hint { font-size: 12px; color: #909399; line-height: 1.6; word-break: break-all; }
</style>
