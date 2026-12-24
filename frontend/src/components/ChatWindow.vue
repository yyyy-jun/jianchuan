<!--
  中间聊天窗口组件
  消息列表 + 输入区，右侧气泡是自己发的，左侧是对方发的
  =====================================================================
-->
<script setup>
import { computed, ref, nextTick, watch } from 'vue'
import { useAppStore } from '../stores/app'
import { formatSize, formatTime } from '../utils/file'
import ChatInput from './ChatInput.vue'

const store = useAppStore()

const msgListRef = ref(null)

/** 当前选中设备的历史消息 */
const messages = computed(() => store.getHistory(store.currentPeerId))

/** 滚动到底部 */
async function scrollToBottom() {
  await nextTick()
  if (msgListRef.value) {
    msgListRef.value.scrollTop = msgListRef.value.scrollHeight
  }
}

// 新消息自动滚到底
watch(messages, () => scrollToBottom(), { deep: true })

/** 判断一条消息是不是自己发的 */
function isMine(msg) {
  return msg.from === store.self?.deviceId
}

/** 获取当前选中设备的名称 */
const currentDeviceName = computed(() => {
  const d = store.devices.find(x => x.deviceId === store.currentPeerId)
  return d?.deviceName || '未选择'
})
</script>

<template>
  <section class="chat-area">
    <!-- 未选设备的空状态 -->
    <div v-if="!store.currentPeerId" class="empty-chat">
      <el-icon :size="48" color="rgba(255,255,255,0.15)"><ChatDotRound /></el-icon>
      <h3>选择一个设备开始聊天</h3>
      <p>局域网内发现的设备会自动显示在左侧列表</p>
    </div>

    <!-- 已选设备：聊天界面 -->
    <template v-else>
      <!-- 聊天窗口头部 -->
      <header class="chat-header">
        <div class="peer-info">
          <el-icon :size="20"><User /></el-icon>
          <span class="peer-name">{{ currentDeviceName }}</span>
          <el-tag size="small" type="success" effect="dark" round>在线</el-tag>
        </div>
      </header>

      <!-- 消息列表 -->
      <div class="msg-list" ref="msgListRef">
        <template v-if="messages.length === 0">
          <div class="no-msg-hint">
            <p>和 <strong>{{ currentDeviceName }}</strong> 还没有聊天记录</p>
            <p class="tip">发个消息或者传个文件吧</p>
          </div>
        </template>

        <div
          v-for="(msg, idx) in messages"
          :key="idx"
          class="msg-item"
          :class="{ mine: isMine(msg) }"
        >
          <div class="avatar">
            <el-icon :size="16"><User /></el-icon>
          </div>

          <div class="bubble-wrap">
            <!-- 普通文本消息 -->
            <div v-if="msg.type === 'CHAT'" class="bubble text-bubble">
              {{ msg.content }}
            </div>

            <!-- 文件请求气泡 -->
            <div v-else-if="msg.type === 'FILE_REQUEST'" class="bubble file-bubble">
              <div class="file-icon">
                <el-icon :size="24"><Document /></el-icon>
              </div>
              <div class="file-meta">
                <div class="file-name">{{ msg.fileName }}</div>
                <div class="file-size">{{ formatSize(msg.fileSize) }}</div>
              </div>
              <el-tag
                v-if="!isMine(msg)"
                size="small"
                type="warning"
                effect="dark"
              >
                请求中...
              </el-tag>
              <el-tag
                v-else
                size="small"
                type="info"
                effect="dark"
              >
                已发送
              </el-tag>
            </div>

            <!-- 文件完成气泡 -->
            <div v-else-if="msg.type === 'FILE_DONE'" class="bubble file-bubble done">
              <el-icon :size="18" color="#52c41a"><CircleCheckFilled /></el-icon>
              <span>{{ msg.fileName }} {{ isMine(msg) ? '发送' : '接收' }}完成</span>
            </div>

            <div class="msg-time">{{ formatTime(msg.timestamp) }}</div>
          </div>
        </div>
      </div>

      <!-- 输入区 -->
      <ChatInput />
    </template>
  </section>
</template>

<style scoped>
.chat-area {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* 空状态 */
.empty-chat {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: rgba(255, 255, 255, 0.35);
  text-align: center;
}
.empty-chat h3 {
  font-size: 16px;
  font-weight: 500;
  color: rgba(255, 255, 255, 0.6);
}
.empty-chat p { font-size: 13px; }

/* 聊天头部 */
.chat-header {
  padding: 12px 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: rgba(20, 20, 40, 0.4);
}
.peer-info {
  display: flex;
  align-items: center;
  gap: 10px;
}
.peer-name {
  font-weight: 600;
  color: #fff;
}

/* 消息列表 */
.msg-list {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
}

.no-msg-hint {
  text-align: center;
  color: rgba(255, 255, 255, 0.3);
  padding: 40px;
}
.no-msg-hint strong { color: rgba(255, 255, 255, 0.6); }
.no-msg-hint .tip { font-size: 12px; margin-top: 6px; }

.msg-item {
  display: flex;
  gap: 10px;
  margin-bottom: 16px;
}
.msg-item.mine { flex-direction: row-reverse; }

.avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea, #764ba2);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  flex-shrink: 0;
}
.msg-item.mine .avatar {
  background: linear-gradient(135deg, #00c6ff, #0072ff);
}

.bubble-wrap {
  max-width: 70%;
  display: flex;
  flex-direction: column;
}
.msg-item.mine .bubble-wrap { align-items: flex-end; }

.bubble {
  padding: 10px 14px;
  border-radius: 14px;
  font-size: 14px;
  line-height: 1.5;
  word-break: break-all;
}

/* 文本气泡 */
.text-bubble {
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  border-top-left-radius: 4px;
}
.msg-item.mine .text-bubble {
  background: linear-gradient(135deg, #667eea, #764ba2);
  border-top-right-radius: 4px;
  border-top-left-radius: 14px;
}

/* 文件气泡 */
.file-bubble {
  display: flex;
  align-items: center;
  gap: 12px;
  background: rgba(102, 126, 234, 0.15);
  border: 1px solid rgba(102, 126, 234, 0.3);
  border-top-left-radius: 4px;
  min-width: 240px;
}
.msg-item.mine .file-bubble {
  background: rgba(0, 198, 255, 0.15);
  border-color: rgba(0, 198, 255, 0.3);
  border-top-right-radius: 4px;
  border-top-left-radius: 14px;
}
.file-bubble.done {
  background: rgba(82, 196, 26, 0.1);
  border-color: rgba(82, 196, 26, 0.3);
  color: #95de64;
  gap: 6px;
}
.file-icon {
  width: 40px;
  height: 40px;
  border-radius: 8px;
  background: rgba(102, 126, 234, 0.3);
  display: flex;
  align-items: center;
  justify-content: center;
  color: #a8b8ff;
}
.file-meta { min-width: 0; flex: 1; }
.file-name {
  font-weight: 500;
  color: #fff;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.file-size {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.5);
  margin-top: 2px;
}

.msg-time {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.3);
  margin-top: 4px;
  padding: 0 6px;
}
</style>
