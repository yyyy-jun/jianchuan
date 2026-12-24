<template>
  <div class="login-page">
    <div class="login-card">
      <div class="logo">
        <div class="logo-icon">📡</div>
        <h1>简传</h1>
        <p class="subtitle">局域网聊天 · 大文件传输</p>
      </div>

      <div v-if="isDesktop" class="server-box">
        <el-input v-model="serverInput" placeholder="服务器地址，如 192.168.0.103:8080" size="large"
          :prefix-icon="MonitorIcon" clearable @keyup.enter="handleLogin" />
        <el-checkbox v-model="rememberServer" class="server-remember">记住服务器地址</el-checkbox>
      </div>

      <el-tabs v-model="activeTab" class="login-tabs">
        <el-tab-pane label="登录" name="login">
          <el-form :model="loginForm" :rules="loginRules" ref="loginRef" label-width="0">
            <el-form-item prop="username">
              <el-input v-model="loginForm.username" placeholder="用户名" size="large" :prefix-icon="UserIcon" />
            </el-form-item>
            <el-form-item prop="password">
              <el-input v-model="loginForm.password" placeholder="密码" type="password" size="large"
                :prefix-icon="LockIcon" show-password @keyup.enter="handleLogin" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" size="large" :loading="loading" style="width:100%" @click="handleLogin">
                登 录
              </el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>

        <el-tab-pane v-if="registerEnabled" label="注册" name="register">
          <el-form :model="regForm" :rules="regRules" ref="regRef" label-width="0">
            <el-form-item prop="username">
              <el-input v-model="regForm.username" placeholder="用户名" size="large" :prefix-icon="UserIcon" />
            </el-form-item>
            <el-form-item prop="password">
              <el-input v-model="regForm.password" placeholder="密码（至少 6 位）" type="password" size="large"
                :prefix-icon="LockIcon" show-password />
            </el-form-item>
            <el-form-item prop="nickname">
              <el-input v-model="regForm.nickname" placeholder="昵称（选填）" size="large" :prefix-icon="UserIcon" />
            </el-form-item>
            <el-form-item>
              <el-button type="primary" size="large" :loading="loading" style="width:100%" @click="handleRegister">
                注 册
              </el-button>
            </el-form-item>
          </el-form>
        </el-tab-pane>
      </el-tabs>

      <p v-if="!registerEnabled" class="tip">当前未开放自助注册，如需账号请联系管理员</p>
    
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock, Monitor } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { getSystemConfig } from '../api'
import { IS_DESKTOP, getApiBase, getSavedServer, setApiBase } from '../utils/server.js'

const UserIcon = User
const LockIcon = Lock
const MonitorIcon = Monitor
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

/** 是否桌面客户端：需要用户填写后端地址 */
const isDesktop = IS_DESKTOP
const serverInput = ref('')
const rememberServer = ref(false)

const activeTab = ref('login')
const loading = ref(false)
const loginRef = ref()
const regRef = ref()
/** 是否开放自助注册（从后端拉） */
const registerEnabled = ref(true)

onMounted(async () => {
  if (isDesktop) {
    const saved = getSavedServer()
    serverInput.value = saved || getApiBase()
    rememberServer.value = !!saved
    // 桌面端还没填服务器地址时，先不请求配置（否则必然网络失败）
    if (!serverInput.value) {
      registerEnabled.value = false
      return
    }
  }
  try {
    const res = await getSystemConfig()
    registerEnabled.value = res?.data?.registerEnabled !== false
    // 如果注册被关了但当前 Tab 是注册 → 切回登录
    if (!registerEnabled.value && activeTab.value === 'register') activeTab.value = 'login'
  } catch (e) { /* 忽略，默认开放 */ }
})

/** 桌面端登录/注册前，把输入框里的地址落成当前生效的后端地址 */
function applyServer() {
  if (!isDesktop) return true
  if (!setApiBase(serverInput.value, rememberServer.value)) {
    ElMessage.error('请填写正确的服务器地址，如 192.168.0.103:8080')
    return false
  }
  return true
}

/** 统一的错误提示 */
function showError(e) {
  if (e?.response?.data?.msg) ElMessage.error(e.response.data.msg)
  else if (typeof e === 'string') ElMessage.error(e)
  else if (e?.code === 'ERR_NETWORK' || e?.message === 'Network Error') ElMessage.error('无法连接服务器，请检查地址是否正确、后端是否已启动')
}

const loginForm = reactive({ username: '', password: '' })
const loginRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

const regForm = reactive({ username: '', password: '', nickname: '' })
const regRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, min: 6, message: '密码至少 6 位', trigger: 'blur' }]
}

async function handleLogin() {
  try {
    await loginRef.value.validate()
  } catch {
    return
  }
  if (!applyServer()) return
  loading.value = true
  try {
    await userStore.login(loginForm.username, loginForm.password)
    ElMessage.success('登录成功')
    const redirect = route.query.redirect || '/'
    router.push(redirect)
  } catch (e) {
    showError(e)
  } finally {
    loading.value = false
  }
}

async function handleRegister() {
  try {
    await regRef.value.validate()
  } catch {
    return
  }
  if (!applyServer()) return
  loading.value = true
  try {
    await userStore.register(regForm.username, regForm.password, regForm.nickname)
    ElMessage.success('注册成功，请登录')
    activeTab.value = 'login'
    loginForm.username = regForm.username
  } catch (e) {
    showError(e)
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
}
.login-card {
  width: 400px;
  padding: 40px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.2);
}
.logo { text-align: center; margin-bottom: 30px; }
.logo-icon { font-size: 48px; margin-bottom: 8px; }
.logo h1 { margin: 0; font-size: 28px; color: #303133; }
.subtitle { margin: 4px 0 0; color: #909399; font-size: 13px; }
.server-box { margin-bottom: 8px; }
.server-remember { margin-top: 6px; color: #606266; font-size: 13px; }
.tip { text-align: center; color: #c0c4cc; font-size: 12px; margin-top: 10px; }
</style>
