<!--
  左侧设备列表组件
  展示局域网内所有在线的简传设备，点击切换聊天对象
  支持：UDP 自动发现 + 手动 IP 添加（兜底）
  =====================================================================
-->
<script setup>
import { ref, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAppStore } from '../stores/app'
import { probeDevice, addDevice } from '../api'

const store = useAppStore()
const onlineCount = computed(() => store.devices.length)

const showAddDialog = ref(false)
const newIp = ref('')
const newPort = ref('8080')

function selectDevice(device) {
  store.setCurrentPeer(device.deviceId)
}

/** 验证 IP 格式 */
function isValidIp(ip) {
  return /^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$/.test(ip.trim())
}

/** 点确定添加 */
async function confirmAdd() {
  const ip = newIp.value.trim()
  if (!isValidIp(ip)) {
    ElMessage.warning('请输入合法的 IP 地址，如 192.168.0.102')
    return
  }
  if (ip === store.self?.ip) {
    ElMessage.info('这是你自己的 IP，不用添加')
    return
  }

  try {
    // 1. 先手动加进列表
    await addDevice(ip, parseInt(newPort.value))
    // 2. 顺便发一个 UDP 探测包（绕过广播）
    await probeDevice(ip)
    ElMessage.success(`已添加 ${ip}，正在尝试建立连接...`)
    showAddDialog.value = false
    newIp.value = ''
    // 刷新列表
    store.refreshDevices()
  } catch (e) {
    ElMessage.error('添加失败：' + (e.message || '请检查 IP 是否正确'))
  }
}

/** 用探测接口单独探测某个 IP */
async function manualProbe() {
  try {
    const res = await ElMessageBox.prompt(
      '请输入对方的 IP 地址（如 192.168.0.102）',
      '主动探测设备',
      {
        inputPattern: /^\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}$/,
        inputErrorMessage: '请输入合法的 IP 地址',
        confirmButtonText: '发送探测'
      }
    )
    const ip = res.value
    const r = await probeDevice(ip)
    if (r.ok) {
      ElMessage.success('探测包已发送，3-5 秒后刷新列表应该能看到对方')
      setTimeout(() => store.refreshDevices(), 3000)
    } else {
      ElMessage.error(r.message || '探测失败')
    }
  } catch { /* 用户取消 */ }
}
</script>

<template>
  <aside class="sidebar">
    <div class="sidebar-header">
      <span>在线设备</span>
      <el-badge :value="onlineCount" class="online-badge" />
      <div class="header-actions">
        <!-- 手动添加按钮 -->
        <el-tooltip content="添加设备" placement="bottom">
          <button class="header-btn" @click="showAddDialog = true">
            <el-icon :size="16"><Plus /></el-icon>
          </button>
        </el-tooltip>
        <!-- 手动探测按钮 -->
        <el-tooltip content="主动探测" placement="bottom">
          <button class="header-btn" @click="manualProbe">
            <el-icon :size="16"><Aim /></el-icon>
          </button>
        </el-tooltip>
        <!-- 刷新按钮 -->
        <el-tooltip content="刷新" placement="bottom">
          <button class="header-btn" @click="store.refreshDevices()">
            <el-icon :size="16"><Refresh /></el-icon>
          </button>
        </el-tooltip>
      </div>
    </div>

    <div v-if="store.devices.length === 0" class="empty-hint">
      <el-icon :size="32" color="rgba(255,255,255,0.2)"><Connection /></el-icon>
      <p>暂无在线设备</p>
      <small>
        1. 确保对方也启动了简传<br/>
        2. 或点击右上角 <el-icon :size="12"><Plus /></el-icon> 手动添加 IP
      </small>
    </div>

    <ul class="device-list">
      <li
        v-for="device in store.devices"
        :key="device.deviceId"
        class="device-item"
        :class="{ active: store.currentPeerId === device.deviceId }"
        @click="selectDevice(device)"
      >
        <div class="avatar">
          <el-icon :size="18"><User /></el-icon>
          <span class="online-dot" :class="{ offline: !device.online }"></span>
        </div>
        <div class="device-info">
          <div class="device-name">{{ device.deviceName }}</div>
          <div class="device-meta">
            <el-icon><Link /></el-icon> {{ device.ip }}
            <el-tag v-if="device.deviceId.startsWith('manual-')" size="small" type="warning" effect="plain" round class="manual-tag">手动</el-tag>
          </div>
        </div>
      </li>
    </ul>

    <!-- 手动添加对话框 -->
    <el-dialog
      v-model="showAddDialog"
      title="添加设备"
      width="380px"
      :close-on-click-modal="false"
      append-to-body
      top="25vh"
    >
      <el-form label-position="top">
        <el-form-item label="对方 IP 地址">
          <el-input
            v-model="newIp"
            placeholder="192.168.0.102"
            size="large"
            clearable
          />
        </el-form-item>
        <el-form-item label="端口号（默认 8080）">
          <el-input v-model="newPort" placeholder="8080" />
        </el-form-item>
        <el-alert
          type="info"
          :closable="false"
          show-icon
        >
          <template #title>
            添加后会同时向对方发送 UDP 探测包，
            如果对方也在运行简传且网络可达，几秒内就能建立连接。
          </template>
        </el-alert>
      </el-form>
      <template #footer>
        <el-button @click="showAddDialog = false">取消</el-button>
        <el-button type="primary" @click="confirmAdd" :disabled="!newIp.trim()">
          添加
        </el-button>
      </template>
    </el-dialog>
  </aside>
</template>

<style scoped>
.sidebar {
  width: 280px;
  background: rgba(15, 15, 35, 0.7);
  backdrop-filter: blur(10px);
  border-right: 1px solid rgba(255, 255, 255, 0.08);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.sidebar-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 14px 14px;
  font-size: 13px;
  font-weight: 600;
  color: rgba(255, 255, 255, 0.7);
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  position: relative;
}

.header-actions {
  margin-left: auto;
  display: flex;
  gap: 4px;
}

.header-btn {
  width: 28px;
  height: 28px;
  border-radius: 6px;
  border: none;
  background: rgba(255, 255, 255, 0.06);
  color: rgba(255, 255, 255, 0.7);
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
}
.header-btn:hover {
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
}

.online-badge :deep(.el-badge__content) {
  background: linear-gradient(135deg, #667eea, #764ba2);
}

.empty-hint {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: rgba(255, 255, 255, 0.3);
  padding: 30px;
  text-align: center;
}
.empty-hint p { font-size: 14px; margin: 0; }
.empty-hint small { font-size: 12px; line-height: 1.6; }

.device-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  list-style: none;
}

.device-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: 10px;
  cursor: pointer;
  transition: all 0.2s;
  margin-bottom: 4px;
}
.device-item:hover {
  background: rgba(255, 255, 255, 0.06);
}
.device-item.active {
  background: linear-gradient(135deg, rgba(102, 126, 234, 0.25), rgba(118, 75, 162, 0.25));
  border: 1px solid rgba(102, 126, 234, 0.4);
}

.avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea, #764ba2);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  position: relative;
  flex-shrink: 0;
}
.online-dot {
  position: absolute;
  bottom: 0;
  right: 0;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #52c41a;
  border: 2px solid rgba(15, 15, 35, 0.7);
}
.online-dot.offline {
  background: #999;
}

.device-info {
  flex: 1;
  min-width: 0;
}
.device-name {
  font-size: 14px;
  color: #fff;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.device-meta {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.4);
  display: flex;
  align-items: center;
  gap: 4px;
  margin-top: 2px;
}
.manual-tag {
  margin-left: 6px;
  font-size: 10px;
  padding: 0 6px;
  height: 16px;
}

/* Dialog 深色适配 */
:deep(.el-dialog) {
  background: rgba(30, 30, 50, 0.98) !important;
}
:deep(.el-dialog__header) {
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  margin-right: 0 !important;
}
:deep(.el-dialog__title) {
  color: #fff;
}
:deep(.el-form-item__label) {
  color: rgba(255, 255, 255, 0.7);
}
</style>
