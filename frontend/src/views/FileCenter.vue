<template>
  <div class="file-center">
    <div class="page-header">
      <h2>文件中心</h2>
      <div class="header-actions">
        <el-button v-if="tab !== 'shared'" type="primary" :icon="Upload"
          :disabled="!canUpload" @click="openUpload">上传文件</el-button>
        <el-button v-if="tab !== 'shared'" :icon="FolderAdd"
          :disabled="!canUpload" @click="openMkdir">新建目录</el-button>
        <el-button :icon="Refresh" @click="reload" :loading="loading">刷新</el-button>
      </div>
    </div>

    <!-- 空间切换（内容统一渲染在下方，避免重复模版） -->
    <el-tabs v-model="tab" class="space-tabs" @tab-change="onTabChange">
      <el-tab-pane label="我的文件" name="mine" />
      <el-tab-pane label="公开文件夹" name="public" />
      <el-tab-pane label="部门文件" name="dept" />
      <el-tab-pane label="我收到的分享" name="shared" />
    </el-tabs>

    <!-- ========== 我的 / 公开 / 部门 共用文件列表 ========== -->
    <div v-if="tab !== 'shared'">
      <div class="file-filter-bar">
        <el-input v-model="filterDraft.name" placeholder="按文件名称搜索" clearable
          class="filter-name" @keyup.enter="applyFilters" />
        <el-input v-model="filterDraft.ownerName" placeholder="按上传人搜索" clearable
          class="filter-owner" @keyup.enter="applyFilters" />
        <el-date-picker v-model="filterDraft.dateRange" type="daterange" value-format="YYYY-MM-DD"
          start-placeholder="上传开始日期" end-placeholder="上传结束日期" class="filter-date" />
        <el-button type="primary" :icon="Search" @click="applyFilters">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>

      <div class="breadcrumb-bar">
        <el-breadcrumb separator="/">
          <el-breadcrumb-item @click="goTo(null)" class="crumb-link">{{ spaceLabel }}</el-breadcrumb-item>
          <el-breadcrumb-item v-for="(n, idx) in breadcrumb" :key="n.id"
            @click="idx < breadcrumb.length - 1 && goTo(n.id)"
            :class="{ 'crumb-link': idx < breadcrumb.length - 1 }">
            {{ n.name }}
          </el-breadcrumb-item>
        </el-breadcrumb>
        <div class="space-tip">{{ spaceTip }}</div>
      </div>

      <el-alert v-if="deptUnavailable" type="warning" :closable="false" show-icon
        title="你还没有加入任何部门，暂时看不到部门文件。请联系管理员分配部门。" />

      <template v-else>
        <el-table :data="nodes" v-loading="loading" stripe style="width: 100%">
          <el-table-column label="" width="50">
            <template #default="{ row }">
              <span class="node-icon">{{ row.type === 'DIR' ? '📁' : iconOf(row) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="名称" min-width="240">
            <template #default="{ row }">
              <span v-if="row.type === 'DIR'" class="dir-link" @click="goTo(row.id)">{{ row.name }}</span>
              <span v-else>{{ row.name }}</span>
            </template>
          </el-table-column>
          <el-table-column label="上传者" width="140">
            <template #default="{ row }">
              <el-tag v-if="tab !== 'mine'" size="small" type="info">{{ row.ownerName || '-' }}</el-tag>
              <span v-else class="text-muted">{{ row.ownerName || '-' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="大小" width="110">
            <template #default="{ row }">
              <span v-if="row.type === 'FILE'">{{ formatSize(row.size) }}</span>
              <span v-else class="text-muted">-</span>
            </template>
          </el-table-column>
          <el-table-column label="上传时间" width="170">
            <template #default="{ row }">{{ formatTime(row.createTime) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="320" fixed="right">
            <template #default="{ row }">
              <el-button v-if="row.type === 'FILE'" size="small" text type="primary" :icon="Download"
                :disabled="!canDownload" @click="download(row)">下载</el-button>
              <el-button v-if="row.type === 'FILE' && isMine(row)" size="small" text type="success" :icon="Share"
                :disabled="!canShare" @click="openShare(row)">分享</el-button>
              <el-button v-if="canManage(row)" size="small" text type="warning" :icon="Edit"
                @click="openRename(row)">重命名</el-button>
              <el-button v-if="canManage(row)" size="small" text type="danger" :icon="Delete"
                :disabled="!canDelete" @click="removeNode(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>

        <el-empty v-if="!loading && nodes.length === 0" :description="emptyText" />
      </template>
    </div>

    <!-- ========== 我收到的分享 ========== -->
    <div v-else>
      <el-table :data="sharedList" v-loading="loading" stripe style="width: 100%">
        <el-table-column label="" width="50">
          <template #default="{ row }"><span class="node-icon">{{ iconOf(row) }}</span></template>
        </el-table-column>
        <el-table-column label="文件名" min-width="240">
          <template #default="{ row }">{{ row.name }}</template>
        </el-table-column>
        <el-table-column label="大小" width="110">
          <template #default="{ row }">{{ formatSize(row.size) }}</template>
        </el-table-column>
        <el-table-column label="分享者" width="160">
          <template #default="{ row }">
            <el-tag size="small" type="success">{{ row.sharedByName }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="分享时间" width="170">
          <template #default="{ row }">{{ formatTime(row.updateTime) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" text :icon="Download"
              :disabled="!canDownload" @click="download(row)">下载</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!loading && sharedList.length === 0" description="还没有人分享文件给你" />
    </div>

    <!-- ========== 上传对话框 ========== -->
    <el-dialog v-model="uploadVisible" title="上传文件" width="500px" :close-on-click-modal="false">
      <div class="upload-target">上传到：<b>{{ currentPathText }}</b></div>
      <el-upload
        ref="uploadRef"
        drag
        :auto-upload="false"
        :limit="1"
        :on-change="onFilePicked"
        :on-remove="() => pickedFile = null"
      >
        <el-icon size="60" color="#c0c4cc"><UploadFilled /></el-icon>
        <div class="el-upload__text">拖拽文件到这里，或 <em>点击选择</em></div>
      </el-upload>
      <div v-if="uploadProgress > 0 && uploadProgress < 100" style="margin-top:16px">
        <el-progress :percentage="uploadProgress" :stroke-width="12" />
      </div>
      <template #footer>
        <el-button @click="uploadVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!pickedFile || uploading" :loading="uploading" @click="doUpload">
          开始上传
        </el-button>
      </template>
    </el-dialog>

    <!-- ========== 新建目录对话框 ========== -->
    <el-dialog v-model="mkdirVisible" title="新建目录" width="420px">
      <el-form label-width="90px">
        <el-form-item label="位置"><span>{{ currentPathText }}</span></el-form-item>
        <el-form-item label="目录名" required>
          <el-input v-model="mkdirName" placeholder="如：产品资料" @keyup.enter="doMkdir" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="mkdirVisible = false">取消</el-button>
        <el-button type="primary" @click="doMkdir">创建</el-button>
      </template>
    </el-dialog>

    <!-- ========== 重命名对话框 ========== -->
    <el-dialog v-model="renameVisible" title="重命名" width="420px">
      <el-input v-model="renameName" @keyup.enter="doRename" />
      <template #footer>
        <el-button @click="renameVisible = false">取消</el-button>
        <el-button type="primary" @click="doRename">保存</el-button>
      </template>
    </el-dialog>

    <!-- ========== 分享对话框 ========== -->
    <el-dialog v-model="shareVisible" title="分享文件" width="540px">
      <div class="share-filename">📎 {{ shareTarget?.name }}</div>
      <el-form label-width="90px">
        <el-form-item label="分享给">
          <el-select v-model="shareSelected" multiple filterable placeholder="选择用户" style="width:100%">
            <el-option v-for="u in allUsers" :key="u.id" :label="(u.nickname || u.username) + ' (' + u.username + ')'"
              :value="u.id" :disabled="u.id === myId" />
          </el-select>
        </el-form-item>
      </el-form>
      <el-divider />
      <div class="share-history-title">已分享给：</div>
      <div v-if="existingShares.length === 0" class="text-muted">还没有分享给任何人</div>
      <div v-for="s in existingShares" :key="s.toUserId" class="share-item">
        <el-tag size="small">{{ s.toNickname || s.toUsername }}</el-tag>
        <span class="share-time">{{ formatTime(s.createTime) }}</span>
        <el-button size="small" text type="danger" @click="doUnshare(s.toUserId)">取消</el-button>
      </div>
      <template #footer>
        <el-button @click="shareVisible = false">关闭</el-button>
        <el-button type="primary" :disabled="shareSelected.length === 0" @click="doShare">分享</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Upload, FolderAdd, Refresh, Download, Share, Edit, Delete, UploadFilled, Search } from '@element-plus/icons-vue'
import {
  fcUpload, fcList, fcPublicList, fcDeptList, fcSharedToMe, fcBreadcrumb, fcMkdir,
  fcRename, fcDelete, fcShare, fcListShares, fcUnshare, fcDownloadUrl,
  listSimpleUsers
} from '../api'
import { useUserStore } from '../stores/user'
import { PERM } from '../utils/permission'

const userStore = useUserStore()
const myId = computed(() => userStore.userInfo?.id)
const isAdmin = computed(() => userStore.userInfo?.role === 'ADMIN' || userStore.userInfo?.username === 'admin')

// ========== 权限 ==========
const canUpload = computed(() => userStore.hasPermission(PERM.FC_UPLOAD))
const canDownload = computed(() => userStore.hasPermission(PERM.FC_DOWNLOAD))
const canShare = computed(() => userStore.hasPermission(PERM.FC_SHARE))
const canDelete = computed(() => userStore.hasPermission(PERM.FC_DELETE))

// ========== 状态 ==========
const tab = ref('mine')            // mine / public / dept / shared
const loading = ref(false)
const nodes = ref([])              // 当前空间的列表
const sharedList = ref([])         // 收到的分享
const breadcrumb = ref([])         // 当前路径（不含根）
const dirByTab = reactive({ mine: null, public: null, dept: null })

// 组合筛选：草稿在输入框，点击“查询”后复制到 activeFilters 再请求后端
const filterDraft = reactive({ name: '', ownerName: '', dateRange: null })
const activeFilters = reactive({ name: '', ownerName: '', startDate: null, endDate: null })
const hasActiveFilters = computed(() => !!(
  activeFilters.name || activeFilters.ownerName || activeFilters.startDate || activeFilters.endDate
))

/** 当前空间对应后端 scope */
const tabScope = computed(() => (tab.value === 'public' ? 'PUBLIC' : tab.value === 'dept' ? 'DEPT' : 'PRIVATE'))
const spaceLabel = computed(() => ({ mine: '我的文件', public: '公开文件夹', dept: '部门文件' }[tab.value] || ''))
const spaceTip = computed(() => ({
  mine: '仅自己可见',
  public: '所有登录用户都能看到这里的文件',
  dept: '仅你所在部门的成员可见'
}[tab.value] || ''))
const deptUnavailable = computed(() => tab.value === 'dept' && !userStore.userInfo?.groupId)

const currentDirId = computed(() => dirByTab[tab.value] ?? null)

const currentPathText = computed(() => {
  const parts = breadcrumb.value.map(n => n.name)
  return [spaceLabel.value, ...parts].join(' / ')
})

const emptyText = computed(() => {
  if (hasActiveFilters.value) return '当前目录没有符合条件的文件'
  return {
    mine: '这里还很空，点个上传吧',
    public: '公开文件夹还没有文件，上传一个让大家都能看到',
    dept: '部门文件夹还没有文件，上传一个给同事共享'
  }[tab.value] || '暂无内容'
})

function isMine(row) {
  return row.ownerId === myId.value
}
function canManage(row) {
  return isMine(row) || isAdmin.value
}

// ========== 数据加载 ==========
async function loadSpace() {
  const dir = currentDirId.value
  const fn = tab.value === 'public' ? fcPublicList : tab.value === 'dept' ? fcDeptList : fcList
  const res = await fn(dir, activeFilters)
  if (res.code !== 0) {
    nodes.value = []
    breadcrumb.value = []
    ElMessage.warning(res.msg || '加载失败')
    return
  }
  nodes.value = res.data || []
  const br = await fcBreadcrumb(dir)
  breadcrumb.value = br.data || []
}
async function loadShared() {
  const res = await fcSharedToMe()
  sharedList.value = res.data || []
}

/** 应用组合筛选 */
function applyFilters() {
  activeFilters.name = filterDraft.name?.trim() || ''
  activeFilters.ownerName = filterDraft.ownerName?.trim() || ''
  activeFilters.startDate = filterDraft.dateRange?.[0] || null
  activeFilters.endDate = filterDraft.dateRange?.[1] || null
  reload()
}

/** 清空全部筛选条件 */
function resetFilters() {
  filterDraft.name = ''
  filterDraft.ownerName = ''
  filterDraft.dateRange = null
  activeFilters.name = ''
  activeFilters.ownerName = ''
  activeFilters.startDate = null
  activeFilters.endDate = null
  reload()
}

async function reload() {
  loading.value = true
  try {
    if (tab.value === 'shared') await loadShared()
    else if (deptUnavailable.value) { nodes.value = []; breadcrumb.value = [] }
    else await loadSpace()
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '加载失败')
  } finally {
    loading.value = false
  }
}
function onTabChange() { reload() }

// ========== 目录导航 ==========
async function goTo(dirId) {
  dirByTab[tab.value] = dirId
  await reload()
}

// ========== 上传 ==========
const uploadVisible = ref(false)
const uploadRef = ref()
const pickedFile = ref(null)
const uploading = ref(false)
const uploadProgress = ref(0)

function openUpload() {
  pickedFile.value = null
  uploadProgress.value = 0
  uploadVisible.value = true
  uploadRef.value?.clearFiles()
}
function onFilePicked(file) {
  pickedFile.value = file.raw
}
async function doUpload() {
  if (!pickedFile.value) return
  uploading.value = true
  uploadProgress.value = 0
  try {
    const res = await fcUpload(pickedFile.value, currentDirId.value, (p) => uploadProgress.value = p, tabScope.value)
    if (res.code === 0) {
      ElMessage.success('上传成功')
      uploadVisible.value = false
      await reload()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '上传失败')
  } finally {
    uploading.value = false
  }
}

// ========== 新建目录 ==========
const mkdirVisible = ref(false)
const mkdirName = ref('')
function openMkdir() {
  mkdirName.value = ''
  mkdirVisible.value = true
}
async function doMkdir() {
  if (!mkdirName.value?.trim()) { ElMessage.warning('请输入目录名'); return }
  try {
    const res = await fcMkdir(mkdirName.value.trim(), currentDirId.value, tabScope.value)
    if (res.code === 0) {
      ElMessage.success('已创建')
      mkdirVisible.value = false
      await reload()
    } else ElMessage.error(res.msg)
  } catch (e) { ElMessage.error(e?.response?.data?.msg || '创建失败') }
}

// ========== 重命名 ==========
const renameVisible = ref(false)
const renameName = ref('')
const renameTarget = ref(null)
function openRename(row) {
  renameTarget.value = row
  renameName.value = row.name
  renameVisible.value = true
}
async function doRename() {
  if (!renameName.value?.trim()) return
  try {
    const res = await fcRename(renameTarget.value.id, renameName.value.trim())
    if (res.code === 0) {
      ElMessage.success('已重命名')
      renameVisible.value = false
      await reload()
    } else ElMessage.error(res.msg)
  } catch (e) { ElMessage.error(e?.response?.data?.msg || '重命名失败') }
}

// ========== 删除 ==========
async function removeNode(row) {
  try {
    const isDir = row.type === 'DIR'
    await ElMessageBox.confirm(
      `确定删除${isDir ? '目录' : '文件'} "${row.name}" 吗？${isDir ? '目录下所有内容都会被删除！' : ''}`,
      '危险操作', { type: 'warning' }
    )
    const res = await fcDelete(row.id)
    if (res.code === 0) {
      ElMessage.success('已删除')
      await reload()
    } else ElMessage.error(res.msg)
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.msg || '删除失败')
  }
}

// ========== 下载 ==========
function download(row) {
  const url = fcDownloadUrl(row.id)
  const a = document.createElement('a')
  a.href = url
  a.download = row.name
  document.body.appendChild(a)
  a.click()
  a.remove()
}

// ========== 分享 ==========
const shareVisible = ref(false)
const shareTarget = ref(null)
const allUsers = ref([])
const shareSelected = ref([])
const existingShares = ref([])

async function openShare(row) {
  shareTarget.value = row
  shareSelected.value = []
  existingShares.value = []
  shareVisible.value = true
  // 加载用户列表（任何登录用户都能调）
  try {
    const res = await listSimpleUsers()
    allUsers.value = res.data || []
  } catch (e) {
    ElMessage.error('拉用户列表失败')
  }
  await loadSharesOf()
}
async function loadSharesOf() {
  if (!shareTarget.value) return
  try {
    const res = await fcListShares(shareTarget.value.id)
    existingShares.value = res.data || []
  } catch (e) { /* 忽略 */ }
}
async function doShare() {
  if (shareSelected.value.length === 0) return
  try {
    const res = await fcShare(shareTarget.value.id, shareSelected.value)
    if (res.code === 0) {
      ElMessage.success('已分享')
      shareSelected.value = []
      await loadSharesOf()
    } else ElMessage.error(res.msg)
  } catch (e) { ElMessage.error(e?.response?.data?.msg || '分享失败') }
}
async function doUnshare(toUserId) {
  try {
    const res = await fcUnshare(shareTarget.value.id, toUserId)
    if (res.code === 0) {
      ElMessage.success('已取消分享')
      await loadSharesOf()
    } else ElMessage.error(res.msg)
  } catch (e) { ElMessage.error(e?.response?.data?.msg || '取消失败') }
}

// ========== 工具 ==========
function formatSize(bytes) {
  if (bytes == null || bytes === 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let i = 0, n = bytes
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++ }
  return n.toFixed(n >= 100 || i === 0 ? 0 : 1) + ' ' + units[i]
}
function formatTime(t) {
  if (!t) return '-'
  return t.replace('T', ' ').slice(0, 19)
}
function iconOf(row) {
  if (row.type === 'DIR') return '📁'
  const name = row.name?.toLowerCase() || ''
  if (/\.(jpg|jpeg|png|gif|webp|bmp|svg)$/.test(name)) return '🖼️'
  if (/\.(mp4|mov|avi|mkv|flv)$/.test(name)) return '🎬'
  if (/\.(mp3|wav|flac|aac)$/.test(name)) return '🎵'
  if (/\.(zip|rar|7z|tar|gz)$/.test(name)) return '📦'
  if (/\.(pdf)$/.test(name)) return '📕'
  if (/\.(doc|docx)$/.test(name)) return '📘'
  if (/\.(xls|xlsx|csv)$/.test(name)) return '📗'
  if (/\.(ppt|pptx)$/.test(name)) return '📙'
  if (/\.(txt|md|log)$/.test(name)) return '📄'
  return '📄'
}

onMounted(reload)
</script>

<style scoped>
.file-center { padding: 24px; height: 100%; overflow-y: auto; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.page-header h2 { margin: 0; font-size: 20px; color: #303133; }
.header-actions { display: flex; align-items: center; gap: 8px; }
.space-tabs { margin-bottom: 8px; }
.space-tabs :deep(.el-tabs__content) { display: none; }
.file-filter-bar { display: flex; flex-wrap: wrap; gap: 10px; margin-bottom: 14px; }
.filter-name { width: 210px; }
.filter-owner { width: 180px; }
.filter-date { width: 280px; }
.breadcrumb-bar { padding: 4px 0 16px; }
.space-tip { margin-top: 6px; font-size: 12px; color: #909399; }
.crumb-link { cursor: pointer; }
.crumb-link:hover { color: #409eff; }
.dir-link { cursor: pointer; color: #409eff; font-weight: 500; }
.dir-link:hover { text-decoration: underline; }
.node-icon { font-size: 20px; }
.text-muted { color: #c0c4cc; }
.upload-target { margin-bottom: 12px; color: #606266; font-size: 13px; }
.share-filename { font-weight: 600; margin-bottom: 16px; padding: 8px; background: #f5f7fa; border-radius: 4px; }
.share-history-title { font-size: 13px; color: #909399; margin-bottom: 8px; }
.share-item { display: flex; align-items: center; gap: 12px; padding: 6px 0; border-bottom: 1px dashed #ebeef5; }
.share-time { flex: 1; color: #909399; font-size: 12px; }
</style>
