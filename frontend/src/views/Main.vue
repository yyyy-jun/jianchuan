<template>
  <div class="main-layout">
    <!-- 顶部导航 -->
    <el-header class="top-bar">
      <div class="brand">
        <span class="brand-icon">📡</span>
        <span class="brand-name">简传</span>
      </div>

      <el-menu mode="horizontal" :default-active="activeMenu" class="nav-menu" router>
        <el-menu-item index="/chat">
          <el-icon><ChatDotRound /></el-icon>
          <span>聊天</span>
        </el-menu-item>
        <el-menu-item index="/files">
          <el-icon><Folder /></el-icon>
          <span>文件中心</span>
        </el-menu-item>
        <el-menu-item v-if="userStore.isSuperAdmin" index="/users">
          <el-icon><User /></el-icon>
          <span>用户管理</span>
        </el-menu-item>
      </el-menu>

      <div class="user-area">
        <el-tag v-if="userStore.isSuperAdmin" type="danger" size="small" effect="dark" round>超管</el-tag>
        <el-tag v-else-if="userStore.roleName" type="info" size="small" round>{{ userStore.roleName }}</el-tag>
        <el-dropdown @command="handleUserCommand">
          <span class="user-info">
            <el-avatar :size="32" :src="userStore.userInfo?.avatarUrl">
              {{ userStore.nickname?.[0] }}
            </el-avatar>
            <span class="nickname">{{ userStore.nickname }}</span>
            <el-icon><ArrowDown /></el-icon>
          </span>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile">
                <el-icon><User /></el-icon>个人中心
              </el-dropdown-item>
              <el-dropdown-item divided command="logout">
                <el-icon><SwitchButton /></el-icon>退出登录
              </el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </div>
    </el-header>

    <!-- 主内容 -->
    <el-main class="content">
      <router-view v-slot="{ Component }">
        <transition name="fade" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
    </el-main>

    <!-- 左下角版本号 + 桌面端客户端升级入口（全局常驻） -->
    <UpdaterDock />

    <!-- 个人中心：显示名称、修改密码、本机存储路径 -->
    <ProfileDialog v-model="profileVisible" :initial-tab="profileTab" />
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ChatDotRound, User, ArrowDown, SwitchButton, Folder } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import UpdaterDock from '../components/UpdaterDock.vue'
import ProfileDialog from '../components/ProfileDialog.vue'
const router = useRouter()
const route = useRoute()
const userStore = useUserStore()

const activeMenu = computed(() => route.path)
const profileVisible = ref(false)
const profileTab = ref('basic')

/** 其他页面可通过 window.dispatchEvent(new CustomEvent('jianchuan-open-profile', { detail: { tab } })) 打开个人中心 */
function onOpenProfile(evt) {
  profileTab.value = evt?.detail?.tab || 'basic'
  profileVisible.value = true
}

onMounted(async () => {
  window.addEventListener('jianchuan-open-profile', onOpenProfile)
  // 恢复登录态（用户信息 + Token）
  await userStore.restore()
  // WebSocket 连接由 Chat.vue 在 mount 时自己建立，这里不重复
})

onUnmounted(() => {
  window.removeEventListener('jianchuan-open-profile', onOpenProfile)
})

async function handleUserCommand(cmd) {
  if (cmd === 'logout') {
    await ElMessageBox.confirm('确定退出登录吗？', '提示', { type: 'warning' })
    userStore.logout()
    ElMessage.success('已退出')
    router.push('/login')
  } else if (cmd === 'profile') {
    profileTab.value = 'basic'
    profileVisible.value = true
  }
}
</script>

<style scoped>
.main-layout {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f5f7fa;
}
.top-bar {
  display: flex;
  align-items: center;
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
  padding: 0 24px;
  height: 60px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
}
.brand { display: flex; align-items: center; gap: 8px; margin-right: 32px; }
.brand-icon { font-size: 28px; }
.brand-name { font-size: 22px; font-weight: 700; color: #409eff; letter-spacing: 1px; }
.nav-menu { flex: 1; border-bottom: none; }
.user-area { display: flex; align-items: center; gap: 12px; }
.user-info { display: flex; align-items: center; gap: 8px; cursor: pointer; }
.user-info:hover { color: #409eff; }
.nickname { font-size: 14px; color: #303133; }
.content { flex: 1; padding: 0; overflow: hidden; }
.fade-enter-active, .fade-leave-active { transition: opacity 0.2s; }
.fade-enter-from, .fade-leave-to { opacity: 0; }
</style>
