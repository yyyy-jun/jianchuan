<template>
  <el-dialog
    :model-value="modelValue"
    title="个人中心"
    width="620px"
    append-to-body
    class="profile-dialog"
    @update:model-value="emit('update:modelValue', $event)"
    @open="handleOpen"
  >
    <!-- 顶部概要 -->
    <div class="profile-head">
      <el-avatar :size="52" class="profile-avatar">{{ avatarChar }}</el-avatar>
      <div class="profile-head-info">
        <div class="profile-head-name">
          {{ userStore.nickname }}
          <el-tag v-if="userStore.isSuperAdmin" type="danger" size="small" effect="dark" round>超级管理员</el-tag>
          <el-tag v-else-if="userStore.roleName" type="info" size="small" round>{{ userStore.roleName }}</el-tag>
        </div>
        <div class="profile-head-sub">
          账号 {{ userInfo.username || '—' }} · 最近登录 {{ formatTime(userInfo.lastLoginTime) }}
        </div>
      </div>
    </div>

    <el-tabs v-model="activeTab" class="profile-tabs">
      <!-- ========== 基本资料 ========== -->
      <el-tab-pane label="基本资料" name="basic">
        <el-descriptions :column="2" size="small" border>
          <el-descriptions-item label="用户名">{{ userInfo.username || '—' }}</el-descriptions-item>
          <el-descriptions-item label="角色">
            {{ userStore.roleName || (userStore.isSuperAdmin ? '超级管理员' : '普通用户') }}
          </el-descriptions-item>
          <el-descriptions-item label="最近登录 IP">{{ userInfo.lastLoginIp || '—' }}</el-descriptions-item>
          <el-descriptions-item label="最近登录时间">{{ formatTime(userInfo.lastLoginTime) }}</el-descriptions-item>
        </el-descriptions>

        <el-form label-width="88px" class="profile-form" @submit.prevent>
          <el-form-item label="显示名称">
            <div class="profile-row">
              <el-input
                v-model="form.nickname"
                maxlength="50"
                show-word-limit
                clearable
                placeholder="输入在聊天与列表中显示的名称"
                @keyup.enter="saveNickname"
              />
              <el-button type="primary" :loading="savingNickname" @click="saveNickname">保存名称</el-button>
            </div>
          </el-form-item>
        </el-form>
        <div class="profile-tip">
          显示名称会用于在线列表、聊天消息与群成员展示，保存后立即生效（不影响登录用户名 {{ userInfo.username }}）。
        </div>
      </el-tab-pane>

      <!-- ========== 修改密码 ========== -->
      <el-tab-pane label="修改密码" name="password">
        <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="96px" class="profile-form" @submit.prevent>
          <el-form-item label="原密码" prop="oldPassword">
            <el-input
              v-model="pwdForm.oldPassword"
              type="password"
              show-password
              autocomplete="current-password"
              placeholder="请输入当前密码"
            />
          </el-form-item>
          <el-form-item label="新密码" prop="newPassword">
            <el-input
              v-model="pwdForm.newPassword"
              type="password"
              show-password
              autocomplete="new-password"
              placeholder="至少 6 位，不能与原密码相同"
            />
          </el-form-item>
          <el-form-item label="确认新密码" prop="confirmPassword">
            <el-input
              v-model="pwdForm.confirmPassword"
              type="password"
              show-password
              autocomplete="new-password"
              placeholder="再次输入新密码"
              @keyup.enter="submitPassword"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="changingPassword" @click="submitPassword">修改密码</el-button>
          </el-form-item>
        </el-form>
        <div class="profile-tip">修改密码需要校验原密码；修改成功后当前登录状态不受影响，下次登录请使用新密码。</div>
      </el-tab-pane>

      <!-- ========== 本机存储（仅桌面端） ========== -->
      <el-tab-pane v-if="isLocalArchiveMode" label="本机存储" name="storage">
        <el-form label-width="104px" class="profile-form" @submit.prevent>
          <el-form-item label="启用本机归档">
            <el-switch v-model="archiveConfig.enabled" />
            <span class="profile-inline-tip">聊天记录与文件在本机只追加保存副本，不受他人删除影响</span>
          </el-form-item>
          <el-form-item label="消息保存路径">
            <div class="profile-row">
              <el-input v-model="archiveConfig.messageDir" readonly />
              <el-button @click="pickArchiveDir('messageDir')">选择…</el-button>
              <el-button @click="openArchiveDir('messageDir')">打开</el-button>
            </div>
          </el-form-item>
          <el-form-item label="文件保存路径">
            <div class="profile-row">
              <el-input v-model="archiveConfig.fileDir" readonly />
              <el-button @click="pickArchiveDir('fileDir')">选择…</el-button>
              <el-button @click="openArchiveDir('fileDir')">打开</el-button>
            </div>
          </el-form-item>
          <el-form-item label="自动保存文件">
            <el-switch v-model="archiveConfig.autoDownloadFiles" />
            <span class="profile-inline-tip">收到图片/文件时自动保存到文件保存路径</span>
          </el-form-item>
          <el-form-item label="本机占用">
            <span class="profile-stats">{{ archiveStatsText }}</span>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" :loading="savingArchive" @click="saveArchiveSettings">保存存储设置</el-button>
            <el-button @click="refreshArchiveStats">刷新占用</el-button>
          </el-form-item>
        </el-form>
        <div class="profile-tip">
          消息按「会话 / 年月」追加写入 messages.jsonl；文件保存到文件保存路径下的对应会话子目录。更换电脑前直接拷贝这两个目录即可带走全部记录。
        </div>
      </el-tab-pane>
    </el-tabs>

    <div v-if="!isLocalArchiveMode" class="profile-web-tip">
      Web 端聊天记录与文件保存在服务器上，无需配置本机保存路径；桌面客户端可在「本机存储」中设置消息与文件保存位置。
    </div>
  </el-dialog>
</template>

<script setup>
/**
 * 个人中心弹窗：
 * - 基本资料：查看账号信息、修改自己的显示名称（昵称）
 * - 修改密码：校验原密码后修改自己的登录密码
 * - 本机存储（仅桌面端）：配置聊天消息与聊天文件的保存路径、自动保存开关、占用统计
 */
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/user'
import * as localArchive from '../utils/localArchive.js'
import { changeMyPassword } from '../api'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** 打开时定位的页签：basic | password | storage */
  initialTab: { type: String, default: 'basic' }
})
const emit = defineEmits(['update:modelValue'])

const userStore = useUserStore()
const isLocalArchiveMode = localArchive.isLocalArchive()
const userInfo = computed(() => userStore.userInfo || {})
const avatarChar = computed(() => (userStore.nickname || '?').slice(0, 1))

const activeTab = ref('basic')

// ===== 基本资料 =====
const form = reactive({ nickname: '' })
const savingNickname = ref(false)

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 19)
}

async function saveNickname() {
  const name = (form.nickname || '').trim()
  if (!name) {
    ElMessage.warning('显示名称不能为空')
    return
  }
  if (name === (userStore.userInfo?.nickname || '')) {
    ElMessage.info('显示名称未变化')
    return
  }
  savingNickname.value = true
  try {
    await userStore.updateNickname(name)
    ElMessage.success('显示名称已更新')
  } catch (e) {
    ElMessage.error('保存失败：' + (e.message || '未知错误'))
  } finally {
    savingNickname.value = false
  }
}

// ===== 修改密码 =====
const pwdFormRef = ref(null)
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const changingPassword = ref(false)
const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 50, message: '新密码长度需为 6~50 位', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== pwdForm.newPassword) callback(new Error('两次输入的新密码不一致'))
        else callback()
      },
      trigger: 'blur'
    }
  ]
}

async function submitPassword() {
  if (!pwdFormRef.value) return
  try {
    await pwdFormRef.value.validate()
  } catch {
    return
  }
  if (pwdForm.newPassword === pwdForm.oldPassword) {
    ElMessage.warning('新密码不能与原密码相同')
    return
  }
  changingPassword.value = true
  try {
    const res = await changeMyPassword(pwdForm.oldPassword, pwdForm.newPassword)
    if (res.code !== 0) throw new Error(res.msg || '修改失败')
    ElMessage.success('密码已修改，下次登录请使用新密码')
    pwdForm.oldPassword = ''
    pwdForm.newPassword = ''
    pwdForm.confirmPassword = ''
    pwdFormRef.value.clearValidate()
  } catch (e) {
    ElMessage.error('修改密码失败：' + (e.message || '未知错误'))
  } finally {
    changingPassword.value = false
  }
}

// ===== 本机存储（桌面端） =====
const archiveConfig = ref({ enabled: true, messageDir: '', fileDir: '', autoDownloadFiles: true, warnSizeGB: 5 })
const archiveStats = ref(null)
const savingArchive = ref(false)

const archiveStatsText = computed(() => {
  const s = archiveStats.value
  if (!s) return '统计中…'
  const fmt = (n) => (n >= 1024 ** 3 ? (n / 1024 ** 3).toFixed(2) + ' GB' : (n / 1024 ** 2).toFixed(1) + ' MB')
  return `消息 ${s.messages?.count || 0} 个文件 / ${fmt(s.messages?.bytes || 0)}；`
    + `附件 ${s.files?.count || 0} 个文件 / ${fmt(s.files?.bytes || 0)}`
    + (s.files?.freeGB != null ? `；磁盘剩余 ${s.files.freeGB.toFixed(1)} GB` : '')
})

async function loadArchiveConfig() {
  if (!isLocalArchiveMode) return
  try {
    const cfg = await localArchive.getConfig()
    if (cfg) archiveConfig.value = { ...archiveConfig.value, ...cfg }
  } catch (e) {
    console.warn('[简传个人中心] 读取本机存储配置失败:', e)
  }
  refreshArchiveStats()
}

async function refreshArchiveStats() {
  if (!isLocalArchiveMode) return
  try {
    archiveStats.value = await localArchive.stats()
  } catch {
    archiveStats.value = null
  }
}

async function pickArchiveDir(which) {
  const picked = await localArchive.chooseDir(which)
  if (picked) archiveConfig.value[which] = picked
}

async function openArchiveDir(which) {
  const err = await localArchive.openDir(which)
  if (err) ElMessage.error('打开目录失败：' + err)
}

async function saveArchiveSettings() {
  savingArchive.value = true
  try {
    const saved = await localArchive.setConfig({
      enabled: !!archiveConfig.value.enabled,
      messageDir: archiveConfig.value.messageDir,
      fileDir: archiveConfig.value.fileDir,
      autoDownloadFiles: !!archiveConfig.value.autoDownloadFiles,
      warnSizeGB: Number(archiveConfig.value.warnSizeGB) || 5
    })
    if (saved) archiveConfig.value = { ...archiveConfig.value, ...saved }
    // 通知聊天页即时应用新的自动保存开关
    window.dispatchEvent(new CustomEvent('jianchuan-archive-config-changed', { detail: { ...archiveConfig.value } }))
    await refreshArchiveStats()
    ElMessage.success('存储设置已保存')
  } catch (e) {
    ElMessage.error('保存失败：' + (e.message || '未知错误'))
  } finally {
    savingArchive.value = false
  }
}

function handleOpen() {
  activeTab.value = ['basic', 'password'].includes(props.initialTab) || (props.initialTab === 'storage' && isLocalArchiveMode)
    ? props.initialTab
    : 'basic'
  form.nickname = userStore.userInfo?.nickname || ''
  pwdForm.oldPassword = ''
  pwdForm.newPassword = ''
  pwdForm.confirmPassword = ''
  pwdFormRef.value?.clearValidate()
  if (activeTab.value === 'storage') loadArchiveConfig()
}

watch(activeTab, (tab) => {
  if (tab === 'storage' && props.modelValue) loadArchiveConfig()
})
</script>

<style scoped>
.profile-head {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 4px 4px 14px;
  border-bottom: 1px solid #ebeef5;
}
.profile-avatar {
  background: #409eff;
  color: #fff;
  font-size: 22px;
  font-weight: 600;
  flex: 0 0 52px;
}
.profile-head-info { min-width: 0; }
.profile-head-name {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}
.profile-head-sub {
  margin-top: 4px;
  font-size: 12px;
  color: #909399;
}
.profile-tabs { margin-top: 6px; }
.profile-form { margin-top: 14px; }
.profile-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.profile-inline-tip {
  margin-left: 10px;
  font-size: 12px;
  color: #909399;
}
.profile-stats { font-size: 12px; color: #606266; line-height: 1.6; }
.profile-tip {
  margin-top: 4px;
  font-size: 12px;
  color: #909399;
  line-height: 1.7;
}
.profile-web-tip {
  margin-top: 8px;
  padding: 8px 10px;
  border-radius: 6px;
  background: #f4f4f5;
  color: #909399;
  font-size: 12px;
  line-height: 1.6;
}
</style>
