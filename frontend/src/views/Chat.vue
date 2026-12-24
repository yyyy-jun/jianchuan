<template>
  <div class="chat-page">
    <!-- ========== 左侧：在线用户列表（抽屉式） ========== -->
    <div
      class="sidebar"
      :class="{
        'sidebar-open': sidebarOpen,           // 展开状态（所有屏幕）
        'sidebar-drawer': isMobile,            // 窄屏抽屉模式
        'sidebar-collapsed': !isMobile && !sidebarOpen  // 宽屏收起
      }"
    >
      <div class="sidebar-header">
        <span class="sidebar-title">用户</span>
        <el-tag size="small" type="success" effect="dark">{{ onlineUsers.length }} 人在线</el-tag>
        <!-- 窄屏抽屉里的关闭按钮 -->
        <el-button v-if="isMobile" :icon="Close" circle size="small"
          class="sidebar-close-btn" @click="sidebarOpen = false" />
      </div>
      <div class="self-badge" v-if="me">
        <el-avatar :size="28" class="me-avatar">{{ me.nickname?.[0] || me.username?.[0] }}</el-avatar>
        <div class="me-info">
          <div class="me-name">{{ me.nickname || me.username }} <el-tag size="small" type="primary">我</el-tag></div>
          <div class="me-ip">{{ me.lastLoginIp }}</div>
        </div>
      </div>
      <div class="member-search">
        <el-input v-model="memberKeyword" :prefix-icon="Search" clearable
          placeholder="搜索昵称或用户名" size="small" />
      </div>
      <div class="divider"></div>
      <!-- ========== 群聊入口 ========== -->
      <div class="group-section">
        <div class="group-section-header">
          <span class="group-section-title">群聊</span>
          <el-button type="primary" link size="small" @click="openCreateGroup">+ 建群</el-button>
        </div>
        <div v-if="chatGroups.length === 0" class="group-empty">还没有群聊，点“+ 建群”创建</div>
        <div v-for="g in chatGroups" :key="g.id"
          class="user-item group-item"
          :class="{ active: activeKey === groupKey(g.id), 'has-unread': (unreadCounts[groupKey(g.id)] || 0) > 0 }"
          @click="selectGroup(g)">
          <el-badge
            :value="unreadCounts[groupKey(g.id)] || 0"
            :hidden="(unreadCounts[groupKey(g.id)] || 0) === 0"
            :max="99"
            class="user-badge"
          >
            <el-avatar :size="36" class="group-avatar">{{ g.name?.[0] || '群' }}</el-avatar>
          </el-badge>
          <div class="user-info">
            <div class="user-name">{{ g.name }}</div>
            <div class="user-ip">{{ g.members?.length || 0 }} 人</div>
          </div>
        </div>
      </div>
      <div class="divider"></div>
      <div class="user-list">
        <el-collapse v-model="memberSections" class="member-collapse">
          <!-- 在线用户：保留部门分组，可继续向下展开 -->
          <el-collapse-item name="online">
            <template #title>
              <span class="member-section-title">在线用户</span>
              <el-tag size="small" type="success">{{ filteredOnlineUsers.length }}</el-tag>
            </template>
            <el-collapse v-if="groupedOnlineUsers.length > 0" v-model="expandedGroups" class="group-collapse">
              <el-collapse-item v-for="g in groupedOnlineUsers" :key="g.id" :name="String(g.id)">
                <template #title>
                  <span class="group-title">
                    {{ g.name }}
                    <el-tag size="small" type="info">{{ g.users.length }}</el-tag>
                  </span>
                </template>
                <div v-for="u in g.users" :key="u.userId"
                  class="user-item" :class="{ active: activeKey === userKey(u.userId), 'has-unread': (unreadCounts[userKey(u.userId)] || 0) > 0 }"
                  @click="selectUser(u)">
                  <el-badge
                    :value="unreadCounts[userKey(u.userId)] || 0"
                    :hidden="(unreadCounts[userKey(u.userId)] || 0) === 0"
                    :max="99"
                    class="user-badge"
                  >
                    <el-avatar :size="36" class="user-avatar">
                      {{ u.nickname?.[0] || u.username?.[0] }}
                    </el-avatar>
                  </el-badge>
                  <div class="user-info">
                    <div class="user-name">
                      {{ u.nickname || u.username }}
                      <el-tag v-if="u.role === 'ADMIN'" size="small" type="danger" effect="dark" style="margin-left:4px">管理</el-tag>
                    </div>
                    <div class="user-ip">{{ u.lastLoginIp || '-' }}</div>
                  </div>
                  <span class="status-dot online"></span>
                </div>
              </el-collapse-item>
            </el-collapse>
            <div v-if="filteredOnlineUsers.length === 0" class="member-empty">
              {{ memberKeyword ? '没有匹配的在线用户' : '暂无其他在线用户' }}
            </div>
          </el-collapse-item>

          <!-- 所有成员：包含离线用户，点击即可发起会话 -->
          <el-collapse-item name="all">
            <template #title>
              <span class="member-section-title">所有成员</span>
              <el-tag size="small" type="info">{{ filteredAllMembers.length }}</el-tag>
            </template>
            <div v-for="u in filteredAllMembers" :key="u.userId"
              class="user-item"
              :class="{ active: activeKey === userKey(u.userId), 'is-self': u.isSelf, 'has-unread': (unreadCounts[userKey(u.userId)] || 0) > 0 }"
              @click="selectMember(u)">
              <el-badge
                :value="unreadCounts[userKey(u.userId)] || 0"
                :hidden="(unreadCounts[userKey(u.userId)] || 0) === 0"
                :max="99"
                class="user-badge"
              >
                <el-avatar :size="36" class="user-avatar">{{ u.nickname?.[0] || u.username?.[0] }}</el-avatar>
              </el-badge>
              <div class="user-info">
                <div class="user-name">
                  {{ u.nickname || u.username }}
                  <el-tag v-if="u.isSelf" size="small" type="primary">我</el-tag>
                </div>
                <div class="user-ip">@{{ u.username }}</div>
              </div>
              <span class="status-dot" :class="u.online ? 'online' : 'offline'"></span>
            </div>
            <div v-if="filteredAllMembers.length === 0" class="member-empty">没有匹配的成员</div>
          </el-collapse-item>
        </el-collapse>
      </div>
    </div>

    <!-- 窄屏抽屉遮罩（点了关闭抽屉） -->
    <div
      v-if="isMobile && sidebarOpen"
      class="sidebar-overlay"
      @click="sidebarOpen = false"
    />

    <!-- ========== ★ 全局浮动箭头按钮 ==========
         所有屏幕、所有状态都显示，用于展开/关闭好友列表
         位置：左侧边缘垂直居中
    -->
    <el-button
      :icon="sidebarOpen ? Fold : Expand"
      circle size="small"
      class="sidebar-fab"
      :class="{ 'sidebar-fab-open': sidebarOpen, 'sidebar-fab-mobile': isMobile }"
      @click="sidebarOpen = !sidebarOpen"
    />

    <!-- ========== 中间：聊天窗口 ========== -->
    <div class="chat-area">
      <template v-if="selectedUser || selectedGroup">
        <div class="chat-header">
          <el-avatar :size="40">{{ headerTitle?.[0] }}</el-avatar>
          <div class="chat-header-info">
            <div class="chat-header-name">{{ headerTitle }}</div>
            <div class="chat-header-ip">{{ headerSubtitle }}</div>
          </div>
          <div class="chat-header-actions">
            <el-button v-if="isLocalArchiveMode" type="primary" link size="small" title="消息与文件保存路径" @click="openStorageSettings">本机存储</el-button>
            <template v-if="selectedGroup">
              <el-button v-if="isGroupOwner" type="danger" link size="small" @click="handleDissolveGroup">解散群聊</el-button>
              <el-button v-else type="warning" link size="small" @click="handleQuitGroup">退出群聊</el-button>
            </template>
          </div>
        </div>

        <!-- 消息列表 -->
        <div class="chat-messages" ref="messageContainer">
          <div class="history-bar">
            <el-button v-if="currentHasMore" size="small" link type="primary"
              :loading="currentLoadingHistory" @click="loadOlder">
              加载更早的消息
            </el-button>
            <span v-else-if="currentLoaded" class="history-end">没有更早的消息了</span>
          </div>
          <div v-for="msg in messages" :key="msg.uid || msg.id" class="message-item"
            :class="{ mine: msg.from === 'me', theirs: msg.from === 'peer', system: msg.from === 'system', file: msg.type?.startsWith('FILE') }">

            <!-- 系统消息 -->
            <div v-if="msg.from === 'system'" class="system-msg">{{ msg.content }}</div>

            <!-- 文件 offer（接收方看到） -->
            <div v-else-if="msg.type === 'FILE_OFFER' && msg.from === 'peer'" class="bubble-wrap">
              <el-avatar :size="32">{{ selectedUser?.nickname?.[0] }}</el-avatar>
              <div class="bubble file-offer">
                <div class="file-offer-title">📎 对方想发文件给你</div>
                <div class="file-offer-info">
                  <div class="file-offer-name">{{ msg.fileName }}</div>
                  <div class="file-offer-size">{{ formatSize(msg.fileSize) }}</div>
                </div>
                <div class="file-offer-btns">
                  <el-button size="small" type="success" @click="acceptFileOffer(msg)">接受</el-button>
                  <el-button size="small" @click="rejectFileOffer(msg)">拒绝</el-button>
                </div>
              </div>
            </div>

            <!-- 文件 offer（发送方自己） -->
            <div v-else-if="msg.type === 'FILE_OFFER' && msg.from === 'me'" class="bubble-wrap">
              <el-avatar :size="32">我</el-avatar>
              <div class="bubble file-offer-mine">
                <div class="file-offer-title">📎 正在发送</div>
                <div class="file-offer-name">{{ msg.fileName }}</div>
                <div class="file-offer-size">{{ formatSize(msg.fileSize) }} · 等待对方接受...</div>
              </div>
            </div>

            <!-- 文件进度（发送方/接收方都用同一个） -->
            <div v-else-if="msg.type === 'FILE_PROGRESS'" class="bubble-wrap">
              <el-avatar :size="32">{{ msg.from === 'me' ? '我' : selectedUser?.nickname?.[0] }}</el-avatar>
              <div class="bubble">
                <div class="file-progress-title">
                  📤 {{ msg.from === 'me' ? '发送中' : '接收中' }} {{ msg.fileName || '' }}
                </div>
                <el-progress
                  :percentage="clampPercent(msg.transferred, msg.fileSize)"
                  :stroke-width="12"
                  style="margin-top:8px"
                />
                <div style="font-size:12px; color:#909399; margin-top:4px;">
                  {{ formatSize(msg.transferred || 0) }}
                  <span v-if="msg.fileSize"> / {{ formatSize(msg.fileSize) }} ({{ clampPercent(msg.transferred, msg.fileSize) }}%)</span>
                </div>
              </div>
            </div>

            <!-- 下载到本机进度（接收方点了"下载到本机"之后显示的进度条） -->
            <div v-else-if="msg.type === 'DOWNLOAD_PROGRESS'" class="bubble-wrap">
              <el-avatar :size="32">⬇️</el-avatar>
              <div class="bubble">
                <div class="file-progress-title">⬇️ 下载到本机 {{ msg.fileName }}</div>
                <el-progress
                  :percentage="clampPercent(msg.transferred, msg.fileSize)"
                  :stroke-width="12"
                  style="margin-top:8px"
                />
                <div style="font-size:12px; color:#909399; margin-top:4px;">
                  {{ formatSize(msg.transferred || 0) }}
                  <span v-if="msg.fileSize"> / {{ formatSize(msg.fileSize) }} ({{ clampPercent(msg.transferred, msg.fileSize) }}%)</span>
                </div>
              </div>
            </div>

            <!-- 下载成功 -->
            <div v-else-if="msg.type === 'DOWNLOAD_DONE'" class="bubble-wrap">
              <el-avatar :size="32">✅</el-avatar>
              <div class="bubble">
                ✅ <b>{{ msg.fileName }}</b> 已下载到本机
                <div style="font-size:12px; color:#909399; margin-top:4px;">
                  浏览器下载目录 · {{ formatSize(msg.fileSize || 0) }}
                </div>
              </div>
            </div>

            <!-- 下载失败 -->
            <div v-else-if="msg.type === 'DOWNLOAD_ERROR'" class="bubble-wrap">
              <el-avatar :size="32">❌</el-avatar>
              <div class="bubble">
                ❌ <b>{{ msg.fileName }}</b> 下载失败
                <div style="font-size:12px; color:#F56C6C; margin-top:4px;">{{ msg.error }}</div>
              </div>
            </div>

            <!-- 普通文件消息（已入库，刷新后历史仍可见） -->
            <div v-else-if="msg.type === 'FILE'" class="bubble-wrap">
              <el-avatar :size="32">{{ msg.from === 'me' ? '我' : (msg.senderName?.[0] || selectedUser?.nickname?.[0] || 'U') }}</el-avatar>
              <div class="bubble">
                <div v-if="selectedGroup && msg.from !== 'me' && msg.senderName" class="bubble-sender">{{ msg.senderName }}</div>
                <div class="file-offer-title">📎 {{ msg.fileName }}</div>
                <div class="file-offer-size">{{ formatSize(msg.fileSize) }}</div>
                <div style="margin-top:8px;">
                  <el-button v-if="isLocalArchiveMode && msg.fileRelPath" size="small" type="primary" link
                    @click="openLocalFile(msg.fileRelPath)">📂 打开本机文件</el-button>
                  <el-button v-else-if="isLocalArchiveMode || canDownload" size="small" type="primary" link
                    @click="downloadReceivedFile(msg.fileName, msg.fileId, msg.diskName)">⬇️ 下载到本机</el-button>
                  <span v-else-if="!isLocalArchiveMode" class="text-muted" style="font-size:12px">没有文件下载权限</span>
                </div>
                <div class="bubble-time">
                  {{ msg.time }}
                  <span v-if="msg.pending" class="pending-tag">发送中…</span>
                  <el-button v-if="msg.canDelete" link size="small" class="delete-link" @click="deleteMsg(msg)">删除</el-button>
                </div>
              </div>
            </div>

            <!-- 文件完成（旧版实时信令，兼容历史离线队列） -->
            <div v-else-if="msg.type === 'FILE_DONE'" class="bubble-wrap">
              <el-avatar :size="32">{{ msg.from === 'me' ? '我' : selectedUser?.nickname?.[0] }}</el-avatar>
              <div class="bubble">
                ✅ <b>{{ msg.fileName }}</b> {{ msg.from === 'me' ? '已发送成功' : '已接收完成' }}
                <div v-if="msg.from !== 'me'" style="margin-top:8px;">
                  <el-button v-if="isLocalArchiveMode && msg.fileRelPath" size="small" type="primary" link
                    @click="openLocalFile(msg.fileRelPath)">📂 打开本机文件</el-button>
                  <el-button v-else-if="isLocalArchiveMode" size="small" type="primary" link
                    @click="downloadReceivedFile(msg.fileName, msg.fileId)">⬇️ 保存到本机</el-button>
                  <el-button v-else-if="canDownload" size="small" type="primary" link
                    @click="downloadReceivedFile(msg.fileName, msg.fileId, msg.diskName)">⬇️ 下载到本机</el-button>
                  <span v-else-if="!isLocalArchiveMode" class="text-muted" style="font-size:12px">没有文件下载权限</span>
                </div>
              </div>
            </div>

            <!-- 文件错误 / 拒绝 -->
            <div v-else-if="(msg.type === 'FILE_ERROR' || msg.type === 'FILE_REJECT')" class="bubble-wrap">
              <el-avatar :size="32">{{ msg.from === 'me' ? '我' : selectedUser?.nickname?.[0] }}</el-avatar>
              <div class="bubble" style="border-left:3px solid #f56c6c">
                ❌ {{ msg.type === 'FILE_REJECT' ? '对方拒绝了文件' : '文件传输失败' }}：{{ msg.content || msg.fileName }}
              </div>
            </div>

            <!-- 图片消息（发送方本地占位：上传中） -->
            <div v-else-if="msg.type === 'IMAGE_PROGRESS'" class="bubble-wrap">
              <el-avatar :size="32">我</el-avatar>
              <div class="bubble image-bubble">
                <img :src="msg.previewUrl" class="chat-image" />
                <div class="image-progress-bar">
                  <el-progress :percentage="clampPercent(msg.transferred, msg.fileSize)" :stroke-width="4" status="success" />
                </div>
                <div class="bubble-time">{{ msg.fileName }} · {{ formatSize(msg.transferred) }} / {{ formatSize(msg.fileSize) }}</div>
              </div>
            </div>

            <!-- 图片消息（发送完成，双方都能看到） -->
            <div v-else-if="msg.type === 'IMAGE'" class="bubble-wrap">
              <el-avatar :size="32">{{ msg.from === 'me' ? '我' : (selectedUser?.nickname?.[0] || 'U') }}</el-avatar>
              <div class="bubble image-bubble">
                <!-- 发送方（本地有完整 URL） -->
                <img v-if="msg.url"
                     :src="msg.url"
                     class="chat-image"
                     loading="lazy"
                     @click="previewImage(msg.url)"
                />
                <!-- 接收方（url 带 JWT 鉴权头，用 fetch+Blob 加载） -->
                <img v-else
                     :src="msg.url"
                     class="chat-image"
                     loading="lazy"
                     @click="previewImage(msg.url)"
                />
                <div class="bubble-time">{{ msg.fileName }} · {{ formatSize(msg.fileSize) }}</div>
              </div>
            </div>

            <!-- 图片上传失败 -->
            <div v-else-if="msg.type === 'IMAGE_ERROR'" class="bubble-wrap">
              <el-avatar :size="32">我</el-avatar>
              <div class="bubble" style="border-left:3px solid #f56c6c">
                ❌ 图片上传失败：{{ msg.error }}
              </div>
            </div>

            <!-- 普通聊天 -->
            <div v-else class="bubble-wrap">
              <el-avatar :size="32">{{ msg.from === 'me' ? '我' : (msg.senderName?.[0] || selectedUser?.nickname?.[0] || 'U') }}</el-avatar>
              <div class="bubble">
                <div v-if="selectedGroup && msg.from !== 'me' && msg.senderName" class="bubble-sender">{{ msg.senderName }}</div>
                <div class="bubble-content">{{ msg.content }}</div>
                <div class="bubble-time">
                  {{ msg.time }}
                  <span v-if="msg.pending" class="pending-tag">发送中…</span>
                  <el-button v-if="msg.canDelete" link size="small" class="delete-link" @click="deleteMsg(msg)">删除</el-button>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- 输入区 -->
        <div class="chat-input-area" @paste="onPaste">
          <div class="file-btn-wrap">
            <input type="file" ref="fileInputRef" style="display:none" @change="handleFileSelect" />
            <el-button :icon="UploadFilled" circle
              :title="canUpload ? '发送文件' : '没有文件上传权限'"
              :disabled="!canUpload"
              @click="openFileDialog" />
            <span class="upload-tip">{{ canUpload ? '发送文件' : '无权限' }}</span>
          </div>
          <el-input
            v-model="inputMsg"
            type="textarea"
            :autosize="{ minRows: 1, maxRows: 4 }"
            :placeholder="canChat ? '输入消息（Ctrl+V 粘贴图片），Enter 发送，Shift+Enter 换行...' : '没有聊天权限，请联系管理员分配分组'"
            :disabled="!canChat"
            class="msg-input"
            @keyup.enter.exact.prevent="sendMessage"
          />
          <el-button type="primary" size="large" :icon="Promotion" :disabled="!canChat" @click="sendMessage">发送</el-button>
        </div>
      </template>

      <el-empty v-else description="请从左侧选择一个在线用户或群聊开始聊天" :image-size="120" />
    </div>

    <!-- ========== 建群对话框 ========== -->
    <el-dialog v-model="createGroupVisible" title="创建群聊" width="420px" append-to-body>
      <el-form label-width="76px">
        <el-form-item label="群名称">
          <el-input v-model="newGroupName" maxlength="50" show-word-limit placeholder="给群起个名字" />
        </el-form-item>
        <el-form-item label="选择成员">
          <el-select
            v-model="newGroupMembers"
            multiple
            filterable
            placeholder="选择群成员（可多选）"
            style="width: 100%"
          >
            <el-option
              v-for="u in candidateUsers"
              :key="u.id"
              :label="u.nickname || u.username"
              :value="u.id"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createGroupVisible = false">取消</el-button>
        <el-button type="primary" :loading="creatingGroup" @click="submitCreateGroup">创建</el-button>
      </template>
    </el-dialog>

    <!-- 被其他端顶下线：阻塞提示，重新登录后才能继续使用 -->
    <el-dialog
      v-model="kickedVisible"
      title="下线提示"
      width="380px"
      append-to-body
      :close-on-click-modal="false"
      :close-on-press-escape="false"
      :show-close="false"
      align-center
    >
      <div class="kicked-body">
        <el-icon class="kicked-icon"><WarningFilled /></el-icon>
        <div class="kicked-text">{{ kickedReason }}</div>
        <div class="kicked-tip">同一账号只允许一个端在线，如需在此端继续使用请重新登录（将顶掉另一端）。</div>
      </div>
      <template #footer>
        <el-button type="primary" @click="relogin">重新登录</el-button>
      </template>
    </el-dialog>

    <!-- 本机归档设置已统一收敛到全局「个人中心 → 本机存储」 -->

  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { UploadFilled, Promotion, Close, Fold, Expand, Search, WarningFilled } from '@element-plus/icons-vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { onlineUsersApi, meApi, listGroups, buildAuthedDownloadUrl, listSimpleUsers, listChatGroups, createChatGroup, dissolveChatGroup, quitChatGroup, getChatHistory, deleteChatMessage } from '../api'
import api from '../api'
import * as ws from '../utils/websocket.js'
import { uploadFile } from '../utils/upload.js'
import * as localArchive from '../utils/localArchive.js'
import { useUserStore } from '../stores/user'
import { PERM } from '../utils/permission'

const userStore = useUserStore()
const router = useRouter()
const isLocalArchiveMode = localArchive.isLocalArchive()

/** 桌面端本机归档配置（保存路径等设置统一在「个人中心 → 本机存储」修改，这里只读缓存） */
const archiveConfig = ref({ enabled: true, messageDir: '', fileDir: '', autoDownloadFiles: true, warnSizeGB: 5 })

// 单端在线：被其他端顶下线后的阻塞提示
const kickedVisible = ref(false)
const kickedReason = ref('您的账号已在其他端登录，当前端已下线')

const me = ref(null)
const onlineUsers = ref([])
const allMembers = ref([])         // 所有成员（含离线）
const memberKeyword = ref('')      // 成员搜索关键词
const memberSections = ref(['online'])  // 在线用户 / 所有成员折叠面板
const groups = ref([])  // 所有分组（用于侧边栏分组展示）
const selectedId = ref(null)
const selectedUser = ref(null)
// ★ messages = 当前选中会话的消息（模板渲染用，ref 保持直接 push 能力）
const messages = ref([])
// ★ sessionMessages = 所有会话的消息快照（会话键 → messages[]）
//    会话键：私聊 'u:<userId>'，群聊 'g:<groupId>'
const sessionMessages = ref({})
// ★ 未读数：{ "u:3": 2, "g:5": 1 }
const unreadCounts = ref({})

// ========== 群聊 / 历史消息 ==========
const chatGroups = ref([])         // 我所在的聊天群
const selectedGroup = ref(null)    // 当前选中的群（与 selectedUser 互斥）
const activeKey = ref(null)        // 当前会话键
const loadingOlder = ref(false)    // 正在加载更早消息
const hasMoreMap = ref({})         // 会话键 → 是否还有更早消息
const loadedMap = ref({})          // 会话键 → 是否已从后端加载过历史
const createGroupVisible = ref(false)
const newGroupName = ref('')
const newGroupMembers = ref([])
const candidateUsers = ref([])
const creatingGroup = ref(false)

/** 私聊会话键 */
const userKey = (id) => 'u:' + id
/** 群聊会话键 */
const groupKey = (id) => 'g:' + id

/** 当前发送目标：私聊为对方 userId，群聊为 "G:群ID" */
const sendTarget = computed(() => {
  if (selectedGroup.value) return 'G:' + selectedGroup.value.id
  return selectedId.value ? String(selectedId.value) : null
})

const headerTitle = computed(() => {
  if (selectedGroup.value) return selectedGroup.value.name
  if (selectedUser.value) return selectedUser.value.nickname || selectedUser.value.username
  return ''
})

const headerSubtitle = computed(() => {
  if (selectedGroup.value) {
    const names = (selectedGroup.value.members || [])
      .map(m => m.nickname || m.username)
      .filter(Boolean)
      .join('、')
    return `${selectedGroup.value.members?.length || 0} 人${names ? ' · ' + names : ''}`
  }
  if (selectedUser.value) {
    const online = onlineUsers.value.some(u => String(u.userId) === String(selectedUser.value.userId))
    const ip = selectedUser.value.lastLoginIp
    return `${online ? '在线' : '离线'}${ip ? ' · ' + ip : ''}`
  }
  return ''
})

/** 当前群是我创建的吗（群主可解散，其他人只能退出） */
const isGroupOwner = computed(() => {
  if (!selectedGroup.value || !me.value) return false
  return String(selectedGroup.value.ownerId) === String(me.value.id)
})

const currentHasMore = computed(() => (activeKey.value ? !!hasMoreMap.value[activeKey.value] : false))
const currentLoaded = computed(() => (activeKey.value ? !!loadedMap.value[activeKey.value] : false))
const currentLoadingHistory = computed(() => loadingOlder.value)

const inputMsg = ref('')
const messageContainer = ref(null)
const fileInputRef = ref(null)  // 隐藏的 <input type="file"> 引用
const expandedGroups = ref([])  // el-collapse 展开的分组名（字符串数组）
let pollTimer = null
let wsMsgUnsubscribe = null

// ========== 权限点（来自 userStore，登录/启动时已拉取） ==========
const canChat = computed(() => userStore.hasPermission(PERM.CHAT_SEND))
const canUpload = computed(() => userStore.hasPermission(PERM.FILE_UPLOAD))
const canDownload = computed(() => userStore.hasPermission(PERM.FILE_DOWNLOAD))

/** 往指定会话追加一条消息（会话缓存 + 当前视图同步） */
function pushToSession(key, msg) {
  if (!key) return
  const arr = [...(sessionMessages.value[key] || []), msg]
  sessionMessages.value = { ...sessionMessages.value, [key]: arr }
  if (activeKey.value === key) {
    messages.value.push(msg)
    scrollToBottom()
  }
}

// ========== 响应式布局状态 ==========
/** 当前视口是否窄屏（手机/平板竖屏） */
const isMobile = ref(typeof window !== 'undefined' && window.innerWidth < 768)
/** 好友列是否展开（所有屏幕通用） */
// ★ 窄屏默认展开抽屉（用户进入页面先看到好友列表，选一个开始聊天）
// ★ 宽屏默认也展开（侧边栏并排显示）
const sidebarOpen = ref(true)

if (typeof window !== 'undefined') {
  window.addEventListener('resize', () => {
    isMobile.value = window.innerWidth < 768
    // resize 不自动改 sidebarOpen（保留用户上次选择）
  })
}

/** 窄屏时，选中用户后自动收起抽屉（开始聊天） */
watch(selectedId, (id) => {
  if (isMobile.value && id) sidebarOpen.value = false
})

const otherOnlineUsers = computed(() => {
  if (!me.value) return onlineUsers.value
  return onlineUsers.value.filter(u => String(u.userId) !== String(me.value.id))
})

/** 昵称或用户名是否命中搜索关键词 */
function matchMember(u) {
  const keyword = memberKeyword.value.trim().toLowerCase()
  if (!keyword) return true
  return `${u.nickname || ''} ${u.username || ''}`.toLowerCase().includes(keyword)
}

/** 搜索后的在线用户 */
const filteredOnlineUsers = computed(() => otherOnlineUsers.value.filter(matchMember))

/** 搜索后的所有成员，在线优先、自己排最后 */
const filteredAllMembers = computed(() => {
  const onlineIds = new Set(onlineUsers.value.map(u => String(u.userId)))
  return allMembers.value
    .map(u => ({
      ...u,
      userId: u.id,
      online: onlineIds.has(String(u.id)),
      isSelf: String(u.id) === String(me.value?.id)
    }))
    .filter(matchMember)
    .sort((a, b) => {
      if (a.isSelf !== b.isSelf) return a.isSelf ? 1 : -1
      if (a.online !== b.online) return a.online ? -1 : 1
      return (a.nickname || a.username || '').localeCompare(b.nickname || b.username || '', 'zh-CN')
    })
})

/**
 * 把在线用户按分组聚合成 [{id, name, users: [...]}]
 * - 有分组的用户进入对应分组
 * - 没分组的用户进入 "未分组"
 * - 空分组不显示
 */
const groupedOnlineUsers = computed(() => {
  const result = []
  const groupMap = new Map()  // groupId → {id, name, users}
  // 先按 groups 表顺序初始化（保留排序）
  for (const g of groups.value) {
    groupMap.set(g.id, { id: g.id, name: g.name, users: [] })
  }
  const ungrouped = { id: 'ungrouped', name: '未分组', users: [] }
  for (const u of filteredOnlineUsers.value) {
    if (u.groupId != null && groupMap.has(u.groupId)) {
      groupMap.get(u.groupId).users.push(u)
    } else {
      ungrouped.users.push(u)
    }
  }
  for (const g of groupMap.values()) {
    if (g.users.length > 0) result.push(g)
  }
  if (ungrouped.users.length > 0) result.push(ungrouped)
  return result
})

/** 分组加载完后默认全部展开（必须放在 groupedOnlineUsers 声明之后） */
watch(groupedOnlineUsers, (list) => {
  expandedGroups.value = list.map(g => String(g.id))
}, { immediate: true })

async function refreshOnline() {
  try {
    const [meRes, onlineRes, groupsRes] = await Promise.all([
      meApi(), onlineUsersApi(), listGroups()
    ])
    me.value = meRes.data
    onlineUsers.value = onlineRes.data || []
    groups.value = groupsRes.data || []
  } catch (e) { /* 忽略轮询错误 */ }
}

/** 加载所有成员（在线状态由 onlineUsers 实时计算，无需频繁刷新此列表） */
async function loadAllMembers() {
  try {
    const res = await listSimpleUsers()
    allMembers.value = (res.data || []).filter(u => u.status == null || u.status === 1)
  } catch (e) {
    ElMessage.error('加载成员列表失败')
  }
}

function selectUser(u) {
  const sid = String(u.userId)
  selectedGroup.value = null
  selectedUser.value = u
  selectedId.value = sid
  activateSession(userKey(sid))
}

/** 从所有成员列表发起会话；不能和自己聊天 */
function selectMember(u) {
  if (u.isSelf) return
  selectUser(u)
}

/** 选中一个群会话 */
function selectGroup(g) {
  selectedGroup.value = g
  selectedUser.value = null
  selectedId.value = null
  activateSession(groupKey(g.id))
  if (isMobile.value) sidebarOpen.value = false
}

/** 切换会话：装载缓存消息 + 清未读 + 首次进入拉历史 */
function activateSession(key) {
  activeKey.value = key
  messages.value = sessionMessages.value[key] ? [...sessionMessages.value[key]] : []
  if (unreadCounts.value[key]) {
    const next = { ...unreadCounts.value }
    delete next[key]
    unreadCounts.value = next
  }
  scrollToBottom()
  if (!loadedMap.value[key]) loadHistory(key)
}

/**
 * 拉取历史消息
 * @param {string} key - 会话键
 * @param {boolean} older - true 表示加载更早（游标为当前最早一条）
 */
async function loadHistory(key, older = false) {
  const isGroup = key.startsWith('g:')
  const targetId = key.slice(2)
  if (older && loadingOlder.value) return
  loadingOlder.value = true
  const container = messageContainer.value
  const prevHeight = container ? container.scrollHeight : 0
  const prevTop = container ? container.scrollTop : 0
  try {
    // 已加载过 → 用最早一条的服务端 ID（桌面端用时间戳）作为游标
    let beforeId = null
    if (older) {
      const existing = sessionMessages.value[key] || []
      const first = existing.find(m => m.serverId != null || m.timestamp != null)
      if (!first) return
      beforeId = first.serverId != null ? first.serverId : first.timestamp
    }
    let items = []
    let hasMore = false
    if (isLocalArchiveMode) {
      const local = await localArchive.loadHistory(key, beforeId, 30)
      items = (local.items || []).map(raw => {
        const m = buildLocalMessage(localArchive.archiveRecordToRaw(raw))
        m.fileRelPath = raw.fileRelPath || null
        hydrateLocalFile(m)
        return m
      })
      hasMore = !!local.hasMore
    } else {
      const params = isGroup ? { groupId: targetId, limit: 30 } : { peerId: targetId, limit: 30 }
      if (beforeId) params.beforeId = beforeId
      const res = await getChatHistory(params)
      if (res.code !== 0) throw new Error(res.msg || '加载历史失败')
      items = (res.data.items || []).map(raw => buildLocalMessage({ ...raw, type: raw.type || 'CHAT' }))
      hasMore = !!res.data.hasMore
    }

    const existing = sessionMessages.value[key] || []
    const knownServerIds = new Set(existing.map(m => m.serverId).filter(id => id != null))
    const knownClientIds = new Set(existing.map(m => m.clientMsgId).filter(Boolean))
    const fresh = items.filter(m =>
      !(m.serverId != null && knownServerIds.has(m.serverId)) &&
      !(m.clientMsgId && knownClientIds.has(m.clientMsgId))
    )

    const merged = older ? [...fresh, ...existing] : [...items, ...existing.filter(m => !items.some(i => i.serverId != null && i.serverId === m.serverId))]
    sessionMessages.value = { ...sessionMessages.value, [key]: merged }
    loadedMap.value = { ...loadedMap.value, [key]: true }
    hasMoreMap.value = { ...hasMoreMap.value, [key]: hasMore }

    if (activeKey.value === key) {
      messages.value = [...merged]
      if (older) {
        // 加载更早消息时保持当前阅读位置
        nextTick(() => {
          const el = messageContainer.value
          if (el) el.scrollTop = el.scrollHeight - prevHeight + prevTop
        })
      } else {
        scrollToBottom()
      }
    }
  } catch (e) {
    ElMessage.error('加载历史消息失败：' + (e.message || '未知错误'))
  } finally {
    loadingOlder.value = false
  }
}

/** 加载当前会话更早的消息 */
function loadOlder() {
  if (!activeKey.value) return
  loadHistory(activeKey.value, true)
}

// ========== 群聊创建 ==========

async function loadChatGroups() {
  try {
    const res = await listChatGroups()
    if (res.code === 0) chatGroups.value = res.data || []
  } catch (e) { /* 忽略 */ }
}

async function openCreateGroup() {
  createGroupVisible.value = true
  newGroupName.value = ''
  newGroupMembers.value = []
  try {
    const res = await listSimpleUsers()
    const list = res.data || []
    candidateUsers.value = list.filter(u => String(u.id) !== String(me.value?.id))
  } catch (e) {
    candidateUsers.value = []
  }
}

async function submitCreateGroup() {
  const name = newGroupName.value.trim()
  if (!name) { ElMessage.warning('请填写群名称'); return }
  if (newGroupMembers.value.length === 0) { ElMessage.warning('请至少选择一名群成员'); return }
  creatingGroup.value = true
  try {
    const res = await createChatGroup(name, newGroupMembers.value)
    if (res.code !== 0) throw new Error(res.msg || '创建失败')
    createGroupVisible.value = false
    await loadChatGroups()
    const created = chatGroups.value.find(g => g.id === res.data.id)
    if (created) selectGroup(created)
    ElMessage.success('群聊创建成功')
  } catch (e) {
    ElMessage.error('创建群聊失败：' + (e.message || '未知错误'))
  } finally {
    creatingGroup.value = false
  }
}

// ========== 解散 / 退出群聊 ==========

/** 从本地状态彻底移除一个群会话（群已解散或我已退出） */
function removeGroupLocally(groupId) {
  const key = groupKey(groupId)
  chatGroups.value = chatGroups.value.filter(g => String(g.id) !== String(groupId))
  if (selectedGroup.value && String(selectedGroup.value.id) === String(groupId)) {
    selectedGroup.value = null
    selectedUser.value = null
    selectedId.value = null
    activeKey.value = null
    messages.value = []
  }
  const dropKey = (obj) => {
    if (!(key in obj)) return obj
    const next = { ...obj }
    delete next[key]
    return next
  }
  sessionMessages.value = dropKey(sessionMessages.value)
  unreadCounts.value = dropKey(unreadCounts.value)
  hasMoreMap.value = dropKey(hasMoreMap.value)
  loadedMap.value = dropKey(loadedMap.value)
}

/** 群主解散当前群聊 */
async function handleDissolveGroup() {
  const group = selectedGroup.value
  if (!group) return
  try {
    await ElMessageBox.confirm(
      `解散后群聊和群内聊天记录都会被删除，且无法恢复。确定解散「${group.name}」吗？`,
      '解散群聊',
      { type: 'warning', confirmButtonText: '解散', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  try {
    const res = await dissolveChatGroup(group.id)
    if (res.code !== 0) throw new Error(res.msg || '解散失败')
    removeGroupLocally(group.id)
    ElMessage.success('群聊已解散')
  } catch (e) {
    ElMessage.error('解散失败：' + (e.message || '未知错误'))
  }
}

/** 普通成员退出当前群聊 */
async function handleQuitGroup() {
  const group = selectedGroup.value
  if (!group) return
  try {
    await ElMessageBox.confirm(`退出后将不再接收「${group.name}」的群消息，确定退出吗？`, '退出群聊', {
      type: 'warning', confirmButtonText: '退出', cancelButtonText: '取消'
    })
  } catch {
    return
  }
  try {
    const res = await quitChatGroup(group.id)
    if (res.code !== 0) throw new Error(res.msg || '退出失败')
    removeGroupLocally(group.id)
    ElMessage.success('已退出群聊')
  } catch (e) {
    ElMessage.error('退出失败：' + (e.message || '未知错误'))
  }
}

// ========== 删除消息 ==========

async function deleteMsg(msg) {
  if (!msg.serverId) return
  try {
    const res = await deleteChatMessage(msg.serverId)
    if (res.code !== 0) throw new Error(res.msg || '删除失败')
    applyDeleted({ id: msg.serverId })
    ElMessage.success('消息已删除')
  } catch (e) {
    ElMessage.error('删除失败：' + (e.message || '未知错误'))
  }
}

/**
 * 处理群变更通知
 * - DISSOLVED：群主解散 → 本地移除该群会话
 * - QUIT：有成员退出（可能是我自己）→ 刷新列表，已不在群里就移除
 */
async function handleGroupChanged(raw) {
  if (raw.groupId == null) return
  const groupId = String(raw.groupId)
  const currentId = selectedGroup.value ? String(selectedGroup.value.id) : null
  await loadChatGroups()
  const latest = chatGroups.value.find(g => String(g.id) === groupId)
  if (!latest) {
    if (currentId === groupId && raw.content === 'DISSOLVED') ElMessage.info('该群聊已被群主解散')
    removeGroupLocally(groupId)
    return
  }
  // 自己还在群里：用最新数据刷新群名与成员
  if (currentId === groupId) selectedGroup.value = latest
}

// ========== WebSocket 消息处理 ==========

/** 被其他端顶下线：停止轮询并弹出阻塞提示，不再自动重连 */
function handleKicked(raw) {
  kickedReason.value = raw.content || '您的账号已在其他端登录，当前端已下线'
  kickedVisible.value = true
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
}

/** 重新登录：清掉本端登录态回登录页（再次登录会顶掉另一端） */
function relogin() {
  kickedVisible.value = false
  if (pollTimer) { clearInterval(pollTimer); pollTimer = null }
  ws.disconnect()
  userStore.logout()
  router.replace('/login')
}

function handleWsMessage(raw) {
  // 统一转 String，避免 Number vs String 比较失败（后端转发 JSON 时不会自动转换类型）
  const myId = String(me.value?.id)
  const fromId = raw.from != null ? String(raw.from) : null
  const toId = raw.to != null ? String(raw.to) : null

  // 被其他端顶下线（服务端推送 KICKED 后关闭连接）
  if (raw.type === 'KICKED') { handleKicked(raw); return }
  // 断线重连成功（首次连接由 onMounted 的 ws.connect 直接返回，不会走到这里）→ 刷新在线状态并补齐断线期间的消息
  if (raw.type === 'AUTH_OK') {
    refreshOnline()
    if (activeKey.value) loadHistory(activeKey.value)
    return
  }
  // 服务端回执：用已落库消息替换本地临时消息
  if (raw.type === 'CHAT_ACK') { applyAck(raw); return }
  // 消息被删除（自己删或对方删）
  if (raw.type === 'MESSAGE_DELETED') { applyDeleted(raw); return }
  // 群变更（群主解散 / 成员退出）→ 刷新群列表
  if (raw.type === 'GROUP_CHANGED') { handleGroupChanged(raw); return }

  // 群聊消息 to = "G:群ID"，会推给所有在线群成员，不能被 toId !== myId 过滤掉
  const isGroupMsg = raw.groupId != null || (toId != null && toId.startsWith('G:'))

  // 只处理发给我的、群聊的或者广播的
  if (!isGroupMsg && toId && toId !== 'ALL' && toId !== myId) return
  // AUTH_OK 已处理，PING/PONG 已处理
  if (raw.type === 'CONNECTED' || raw.type === 'PING' || raw.type === 'PONG') return
  if (raw.type === 'ERROR') return
  // FILE_DONE 仅作传输信令：文件作为 CHAT(contentType='FILE') 消息入库并展示，避免重复气泡
  if (raw.type === 'FILE_DONE') return

  const msg = buildLocalMessage(raw)
  const isFromMe = fromId === myId

  // 如果是 FILE_OFFER 且对方是接收方（from !== myId）→ 弹通知
  if (raw.type === 'FILE_OFFER' && !isFromMe) {
    ElMessage.info(`${getDisplayName(raw.from)} 想发文件给你: ${raw.fileName}`)
  }

  // FILE_ACCEPT 表示对方同意了我们的文件 offer → 开始上传
  if (raw.type === 'FILE_ACCEPT' && !isFromMe) {
    const pending = pendingFileOffers.find(p => p.fileId === raw.fileId)
    if (pending) {
      uploadFileAndNotify(pending)
      pendingFileOffers = pendingFileOffers.filter(p => p.fileId !== raw.fileId)
    }
  }

  // FILE_READY → 接收方收到：文件已存到服务器 D:/jianchuan-files/，提示用户
  if (raw.type === 'FILE_READY' && !isFromMe) {
    addSystemMsg(`${getDisplayName(raw.from)} 的 ${raw.fileName} 已保存到服务器下载目录`)
  }

  // FILE_ERROR / FILE_REJECT → 弹出提示
  if ((raw.type === 'FILE_ERROR' || raw.type === 'FILE_REJECT') && !isFromMe) {
    ElMessage.error(raw.content || '文件传输失败')
  }

  // ===== 核心：按会话路由消息 =====
  // 群聊 → 'g:<groupId>'；私聊我发出的 → 对方 'u:<toUserId>'；私聊收到的 → 发送者 'u:<fromId>'
  let sessionKey = null
  if (isGroupMsg) {
    const gid = raw.groupId != null ? raw.groupId : toId.slice(2)
    sessionKey = groupKey(gid)
  } else if (isFromMe) {
    sessionKey = toId ? userKey(toId) : null
  } else if (fromId) {
    sessionKey = userKey(fromId)
  }

  if (sessionKey) {
    const arr = [...(sessionMessages.value[sessionKey] || [])]
    // 去重：同一条消息（服务端 ID 或客户端消息 ID 相同）只保留一份
    const duplicated = arr.some(m =>
      (msg.serverId != null && m.serverId === msg.serverId) ||
      (msg.clientMsgId && m.clientMsgId === msg.clientMsgId)
    )
    if (!duplicated) {
      arr.push(msg)
      sessionMessages.value = { ...sessionMessages.value, [sessionKey]: arr }
      if (isLocalArchiveMode) archiveMessageAndFile(raw, sessionKey, msg)

      // 如果当前就在这个会话 → 同步到当前 messages + 滚到底
      if (activeKey.value === sessionKey) {
        messages.value.push(msg)
        scrollToBottom()
      } else if (!isFromMe) {
        // 不是我发的，且当前没在这个会话 → 未读+1
        unreadCounts.value = {
          ...unreadCounts.value,
          [sessionKey]: (unreadCounts.value[sessionKey] || 0) + 1
        }
      }
    }
  } else {
    // 广播 / 系统消息 → 只在当前选中会话显示
    scrollToBottom()
  }
}

/** 从已落库消息推导会话键（ACK / 删除通知用） */
function sessionKeyOfPersisted(raw) {
  if (raw.groupId != null) return groupKey(raw.groupId)
  const to = raw.to != null ? String(raw.to) : null
  if (to && to.startsWith('G:')) return groupKey(to.slice(2))
  if (to) return userKey(to)
  return null
}

/** 服务端回执：把本地临时消息替换为已落库消息（带上服务端 ID / 时间） */
function applyAck(raw) {
  const key = sessionKeyOfPersisted(raw)
  if (!key) return
  const arr = [...(sessionMessages.value[key] || [])]
  // 桌面端：本机归档记录保持不变，只把服务端消息 ID 补上（用于删除、去重）
  if (isLocalArchiveMode) {
    const idx = arr.findIndex(m =>
      (raw.clientMsgId && m.clientMsgId === raw.clientMsgId) ||
      (raw.id != null && m.serverId != null && m.serverId === raw.id)
    )
    if (idx >= 0) {
      const serverId = raw.id != null ? raw.id : arr[idx].serverId
      arr[idx] = {
        ...arr[idx],
        pending: false,
        serverId,
        id: serverId != null ? serverId : arr[idx].id,
        canDelete: serverId != null && ['CHAT', 'IMAGE', 'FILE'].includes(arr[idx].type)
      }
      sessionMessages.value = { ...sessionMessages.value, [key]: arr }
      if (activeKey.value === key) messages.value = [...arr]
    }
    return
  }
  const acked = buildLocalMessage({ ...raw, type: raw.type === 'CHAT_ACK' ? 'CHAT' : raw.type })
  acked.pending = false

  const idx = arr.findIndex(m =>
    (raw.clientMsgId && m.clientMsgId === raw.clientMsgId) ||
    (m.serverId != null && m.serverId === acked.serverId)
  )
  if (idx >= 0) {
    arr[idx] = acked
  } else {
    // 本地没有占位消息（多端登录 / 离线重放）→ 直接作为新消息并入
    arr.push(acked)
  }
  sessionMessages.value = { ...sessionMessages.value, [key]: arr }
  if (activeKey.value === key) messages.value = [...arr]
}

/** 消息被删除：从所有会话缓存中移除（桌面端本机归档不受他人删除影响） */
function applyDeleted(raw) {
  if (isLocalArchiveMode) return
  const id = raw.id != null ? Number(raw.id) : null
  if (!id) return
  const next = {}
  for (const [key, arr] of Object.entries(sessionMessages.value)) {
    next[key] = arr.filter(m => Number(m.serverId) !== id)
  }
  sessionMessages.value = next
  if (activeKey.value) messages.value = [...(next[activeKey.value] || [])]
}

function buildLocalMessage(raw) {
  const myId = String(me.value?.id)
  const isMine = String(raw.from) === myId

  // ★ 图片/文件消息：WS 发过来时 type='CHAT'、contentType='IMAGE'/'FILE'，转成对应类型给模板用
  // 下载链接优先用 diskName（服务器真实落盘名，重名带序号），旧数据无 diskName 时回退 fileName
  let msgType = raw.type || 'CHAT'
  let url = null
  if (msgType === 'CHAT' && (raw.contentType === 'IMAGE' || raw.contentType === 'FILE')) {
    msgType = raw.contentType
    url = buildAuthedDownloadUrl(raw.diskName || raw.fileName)
  }

  const serverId = raw.id != null ? raw.id : null
  return {
    uid: serverId != null ? 'srv-' + serverId : 'loc-' + Date.now() + '-' + Math.random().toString(36).slice(2, 8),
    id: serverId != null ? serverId : (raw.timestamp + '-' + Math.random()),
    serverId,                                          // ★ 服务端消息 ID（未落库为 null）
    clientMsgId: raw.clientMsgId || null,              // ★ 客户端消息 ID（用于 ACK 对账）
    from: isMine ? 'me' : 'peer',
    originalFrom: raw.from != null ? String(raw.from) : null,
    originalTo: raw.to != null ? String(raw.to) : null,
    senderName: raw.senderName || null,                // ★ 群聊里显示发送者昵称
    groupId: raw.groupId != null ? raw.groupId : null,
    type: msgType,
    content: raw.content,
    url,                                              // ★ 图片消息的下载 URL
    fileId: raw.fileId,
    fileName: raw.fileName,
    diskName: raw.diskName || null,
    fileSize: raw.fileSize,
    transferred: raw.transferred,
    fileRelPath: raw.fileRelPath || null,
    contentType: raw.contentType || null,
    timestamp: raw.timestamp || null,
    time: raw.timestamp ? new Date(raw.timestamp).toLocaleTimeString() : '',
    to: raw.to,
    // 只有自己发出的、已落库的文本/图片/文件消息可以删除
    canDelete: isMine && serverId != null && (msgType === 'CHAT' || msgType === 'IMAGE' || msgType === 'FILE')
  }
}

/** 桌面端：先落盘聊天文件，再把消息追加写入本机 messages.jsonl */
async function archiveMessageAndFile(raw, key, msg) {
  if (!isLocalArchiveMode || !key || !msg) return
  try {
    const isImage = msg.type === 'IMAGE'
    const isFile = msg.type === 'FILE'
    const isFileDone = msg.type === 'FILE_DONE'
    if (archiveConfig.value.autoDownloadFiles && (isImage || isFile || isFileDone) && msg.fileName) {
      const saved = await localArchive.saveChatFile({
        fileId: msg.fileId,
        fileName: msg.fileName,
        diskName: msg.diskName,
        conversationKey: key,
        fileSize: msg.fileSize,
        timestamp: msg.timestamp
      })
      if (saved?.relativePath) {
        msg.fileRelPath = saved.relativePath
        if (isImage) {
          const resolved = await localArchive.resolveFile(saved.relativePath)
          if (resolved?.url) msg.url = resolved.url
        }
      }
    }
    await localArchive.appendMessage(key, localArchive.toArchiveRecord(key, msg))
  } catch (e) {
    console.warn('[简传归档] 归档消息失败:', e)
  }
}

/** 桌面端：把本机历史消息里的图片 URL 指向已落盘文件 */
async function hydrateLocalFile(msg) {
  if (!isLocalArchiveMode || !msg?.fileRelPath || msg.type !== 'IMAGE') return
  const resolved = await localArchive.resolveFile(msg.fileRelPath)
  if (resolved?.url) msg.url = resolved.url
}

function addSystemMsg(text) {
  messages.value.push({
    uid: 'sys-' + Date.now() + '-' + Math.random().toString(36).slice(2, 6),
    id: 'sys-' + Date.now(),
    from: 'system',
    content: text
  })
  scrollToBottom()
}

function getDisplayName(userId) {
  if (!userId) return '未知'
  if (String(userId) === String(me.value?.id)) return '我'
  const u = onlineUsers.value.find(u => String(u.userId) === String(userId))
  return u ? (u.nickname || u.username) : '用户#' + userId
}

// ========== 聊天消息发送 ==========

function sendMessage() {
  if (!canChat.value) {
    ElMessage.warning('没有聊天权限，请联系管理员分配分组')
    return
  }
  const content = inputMsg.value.trim()
  const target = sendTarget.value
  if (!content || !target) return
  // 实时连接未建立（断线重连中 / 被下线）：直接提示，避免本地出现永远“发送中”的假消息
  if (!ws.isConnected()) {
    ElMessage.error('与服务器的实时连接已断开，正在重连，请稍后再发')
    return
  }

  // 客户端消息 ID：服务端据此去重，并通过 CHAT_ACK 回执服务端 ID
  const clientMsgId = 'c' + Date.now().toString(36) + Math.random().toString(36).slice(2, 8)
  const now = Date.now()
  pushToSession(activeKey.value, {
    uid: 'loc-' + clientMsgId,
    id: clientMsgId,
    serverId: null,
    clientMsgId,
    from: 'me',
    originalFrom: String(me.value?.id),
    type: 'CHAT',
    contentType: 'TEXT',
    content,
    to: target,
    groupId: selectedGroup.value ? selectedGroup.value.id : null,
    senderName: me.value?.nickname || me.value?.username,
    timestamp: now,
    time: new Date(now).toLocaleTimeString(),
    pending: true,
    canDelete: false
  })

  if (isLocalArchiveMode) {
    localArchive.appendMessage(activeKey.value, localArchive.toArchiveRecord(activeKey.value, {
      clientMsgId, serverId: null, originalFrom: String(me.value?.id),
      senderName: me.value?.nickname || me.value?.username,
      type: 'CHAT', contentType: 'TEXT', content,
      to: target, groupId: selectedGroup.value ? selectedGroup.value.id : null,
      timestamp: now
    }))
  }

  ws.sendChat(target, content, clientMsgId)
  inputMsg.value = ''
  scrollToBottom()
}

// ========== 文件传输 ==========

let pendingFileOffers = [] // [{ fileId, fileName, fileSize, file, toUserId }]

function openFileDialog() {
  if (!canUpload.value) {
    ElMessage.warning('没有文件上传权限，请联系管理员分配分组')
    return
  }
  if (selectedGroup.value) {
    ElMessage.warning('群聊暂不支持文件传输，请使用私聊发送文件')
    return
  }
  if (!selectedId.value) {
    ElMessage.warning('请先选择要发送文件的对象')
    return
  }
  fileInputRef.value?.click()
}

async function handleFileSelect(e) {
  const file = e.target.files?.[0]
  if (!file || !selectedId.value) return
  const fileId = 'f' + Date.now().toString(16) + Math.random().toString(16).slice(2, 10)
  const toUserId = String(selectedId.value)

  pendingFileOffers.push({ fileId, fileName: file.name, fileSize: file.size, file, toUserId })

  // 先 WS offer 给对方，等对方 ACCEPT 后才开始上传
  ws.sendFileOffer(toUserId, fileId, file.name, file.size)

  // 前端先显示"等待对方接受"
  pushToSession(activeKey.value, {
    uid: 'loc-' + fileId,
    id: Date.now(),
    from: 'me',
    type: 'FILE_OFFER',
    fileId, fileName: file.name, fileSize: file.size,
    content: `等对方接受 ${formatSize(file.size)}`,
    time: new Date().toLocaleTimeString()
  })

  ElMessage.info(`已发送文件请求，等待 ${getDisplayName(toUserId)} 接受`)
  e.target.value = ''
}

/**
 * 粘贴事件处理：从剪贴板提取图片（截图 / Ctrl+V 粘贴）
 * 图片直接上传 + 发聊天消息（不走 FILE_OFFER 流程，因为剪贴板图片没有文件名）
 */
async function onPaste(e) {
  if (!selectedId.value) return
  const items = e.clipboardData?.items
  if (!items) return
  // 找第一张图片
  for (let i = 0; i < items.length; i++) {
    const item = items[i]
    if (item.kind === 'file' && item.type.startsWith('image/')) {
      e.preventDefault()
      const file = item.getAsFile()
      if (file) {
        // 给剪贴板图片生成一个合理的文件名（浏览器不给）
        const ext = item.type.split('/')[1] || 'png'
        const name = `paste-${Date.now()}.${ext}`
        await sendImageDirect(file, name)
      }
      break  // 只处理第一张
    }
  }
}

/**
 * 直接发图片（跳过 FILE_OFFER，适合粘贴图片场景）
 * 流程：上传 → 用 sendChat 发 IMAGE 特殊消息 → 接收方也能看到 <img>
 */
async function sendImageDirect(file, displayName) {
  const target = sendTarget.value
  const key = activeKey.value
  if (!target || !key) return
  const myId = String(me.value.id)
  const localPreviewUrl = URL.createObjectURL(file)
  const clientMsgId = 'c' + Date.now().toString(36) + Math.random().toString(36).slice(2, 8)
  const localId = 'img-' + clientMsgId

  // 本地先显示占位（有 Blob URL 即时预览 + 进度条）
  const myMsg = {
    uid: localId,
    id: localId,
    clientMsgId,
    from: 'me',
    type: 'IMAGE_PROGRESS',
    fileName: displayName, fileSize: file.size,
    previewUrl: localPreviewUrl,
    transferred: 0,
    time: new Date().toLocaleTimeString()
  }
  pushToSession(key, myMsg)
  scrollToBottom()

  try {
    // 上传（用分块上传，图片一般远小于 10MB 一块，所以很快）
    const result = await uploadFile(file, myId, (uploaded) => {
      myMsg.transferred = uploaded   // 响应式更新进度条
    })

    // 上传完成 → 把本地占位替换成最终的 IMAGE 消息
    const downloadUrl = buildAuthedDownloadUrl(result.diskName || result.fileName)
    const arr = (sessionMessages.value[key] || []).filter(m => m.uid !== localId)
    const finalImgMsg = {
      uid: 'loc-' + clientMsgId,
      id: localId,
      clientMsgId,
      from: 'me',
      originalFrom: myId,
      type: 'IMAGE',
      contentType: 'IMAGE',
      fileId: result.fileId,
      fileName: result.fileName,
      diskName: result.diskName,
      fileSize: file.size,
      url: downloadUrl,
      to: target,
      groupId: selectedGroup.value ? selectedGroup.value.id : null,
      senderName: me.value?.nickname || me.value?.username,
      timestamp: Date.now(),
      time: new Date().toLocaleTimeString(),
      pending: true,
      canDelete: false
    }
    arr.push(finalImgMsg)
    sessionMessages.value = { ...sessionMessages.value, [key]: arr }
    if (activeKey.value === key) messages.value = [...arr]
    scrollToBottom()
    URL.revokeObjectURL(localPreviewUrl)
    if (isLocalArchiveMode) archiveMessageAndFile({ type: 'IMAGE' }, key, finalImgMsg)

    // ★ 通过 WebSocket 发 CHAT + contentType='IMAGE'（带真实落盘名，入库后历史图片不串位）
    ws.sendRaw({
      type: 'CHAT',
      from: myId,
      to: target,
      contentType: 'IMAGE',
      fileId: result.fileId,
      fileName: result.fileName,
      diskName: result.diskName,
      fileSize: file.size,
      clientMsgId,
      timestamp: Date.now()
    })
  } catch (err) {
    myMsg.type = 'IMAGE_ERROR'
    myMsg.error = err.message || '上传失败'
    ElMessage.error('图片上传失败：' + (err.message || '未知错误'))
    setTimeout(() => URL.revokeObjectURL(localPreviewUrl), 30000)
  }
}

/** 点图片全屏预览 */
function previewImage(url) {
  window.open(url, '_blank')
}

async function acceptFileOffer(msg) {
  // 接收方接受 —— 目标就是 FILE_OFFER 的发送方（用 originalFrom，不要用 from 那个 'peer'/'me' 归一化值）
  const fromUserId = String(msg.originalFrom)
  ws.sendFileAccept(fromUserId, msg.fileId)
  ElMessage.success('已接受文件，对方上传完成后会出现在聊天记录中')

  pushToSession(activeKey.value, {
    uid: 'loc-file-accept-' + Date.now(),
    id: Date.now(),
    from: 'me',
    type: 'FILE_ACCEPT',
    fileId: msg.fileId, fileName: msg.fileName, fileSize: msg.fileSize,
    content: `已接受 ${msg.fileName}`,
    time: new Date().toLocaleTimeString()
  })
}

function rejectFileOffer(msg) {
  // 目标就是 FILE_OFFER 的发送方
  const fromUserId = String(msg.originalFrom)
  ws.sendFileReject(fromUserId, msg.fileId, '对方拒绝')
  pushToSession(activeKey.value, {
    uid: 'loc-file-reject-' + Date.now(),
    id: Date.now(),
    from: 'me',
    type: 'FILE_REJECT',
    fileId: msg.fileId,
    content: `已拒绝 ${msg.fileName}`,
    time: new Date().toLocaleTimeString()
  })
}

async function uploadFileAndNotify(pending) {
  const myId = String(me.value.id)
  const targetId = pending.toUserId   // 用创建 offer 时就记录好的接收方 userId，不要依赖 selectedId
  const offerMsg = messages.value.find(m => m.type === 'FILE_OFFER' && m.fileId === pending.fileId && m.from === 'me')
  if (offerMsg) offerMsg.content = '上传中...'

  try {
    let lastProgress = 0
    const result = await uploadFile(pending.file, myId, (uploaded, total) => {
      const progress = Math.round(uploaded / total * 100)
      if (progress - lastProgress >= 5 || uploaded === total) { // 每 5% 或完成时更新
        ws.sendFileProgress(targetId, pending.fileId, uploaded, total)
        lastProgress = progress
      }
      if (offerMsg) {
        offerMsg.content = `上传中 ${progress}%`
      }
    })

    // 上传完：保留实时信令兼容旧流程
    ws.sendFileReady(targetId, result.fileId, result.fileName, result.fileSize)
    ws.sendFileDone(targetId, result.fileId, result.fileName)

    // 正式文件消息：WEB 端由后端落 MySQL，刷新后历史中仍可下载；桌面端落本机归档
    const clientMsgId = 'c' + Date.now().toString(36) + Math.random().toString(36).slice(2, 8)
    const now = Date.now()
    const doneMsg = {
      uid: 'loc-' + clientMsgId,
      id: clientMsgId,
      clientMsgId,
      serverId: null,
      from: 'me',
      originalFrom: myId,
      type: 'FILE',
      contentType: 'FILE',
      fileId: result.fileId,
      fileName: result.fileName,
      diskName: result.diskName,
      fileSize: result.fileSize,
      to: targetId,
      groupId: selectedGroup.value ? selectedGroup.value.id : null,
      senderName: me.value?.nickname || me.value?.username,
      timestamp: now,
      content: `已发送 ${result.fileName}`,
      time: new Date(now).toLocaleTimeString(),
      pending: true,
      canDelete: false
    }
    pushToSession(activeKey.value, doneMsg)
    if (isLocalArchiveMode) archiveMessageAndFile({ type: 'FILE' }, activeKey.value, doneMsg)
    ws.sendRaw({
      type: 'CHAT',
      from: myId,
      to: targetId,
      contentType: 'FILE',
      fileId: result.fileId,
      fileName: result.fileName,
      diskName: result.diskName,
      fileSize: result.fileSize,
      content: doneMsg.content,
      clientMsgId,
      timestamp: now
    })

    ElMessage.success('文件发送完成')
  } catch (e) {
    console.error(e)
    ws.sendFileError(targetId, pending.fileId, '上传失败: ' + e.message)
    ElMessage.error('文件上传失败')
  }
}

/**
 * 打开「个人中心 → 本机存储」页签（配置消息保存路径 / 文件保存路径）。
 * 个人中心弹窗挂在 Main.vue 全局，通过 window 事件唤起。
 */
function openStorageSettings() {
  if (!isLocalArchiveMode) return
  window.dispatchEvent(new CustomEvent('jianchuan-open-profile', { detail: { tab: 'storage' } }))
}

/** 个人中心保存存储设置后同步本页的自动保存开关等缓存 */
function onArchiveConfigChanged(evt) {
  const cfg = evt?.detail
  if (cfg) archiveConfig.value = { ...archiveConfig.value, ...cfg }
}

/** 用系统默认程序打开本机已保存的文件 */
async function openLocalFile(relativePath) {
  const res = await localArchive.openFile(relativePath)
  if (res) ElMessage.error('打开本机文件失败：' + res)
}

async function downloadReceivedFile(fileName, fileId = null, diskName = null) {
  if (isLocalArchiveMode) {
    try {
      const saved = await localArchive.saveChatFile({
        fileId, fileName, diskName, conversationKey: activeKey.value, timestamp: Date.now()
      })
      if (!saved) throw new Error('主进程未返回保存结果')
      ElMessage.success(`已保存到本机：${saved.absolutePath}`)
      if (!saved.skipped && saved.relativePath) await openLocalFile(saved.relativePath)
    } catch (e) {
      ElMessage.error('保存到本机失败：' + (e.message || '未知错误'))
    }
    return
  }
  // 先创建一条"下载中"消息，后续进度会更新这条
  const dlMsg = {
    uid: 'dl-' + Date.now(),
    id: 'dl-' + Date.now(),
    from: 'me',
    type: 'DOWNLOAD_PROGRESS',
    fileName,
    transferred: 0,
    fileSize: 0,
    time: new Date().toLocaleTimeString()
  }
  pushToSession(activeKey.value, dlMsg)
  scrollToBottom()

  try {
    const token = localStorage.getItem('jianchuan_token')
    const url = buildAuthedDownloadUrl(diskName || fileName)
    const res = await fetch(url, {
      headers: token ? { Authorization: 'Bearer ' + token } : {}
    })
    if (!res.ok) throw new Error('HTTP ' + res.status)

    const totalSize = parseInt(res.headers.get('Content-Length') || '0', 10)
    dlMsg.fileSize = totalSize

    const reader = res.body.getReader()
    const chunks = []
    let received = 0

    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      chunks.push(value)
      received += value.length
      dlMsg.transferred = received   // 直接改响应式 ref → 模板自动重渲染！
    }

    // 合并 → Blob → 浏览器下载
    const blob = new Blob(chunks)
    const blobUrl = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = blobUrl
    a.download = fileName
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    setTimeout(() => URL.revokeObjectURL(blobUrl), 500)

    // 下载完成 → 转成完成状态
    dlMsg.type = 'DOWNLOAD_DONE'
    ElMessage.success(`✅ ${fileName} 下载完成`)
  } catch (e) {
    dlMsg.type = 'DOWNLOAD_ERROR'
    dlMsg.error = e.message || '未知错误'
    ElMessage.error('下载失败：' + (e.message || '未知错误'))
  }
}

// ========== 工具 ==========

function scrollToBottom() {
  nextTick(() => {
    if (messageContainer.value) messageContainer.value.scrollTop = messageContainer.value.scrollHeight
  })
}

function formatSize(bytes) {
  if (!bytes || bytes < 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let i = 0
  let v = bytes
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i++ }
  return v.toFixed(2) + ' ' + units[i]
}

/**
 * 安全地计算百分比：
 * - transferred 或 fileSize 为 null/undefined → 0
 * - fileSize 为 0 → 0
 * - NaN/Infinity → 0
 * - clamp 到 [0, 100]（el-progress 要求）
 */
function clampPercent(transferred, fileSize) {
  if (!transferred || !fileSize || fileSize <= 0) return 0
  const pct = Math.round((transferred / fileSize) * 100)
  if (!isFinite(pct) || isNaN(pct)) return 0
  return Math.max(0, Math.min(100, pct))
}

// ========== 生命周期 ==========

onMounted(async () => {
  await refreshOnline()
  await loadAllMembers()
  await loadChatGroups()
  pollTimer = setInterval(refreshOnline, 15000)

  // 桌面端：读取本机归档配置（自动保存开关等），并监听个人中心里的设置变更
  if (isLocalArchiveMode) {
    window.addEventListener('jianchuan-archive-config-changed', onArchiveConfigChanged)
    try {
      const cfg = await localArchive.getConfig()
      if (cfg) archiveConfig.value = { ...archiveConfig.value, ...cfg }
    } catch (e) {
      console.warn('[简传归档] 读取配置失败:', e)
    }
  }

  // 建立 WebSocket
  const token = localStorage.getItem('jianchuan_token')
  if (token) {
    try {
      await ws.connect(token)
      wsMsgUnsubscribe = ws.onMessage(handleWsMessage)
      // 拉离线消息 —— 用 api 实例自动带 JWT token
      try {
        const res = await api.get('/auth/offline-messages')
        if (res?.data?.length) {
          res.data.forEach(m => {
            // Web 端消息以 MySQL 历史为准：这里只累加未读提示；桌面端直接落本机归档
            if (m.type === 'CHAT' && !isLocalArchiveMode) {
              if (m.from != null && String(m.from) === String(me.value?.id)) return
              const isGroup = m.groupId != null || (m.to != null && String(m.to).startsWith('G:'))
              const key = isGroup
                ? groupKey(m.groupId != null ? m.groupId : String(m.to).slice(2))
                : userKey(String(m.from))
              unreadCounts.value = { ...unreadCounts.value, [key]: (unreadCounts.value[key] || 0) + 1 }
              return
            }
            handleWsMessage(m)
          })
        }
      } catch (e) { /* 无离线消息或 401，忽略 */ }
    } catch (e) {
      console.warn('WebSocket 连接失败:', e)
    }
  }
})

onUnmounted(() => {
  if (pollTimer) clearInterval(pollTimer)
  if (wsMsgUnsubscribe) wsMsgUnsubscribe()
  if (isLocalArchiveMode) window.removeEventListener('jianchuan-archive-config-changed', onArchiveConfigChanged)
  ws.disconnect()
})
</script>

<style scoped>
.chat-page { height: 100%; display: flex; background: #fff; position: relative; }

/* ========== Sidebar 基础 ========== */
/* ========== 群聊区 ========== */
.group-section { padding: 4px 8px 8px; }
.group-section-header {
  display: flex; align-items: center; justify-content: space-between;
  padding: 2px 4px 6px;
}
.group-section-title { font-size: 13px; color: #909399; font-weight: 500; }
.group-empty { font-size: 12px; color: #b1b3b8; padding: 4px 6px 8px; }
.group-avatar { background: #67c23a; color: #fff; }
.group-item .user-name { font-weight: 500; }

/* 群聊消息里的发送者昵称 */
.bubble-sender { font-size: 12px; color: #909399; margin-bottom: 4px; }

/* 发送中 / 删除 */
.pending-tag { font-size: 12px; color: #c0c4cc; margin-left: 6px; }
.delete-link { margin-left: 8px; padding: 0; height: auto; font-size: 12px; }

/* 历史消息加载条 */
.history-bar {
  display: flex; align-items: center; justify-content: center;
  min-height: 28px; padding: 2px 0 6px;
}
.history-end { font-size: 12px; color: #c0c4cc; }

.sidebar {
  width: 280px;
  background: #fafbfc;
  border-right: 1px solid #e4e7ed;
  display: flex; flex-direction: column;
  transition: width 0.25s ease, transform 0.25s ease;
  flex-shrink: 0;
  z-index: 10;
}

/* 宽屏收起 → 宽度 0 + overflow hidden */
.sidebar.sidebar-collapsed { width: 0; overflow: hidden; border-right: none; }

/* 抽屉式基础（窄屏） */
.sidebar.sidebar-drawer {
  position: absolute;
  top: 0; left: 0; bottom: 0;
  width: 85%;
  max-width: 320px;
  box-shadow: 2px 0 12px rgba(0,0,0,0.15);
  transform: translateX(-100%);   /* 默认在屏幕外 */
  z-index: 100;
}
.sidebar.sidebar-drawer.sidebar-open { transform: translateX(0); }  /* 滑入 */

/* 窄屏抽屉里的关闭按钮 */
.sidebar-close-btn { margin-left: auto; }

/* 窄屏遮罩（点它 = 关抽屉） */
.sidebar-overlay {
  position: absolute;
  top: 0; right: 0; bottom: 0; left: 0;
  background: rgba(0,0,0,0.35);
  z-index: 99;
  animation: fadeIn 0.2s ease;
}
@keyframes fadeIn {
  from { opacity: 0; }
  to   { opacity: 1; }
}

/* ========== Sidebar 内部样式 ========== */
.sidebar-header { padding: 16px; display: flex; align-items: center; justify-content: space-between; }
.sidebar-title { font-size: 15px; font-weight: 600; color: #303133; }
.self-badge { display: flex; align-items: center; gap: 10px; padding: 12px; margin: 0 12px; background: #ecf5ff; border-radius: 8px; border: 1px solid #d9ecff; }
.me-avatar { background: #409eff; color: #fff; }
.me-info { flex: 1; min-width: 0; }
.me-name { font-size: 14px; color: #303133; font-weight: 600; }
.me-ip { font-size: 12px; color: #909399; margin-top: 2px; }
.divider { height: 1px; background: #ebeef5; margin: 12px; }
.user-list { flex: 1; overflow-y: auto; padding: 0 8px 8px; }
.member-search { padding: 0 16px 10px; }
.member-collapse { border: none; }
.member-collapse :deep(.el-collapse-item__header) { height: 42px; padding: 0 6px; background: transparent; font-weight: 600; }
.member-collapse :deep(.el-collapse-item__wrap) { background: transparent; border-bottom: none; }
.member-collapse :deep(.el-collapse-item__content) { padding-bottom: 6px; }
.member-section-title { margin-right: 8px; font-size: 13px; color: #606266; }
.member-empty { padding: 14px 8px; text-align: center; color: #909399; font-size: 12px; }
.user-item.is-self { cursor: default; opacity: .75; }
.user-item.is-self:hover { background: transparent; }
.group-collapse { border: none; }
.group-collapse :deep(.el-collapse-item__header) {
  background: transparent;
  font-weight: 600;
  color: #606266;
  height: 36px;
  padding: 0 4px;
  border-bottom: none;
}
.group-collapse :deep(.el-collapse-item__wrap) { background: transparent; border-bottom: none; }
.group-collapse :deep(.el-collapse-item__content) { padding-bottom: 4px; }
.group-title { display: flex; align-items: center; gap: 6px; }
.text-muted { color: #c0c4cc; }
.user-item { display: flex; align-items: center; gap: 10px; padding: 10px; border-radius: 8px; cursor: pointer; position: relative; margin-bottom: 4px; transition: background 0.15s; }
.user-item:hover { background: #ecf5ff; }
.user-item.active { background: #d9ecff; }
.user-item.has-unread { background: #fdf6ec; }        /* 未读 → 浅橙高亮 */
.user-item.has-unread.active { background: #faecd8; }
.user-badge { flex-shrink: 0; }
.user-avatar { background: #67c23a; color: #fff; }
.user-info { flex: 1; min-width: 0; }
.user-name { font-size: 14px; color: #303133; font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.user-ip { font-size: 12px; color: #909399; }
.status-dot { width: 10px; height: 10px; border-radius: 50%; }
.status-dot.online { background: #67c23a; box-shadow: 0 0 6px #67c23a; }
.status-dot.offline { background: #c0c4cc; }

/* ========== 全局浮动箭头按钮 ========== */
.sidebar-fab {
  position: absolute;
  left: 4px;                         /* 默认：贴最左边 */
  top: 50%;
  transform: translateY(-50%);
  z-index: 200;
  box-shadow: 0 2px 8px rgba(0,0,0,0.25);
  transition: left 0.25s ease;      /* 平滑跟 sidebar 一起移动 */
}
/* 宽屏 + 展开：移到 sidebar 右边缘（280px） */
.sidebar-fab.sidebar-fab-open { left: 284px; }
/* 窄屏 drawer 展开：移到 drawer 右边缘（85% 的位置） */
.sidebar-fab.sidebar-fab-open.sidebar-fab-mobile { left: 85%; }
/* 窄屏收起：贴最左 */
.sidebar-fab.sidebar-fab-mobile { left: 4px; }

/* ========== Chat Area ========== */
.chat-area { flex: 1; display: flex; flex-direction: column; min-width: 0; }

.chat-header { display: flex; align-items: center; gap: 12px; padding: 16px 20px; border-bottom: 1px solid #e4e7ed; background: #fff; }
.sidebar-toggle-btn { flex-shrink: 0; }  /* 不被压缩 */
.chat-header-info { flex: 1; }
.chat-header-name { font-size: 16px; font-weight: 600; color: #303133; }
.chat-header-ip { font-size: 12px; color: #909399; margin-top: 2px; }
.chat-header-actions { flex-shrink: 0; }

.chat-messages { flex: 1; overflow-y: auto; padding: 20px; background: #f5f7fa; }
.message-item { margin-bottom: 16px; }
.system-msg { text-align: center; color: #909399; font-size: 12px; background: rgba(0,0,0,0.04); padding: 4px 12px; border-radius: 12px; display: block; }
.bubble-wrap { display: flex; align-items: flex-end; gap: 8px; }
.message-item.mine .bubble-wrap { flex-direction: row-reverse; }
.bubble { max-width: 60%; padding: 10px 14px; border-radius: 12px; font-size: 14px; line-height: 1.5; }
.message-item.mine .bubble { background: #409eff; color: #fff; border-bottom-right-radius: 4px; }
.message-item.theirs .bubble { background: #fff; color: #303133; border: 1px solid #e4e7ed; border-bottom-left-radius: 4px; }
.bubble-content { word-break: break-all; }

.file-offer { border: 1px dashed #409eff; background: #ecf5ff; color: #303133; }
.file-offer-mine { background: #409eff; color: #fff; }
.file-offer-title { font-weight: 600; margin-bottom: 6px; }
.file-offer-info { margin-bottom: 10px; }
.file-offer-name { font-size: 15px; font-weight: 500; }
.file-offer-size { font-size: 12px; color: #909399; }
.file-offer-btns { display: flex; gap: 8px; }

.file-progress-title { font-size: 13px; font-weight: 500; }

.bubble-time { font-size: 11px; opacity: 0.6; margin-top: 4px; }
.message-item.mine .bubble-time { text-align: right; }

.chat-input-area { display: flex; align-items: center; gap: 10px; padding: 16px 20px; border-top: 1px solid #e4e7ed; background: #fff; }
.file-btn-wrap { display: flex; flex-direction: column; align-items: center; gap: 4px; cursor: pointer; }
.upload-tip { font-size: 11px; color: #c0c4cc; }
.msg-input { flex: 1; }

/* ========== 图片气泡 ========== */
.bubble.image-bubble { padding: 6px; max-width: 260px; }
.chat-image {
  display: block;
  max-width: 240px;
  max-height: 240px;
  width: auto;
  height: auto;
  border-radius: 6px;
  cursor: zoom-in;
  transition: transform 0.15s ease;
}
.chat-image:hover { transform: scale(1.02); box-shadow: 0 2px 8px rgba(0,0,0,0.2); }
.image-progress-bar { margin-top: 6px; }

.kicked-body { display: flex; flex-direction: column; align-items: center; text-align: center; gap: 10px; padding: 6px 0; }
.kicked-icon { font-size: 42px; color: #e6a23c; }
.kicked-text { font-size: 15px; font-weight: 600; color: #303133; }
.kicked-tip { font-size: 12px; color: #909399; line-height: 1.6; }

/* ========== 响应式 ========== */

/* 窄屏（< 768px）：抽屉模式 + 更紧凑布局 */
@media (max-width: 767px) {
  .sidebar-header { padding: 12px; }
  .sidebar-title { font-size: 14px; }
  .bubble { max-width: 75%; }
  .chat-header { padding: 12px; gap: 8px; }
  .chat-header-name { font-size: 15px; }
  .chat-input-area { padding: 10px 12px; gap: 6px; }
  .chat-messages { padding: 12px; }
}

/* 超窄屏（< 480px）：更小字体 */
@media (max-width: 479px) {
  .sidebar.sidebar-drawer { width: 260px; }
  .bubble { max-width: 85%; font-size: 13px; padding: 8px 12px; }
  .user-item { padding: 8px; }
  .user-name { font-size: 13px; }
  .me-name { font-size: 13px; }
  .chat-header-ip { font-size: 11px; }
  .sidebar-header { padding: 10px; }
}

/* 平板横屏（768~1024）：侧栏稍窄 */
@media (min-width: 768px) and (max-width: 1024px) {
  .sidebar { width: 220px; }
}

/* 桌面端升级入口已迁移至全局组件 components/UpdaterDock.vue */
</style>
