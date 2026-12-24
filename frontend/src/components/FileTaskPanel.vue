<!--
  底部文件传输面板组件
  展示所有正在发送/接收的文件任务，带进度条
  =====================================================================
-->
<script setup>
import { computed } from 'vue'
import { useAppStore } from '../stores/app'
import { formatSize } from '../utils/file'

const store = useAppStore()

/** 活跃任务（非 done 的） */
const activeTasks = computed(() =>
  store.fileTasks.filter(t =>
    t.status !== 'done' && t.status !== 'rejected' && t.status !== 'canceled'
  )
)

/** 已完成/失败的任务（隐藏起来） */
function dismissTask(fileId) {
  store.removeDoneTask(fileId)
}

function cancel(fileId) {
  store.cancelFile(fileId)
}
</script>

<template>
  <div v-if="activeTasks.length > 0" class="file-panel">
    <header class="panel-header">
      <el-icon><FolderOpened /></el-icon>
      <span>文件传输（{{ activeTasks.length }}）</span>
    </header>

    <div class="task-list">
      <div
        v-for="task in activeTasks"
        :key="task.fileId"
        class="task-item"
      >
        <div class="task-icon" :class="task.direction">
          <el-icon :size="18">
            <component :is="task.direction === 'send' ? 'Upload' : 'Download'" />
          </el-icon>
        </div>

        <div class="task-info">
          <div class="task-name">
            {{ task.fileName }}
            <el-tag
              size="small"
              :type="task.direction === 'send' ? 'primary' : 'success'"
              effect="dark"
              round
            >
              {{ task.direction === 'send' ? '发送' : '接收' }}
            </el-tag>
          </div>
          <div class="task-meta">
            <span>{{ formatSize(task.fileSize) }}</span>
            <span class="progress-text">
              {{ task.status === 'receiving' || task.status === 'sending'
                ? `${task.progress || 0}%`
                : task.status === 'pending' ? '等待对方同意...'
                : task.status === 'rejected' ? '对方拒绝'
                : task.status === 'canceled' ? '已取消'
                : task.status === 'failed' ? '失败'
                : '...' }}
            </span>
          </div>
          <el-progress
            :percentage="task.progress || 0"
            :status="task.status === 'failed' ? 'exception' : task.status === 'rejected' || task.status === 'canceled' ? 'warning' : ''"
            :stroke-width="4"
            :show-text="false"
          />
        </div>

        <div class="task-actions">
          <el-button
            v-if="task.status !== 'pending' && task.status !== 'rejected' && task.status !== 'canceled' && task.status !== 'failed'"
            link
            type="danger"
            size="small"
            @click="cancel(task.fileId)"
          >
            <el-icon><Close /></el-icon>
          </el-button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.file-panel {
  max-height: 180px;
  background: rgba(15, 15, 35, 0.85);
  backdrop-filter: blur(10px);
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.panel-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 16px;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.5);
  text-transform: uppercase;
  letter-spacing: 1px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.05);
}

.task-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.task-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 12px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.04);
  margin-bottom: 6px;
}
.task-item:last-child { margin-bottom: 0; }

.task-icon {
  width: 36px;
  height: 36px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.task-icon.send {
  background: rgba(102, 126, 234, 0.2);
  color: #a8b8ff;
}
.task-icon.recv {
  background: rgba(82, 196, 26, 0.2);
  color: #95de64;
}

.task-info {
  flex: 1;
  min-width: 0;
}
.task-name {
  font-size: 13px;
  color: #fff;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.task-meta {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.4);
  display: flex;
  justify-content: space-between;
  margin: 4px 0 6px;
}
.progress-text { color: rgba(255, 255, 255, 0.6); }

.task-actions {
  flex-shrink: 0;
}
</style>
