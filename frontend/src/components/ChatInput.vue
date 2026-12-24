<!--
  聊天输入区组件
  包含：文本输入框 + 发送按钮 + 文件选择按钮
  =====================================================================
-->
<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { useAppStore } from '../stores/app'

const store = useAppStore()

const text = ref('')
const fileInput = ref(null)

/** 发送文本消息 */
function sendText() {
  const content = text.value.trim()
  if (!content) return
  if (!store.currentPeerId) {
    ElMessage.warning('请先选择聊天对象')
    return
  }
  store.sendChatText(store.currentPeerId, content)
  text.value = ''
}

/** 回车发送，Shift+回车换行（ElInput 的 autosize 自动处理） */
function onKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendText()
  }
}

/** 点击文件按钮 → 触发隐藏的 input[type=file] */
function pickFile() {
  fileInput.value?.click()
}

/** 选择文件后发送请求 */
function onFileChange(e) {
  const file = e.target.files?.[0]
  if (!file) return
  if (!store.currentPeerId) {
    ElMessage.warning('请先选择聊天对象')
    return
  }

  store.requestSendFile(store.currentPeerId, file)
  ElMessage.info(`已发送文件请求：${file.name}，等待对方同意...`)

  // 清空 input，这样同一个文件可以重复选
  e.target.value = ''
}
</script>

<template>
  <footer class="chat-input">
    <!-- 文件选择（隐藏） -->
    <input
      ref="fileInput"
      type="file"
      hidden
      @change="onFileChange"
    />

    <!-- 文件按钮 -->
    <button class="tool-btn" @click="pickFile" title="发送文件">
      <el-icon :size="22"><Paperclip /></el-icon>
    </button>

    <!-- 文本输入 -->
    <el-input
      v-model="text"
      type="textarea"
      :autosize="{ minRows: 1, maxRows: 4 }"
      placeholder="输入消息，Enter 发送，Shift+Enter 换行..."
      resize="none"
      @keydown="onKeydown"
      clearable
    />

    <!-- 发送按钮 -->
    <button class="send-btn" :disabled="!text.trim()" @click="sendText">
      <el-icon :size="20"><Promotion /></el-icon>
      <span>发送</span>
    </button>
  </footer>
</template>

<style scoped>
.chat-input {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 14px 20px;
  background: rgba(20, 20, 40, 0.6);
  backdrop-filter: blur(10px);
  border-top: 1px solid rgba(255, 255, 255, 0.06);
}

/* 工具按钮 */
.tool-btn {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  border: none;
  background: rgba(255, 255, 255, 0.08);
  color: rgba(255, 255, 255, 0.7);
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
  flex-shrink: 0;
}
.tool-btn:hover {
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
  transform: translateY(-1px);
}

/* 输入框：深色覆盖 */
.chat-input :deep(.el-textarea__inner) {
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.1);
  color: #fff;
  border-radius: 10px;
  padding: 10px 14px;
  font-size: 14px;
  resize: none;
}
.chat-input :deep(.el-textarea__inner::placeholder) {
  color: rgba(255, 255, 255, 0.3);
}
.chat-input :deep(.el-textarea__inner:focus) {
  border-color: rgba(102, 126, 234, 0.5);
  background: rgba(255, 255, 255, 0.1);
}

/* 发送按钮 */
.send-btn {
  height: 40px;
  padding: 0 20px;
  border-radius: 10px;
  border: none;
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
  font-size: 14px;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: all 0.2s;
  flex-shrink: 0;
}
.send-btn:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 4px 15px rgba(102, 126, 234, 0.4);
}
.send-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}
</style>
