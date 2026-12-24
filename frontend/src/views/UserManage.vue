<template>
  <div class="user-manage">
    <div class="page-header">
      <h2>用户与权限</h2>
      <div class="header-actions">
        <span class="register-toggle">
          开放自助注册
          <el-switch v-model="registerEnabled" @change="onToggleRegister" :loading="registerToggling" />
        </span>
        <el-button type="primary" :icon="Refresh" @click="reloadAll" :loading="loading">刷新</el-button>
      </div>
    </div>

    <el-tabs v-model="activeTab" type="border-card" class="manage-tabs">
      <!-- ========== Tab 1：用户管理 ========== -->
      <el-tab-pane label="用户列表" name="users">
        <div class="group-toolbar">
          <el-button type="primary" :icon="Plus" @click="openCreateUser">新建用户</el-button>
          <span class="hint">管理员创建的用户直接生效，可指定角色与分组。</span>
        </div>
        <el-table :data="users" v-loading="loading" stripe style="width: 100%">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="username" label="用户名" width="130">
            <template #default="{ row }"><span class="username-cell">{{ row.username }}</span></template>
          </el-table-column>
          <el-table-column prop="nickname" label="昵称" width="120" />
          <el-table-column label="角色" min-width="160">
            <template #default="{ row }">
              <el-select
                :model-value="row.roleId"
                placeholder="未分配"
                size="small"
                :disabled="row.username === 'admin'"
                @change="(rid) => onChangeUserRole(row, rid)"
                style="width: 100%"
              >
                <el-option v-for="r in roles" :key="r.id" :label="r.name" :value="r.id">
                  <span>{{ r.name }}</span>
                  <el-tag v-if="r.isSuperAdmin" size="small" type="danger" style="margin-left:6px">超管</el-tag>
                  <el-tag v-else-if="r.isSystem" size="small" type="info" style="margin-left:6px">内置</el-tag>
                </el-option>
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="所属分组" width="160">
            <template #default="{ row }">
              <el-select
                :model-value="row.groupId"
                placeholder="未分组"
                clearable
                size="small"
                :disabled="row.isSuperAdmin"
                @change="(g) => onChangeUserGroup(row, g)"
                style="width: 100%"
              >
                <el-option v-for="g in groups" :key="g.id" :label="g.name" :value="g.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="80">
            <template #default="{ row }">
              <el-switch v-model="row.status" :active-value="1" :inactive-value="0"
                :disabled="row.username === 'admin'"
                @change="(v) => toggleStatus(row, v)" />
            </template>
          </el-table-column>
          <el-table-column prop="lastLoginIp" label="最后登录 IP" width="130">
            <template #default="{ row }">{{ row.lastLoginIp || '-' }}</template>
          </el-table-column>
          <el-table-column prop="lastLoginTime" label="最后登录" width="160">
            <template #default="{ row }">{{ formatTime(row.lastLoginTime) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="220" fixed="right">
            <template #default="{ row }">
              <el-button size="small" text type="primary" :icon="Edit" @click="openEdit(row)">编辑</el-button>
              <el-button size="small" text type="warning" :icon="Lock"
                :disabled="row.username === 'admin'" @click="resetPwd(row)">重置密码</el-button>
              <el-button size="small" text type="danger" :icon="Delete"
                :disabled="row.username === 'admin'" @click="delUser(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ========== Tab 2：分组管理 ========== -->
      <el-tab-pane label="分组管理" name="groups">
        <div class="group-toolbar">
          <el-button type="primary" :icon="Plus" @click="openGroupEdit(null)">新建分组</el-button>
          <span class="hint">分组 = 一组权限点的集合。用户加入分组就自动拥有该组所有权限。</span>
        </div>
        <el-table :data="groups" v-loading="loading" stripe style="width: 100%">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="name" label="分组名" width="140" />
          <el-table-column prop="description" label="描述" min-width="180" show-overflow-tooltip />
          <el-table-column label="权限点" min-width="260">
            <template #default="{ row }">
              <el-tag v-for="p in row.permissions" :key="p" size="small" style="margin-right:4px;margin-bottom:4px">
                {{ permLabel(p) }}
              </el-tag>
              <span v-if="!row.permissions || row.permissions.length === 0" class="text-muted">无权限</span>
            </template>
          </el-table-column>
          <el-table-column label="分组管理员" width="160">
            <template #default="{ row }">
              <el-select :model-value="row.adminUserId" placeholder="未设置" clearable size="small"
                @change="(uid) => onSetGroupAdmin(row, uid)" style="width:100%">
                <el-option v-for="u in membersOf(row.id)" :key="u.id"
                  :label="(u.nickname || u.username)" :value="u.id" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column label="成员数" width="80" align="center">
            <template #default="{ row }">{{ memberCount(row.id) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="240" fixed="right">
            <template #default="{ row }">
              <el-button size="small" text type="success" :icon="User" @click="openMembers(row)">成员</el-button>
              <el-button size="small" text type="primary" :icon="Edit" @click="openGroupEdit(row)">编辑</el-button>
              <el-button size="small" text type="danger" :icon="Delete" @click="delGroup(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ========== Tab 3：角色管理 ========== -->
      <el-tab-pane label="角色管理" name="roles">
        <div class="group-toolbar">
          <el-button type="primary" :icon="Plus" @click="openRoleEdit(null)">新建角色</el-button>
          <span class="hint">角色 = 一组权限点的集合，可分配给用户。用户实际权限 = 角色 ∪ 分组。</span>
        </div>
        <el-table :data="roles" v-loading="loading" stripe style="width: 100%">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="code" label="代码" width="160" />
          <el-table-column prop="name" label="名称" width="160">
            <template #default="{ row }">
              <span>{{ row.name }}</span>
              <el-tag v-if="row.isSuperAdmin" size="small" type="danger" effect="dark" style="margin-left:6px">超管</el-tag>
              <el-tag v-else-if="row.isSystem" size="small" type="info" style="margin-left:6px">内置</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="description" label="描述" min-width="180" show-overflow-tooltip />
          <el-table-column label="权限点" min-width="280">
            <template #default="{ row }">
              <span v-if="row.isSuperAdmin" class="text-muted">全部权限</span>
              <template v-else>
                <el-tag v-for="p in row.permissions" :key="p" size="small" style="margin-right:4px;margin-bottom:4px">
                  {{ permLabel(p) }}
                </el-tag>
                <span v-if="!row.permissions || row.permissions.length === 0" class="text-muted">无权限</span>
              </template>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="180" fixed="right">
            <template #default="{ row }">
              <el-button size="small" text type="primary" :icon="Edit" @click="openRoleEdit(row)">编辑</el-button>
              <el-button size="small" text type="danger" :icon="Delete"
                :disabled="row.isSystem" @click="delRole(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- ========== 新建用户对话框 ========== -->
    <el-dialog v-model="createUserVisible" title="新建用户" width="460px">
      <el-form :model="createForm" label-width="90px">
        <el-form-item label="用户名" required>
          <el-input v-model="createForm.username" placeholder="登录账号，唯一" />
        </el-form-item>
        <el-form-item label="初始密码" required>
          <el-input v-model="createForm.password" type="password" show-password placeholder="至少 6 位" />
        </el-form-item>
        <el-form-item label="昵称">
          <el-input v-model="createForm.nickname" placeholder="不填默认同用户名" />
        </el-form-item>
        <el-form-item label="角色">
          <el-select v-model="createForm.roleId" placeholder="默认普通用户" style="width: 100%">
            <el-option v-for="r in roles" :key="r.id" :value="r.id" :label="r.name">
              <span>{{ r.name }}</span>
              <el-tag v-if="r.isSuperAdmin" size="small" type="danger" style="margin-left:6px">超管</el-tag>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="所属分组">
          <el-select v-model="createForm.groupId" placeholder="选择分组" clearable style="width: 100%">
            <el-option v-for="g in groups" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createUserVisible = false">取消</el-button>
        <el-button type="primary" @click="saveCreateUser">创建</el-button>
      </template>
    </el-dialog>

    <!-- ========== 编辑用户对话框 ========== -->
    <el-dialog v-model="editDialogVisible" title="编辑用户" width="420px">
      <el-form :model="editForm" label-width="90px">
        <el-form-item label="用户名"><el-input v-model="editForm.username" disabled /></el-form-item>
        <el-form-item label="昵称"><el-input v-model="editForm.nickname" /></el-form-item>
        <el-form-item label="分组">
          <el-select v-model="editForm.groupId" placeholder="选择分组" clearable style="width: 100%">
            <el-option v-for="g in groups" :key="g.id" :label="g.name" :value="g.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="editForm.status" :active-value="1" :inactive-value="0" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveEdit">保存</el-button>
      </template>
    </el-dialog>

    <!-- ========== 编辑分组对话框 ========== -->
    <el-dialog v-model="groupDialogVisible" :title="groupForm.id ? '编辑分组' : '新建分组'" width="480px">
      <el-form :model="groupForm" label-width="90px">
        <el-form-item label="分组名" required>
          <el-input v-model="groupForm.name" placeholder="如：技术组 / 财务组" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="groupForm.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="权限点">
          <el-checkbox-group v-model="groupForm.permissions">
            <el-checkbox v-for="p in allPermissions" :key="p.value" :label="p.value">
              {{ p.label }}
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="groupDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveGroup">保存</el-button>
      </template>
    </el-dialog>

    <!-- ========== 分组成员管理对话框 ========== -->
    <el-dialog v-model="membersVisible" :title="`分组成员 - ${currentGroup?.name}`" width="680px">
      <div class="members-toolbar">
        <el-select v-model="memberToAdd" filterable placeholder="选择要添加的用户" style="flex:1">
          <el-option v-for="u in usersNotInGroup" :key="u.id"
            :label="(u.nickname || u.username) + ' (' + u.username + ')'" :value="u.id" />
        </el-select>
        <el-button type="primary" :icon="Plus" :disabled="!memberToAdd" @click="doAddMember">添加</el-button>
      </div>
      <el-table :data="currentGroupMembers" stripe max-height="400">
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="username" label="用户名" width="140" />
        <el-table-column prop="nickname" label="昵称" width="140" />
        <el-table-column label="角色" width="140">
          <template #default="{ row }">
            <el-tag v-if="row.isSuperAdmin" type="danger" size="small">超管</el-tag>
            <el-tag v-else size="small">{{ row.roleName || '未分配' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="标识" width="140">
          <template #default="{ row }">
            <el-tag v-if="currentGroup?.adminUserId === row.id" type="warning" size="small">分组管理员</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button size="small" text type="danger" @click="doRemoveMember(row)">移出</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- ========== 编辑角色对话框 ========== -->
    <el-dialog v-model="roleDialogVisible" :title="roleForm.id ? '编辑角色' : '新建角色'" width="480px">
      <el-form :model="roleForm" label-width="90px">
        <el-form-item label="角色代码" required>
          <el-input v-model="roleForm.code" :disabled="!!roleForm.id"
            placeholder="如 FINANCE_STAFF（大写下划线）" />
        </el-form-item>
        <el-form-item label="角色名" required>
          <el-input v-model="roleForm.name" :disabled="roleForm.isSystem" placeholder="如：财务人员" />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="roleForm.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="权限点" v-if="!roleForm.isSuperAdmin">
          <el-checkbox-group v-model="roleForm.permissions">
            <el-checkbox v-for="p in allPermissions" :key="p.value" :label="p.value">
              {{ p.label }}
            </el-checkbox>
          </el-checkbox-group>
        </el-form-item>
        <el-form-item v-else>
          <span class="text-muted">超级管理员自动拥有全部权限，无需配置</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="roleDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveRole">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh, Edit, Lock, Delete, Plus, User } from '@element-plus/icons-vue'
import {
  listUsers, updateUser, updateUserStatus, resetUserPassword, deleteUser, setUserGroup, setUserRole,
  listGroups, createGroup, updateGroup, deleteGroup, listPermissions, setGroupAdmin,
  listGroupMembers, addGroupMember, removeGroupMember,
  listRoles, createRole, updateRole, deleteRole,
  createUser, setRegisterEnabled, getSystemConfig
} from '../api'
import { PERM_LABEL } from '../utils/permission'

const loading = ref(false)
const activeTab = ref('users')
const users = ref([])
const groups = ref([])
const roles = ref([])
const allPermissions = ref([])

const editDialogVisible = ref(false)
const editForm = ref({ id: null, username: '', nickname: '', status: 1, groupId: null })

const groupDialogVisible = ref(false)
const groupForm = ref({ id: null, name: '', description: '', permissions: [] })

const roleDialogVisible = ref(false)
const roleForm = ref({ id: null, code: '', name: '', description: '', permissions: [], isSystem: false, isSuperAdmin: false })

// 注册开关
const registerEnabled = ref(true)
const registerToggling = ref(false)

// 新建用户
const createUserVisible = ref(false)
const createForm = ref({ username: '', password: '', nickname: '', groupId: null, roleId: null })

// 分组成员
const membersVisible = ref(false)
const currentGroup = ref(null)
const currentGroupMembers = ref([])
const memberToAdd = ref(null)

function permLabel(p) { return PERM_LABEL[p] || p }
function memberCount(groupId) { return users.value.filter(u => u.groupId === groupId).length }
function membersOf(groupId) { return users.value.filter(u => u.groupId === groupId) }

// 不在当前分组的用户（用于"添加成员"下拉）
const usersNotInGroup = computed(() => {
  if (!currentGroup.value) return []
  return users.value.filter(u => u.groupId !== currentGroup.value.id)
})

async function loadUsers() {
  const res = await listUsers()
  users.value = res.data || []
}
async function loadGroups() {
  const res = await listGroups()
  groups.value = res.data || []
}
async function loadRoles() {
  const res = await listRoles()
  roles.value = res.data || []
}
async function loadPermissions() {
  const res = await listPermissions()
  allPermissions.value = res.data || []
}
async function loadSystemConfig() {
  try {
    const res = await getSystemConfig()
    registerEnabled.value = res?.data?.registerEnabled !== false
  } catch (e) { /* 忽略 */ }
}

async function reloadAll() {
  loading.value = true
  try {
    await Promise.all([loadUsers(), loadGroups(), loadRoles(), loadPermissions(), loadSystemConfig()])
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '加载失败')
  } finally {
    loading.value = false
  }
}

// ========== 用户分组 & 角色 ==========

async function onChangeUserGroup(row, groupId) {
  try {
    const res = await setUserGroup(row.id, groupId ?? null)
    if (res.code === 0) {
      ElMessage.success(`已设置 ${row.username} 的分组`)
      await loadUsers()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '设置失败')
    await loadUsers()
  }
}

async function onChangeUserRole(row, roleId) {
  try {
    const res = await setUserRole(row.id, roleId)
    if (res.code === 0) {
      ElMessage.success(`已设置 ${row.username} 的角色`)
      await loadUsers()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '设置失败')
    await loadUsers()
  }
}

async function toggleStatus(row, status) {
  try {
    const res = await updateUserStatus(row.id, status)
    if (res.code === 0) ElMessage.success(status === 1 ? '已启用' : '已禁用')
    else ElMessage.error(res.msg)
  } catch (e) {
    row.status = row.status === 1 ? 0 : 1
  }
}

function openEdit(row) {
  editForm.value = { ...row }
  editDialogVisible.value = true
}

async function saveEdit() {
  try {
    const res = await updateUser(editForm.value.id, editForm.value.nickname, editForm.value.status)
    if (res.code === 0) {
      await setUserGroup(editForm.value.id, editForm.value.groupId ?? null)
      ElMessage.success('已保存')
      editDialogVisible.value = false
      await loadUsers()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

async function resetPwd(row) {
  try {
    const { value } = await ElMessageBox.prompt(`给 ${row.username} 重置密码`, '重置密码', {
      confirmButtonText: '确定', cancelButtonText: '取消',
      inputType: 'password',
      inputPattern: /^.{6,}$/,
      inputErrorMessage: '密码至少 6 位'
    })
    const res = await resetUserPassword(row.id, value)
    if (res.code === 0) ElMessage.success('密码已重置')
    else ElMessage.error(res.msg)
  } catch (e) { /* cancel */ }
}

async function delUser(row) {
  try {
    await ElMessageBox.confirm(`确定删除用户 ${row.username} 吗？`, '危险操作', { type: 'warning' })
    const res = await deleteUser(row.id)
    if (res.code === 0) {
      ElMessage.success('已删除')
      await loadUsers()
    } else ElMessage.error(res.msg)
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.msg || '删除失败')
  }
}

// ========== 新建用户 ==========

function openCreateUser() {
  createForm.value = { username: '', password: '', nickname: '', groupId: null, roleId: null }
  createUserVisible.value = true
}

async function saveCreateUser() {
  if (!createForm.value.username?.trim()) {
    ElMessage.warning('用户名不能为空')
    return
  }
  if (!createForm.value.password || createForm.value.password.length < 6) {
    ElMessage.warning('密码至少 6 位')
    return
  }
  try {
    const res = await createUser(createForm.value)
    if (res.code === 0) {
      ElMessage.success(`已创建用户 ${createForm.value.username}`)
      createUserVisible.value = false
      await loadUsers()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '创建失败')
  }
}

// ========== 注册开关 ==========

async function onToggleRegister(val) {
  registerToggling.value = true
  try {
    const res = await setRegisterEnabled(val)
    if (res.code === 0) {
      ElMessage.success(val ? '已开放自助注册' : '已关闭自助注册')
    } else {
      ElMessage.error(res.msg)
      registerEnabled.value = !val
    }
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '设置失败')
    registerEnabled.value = !val
  } finally {
    registerToggling.value = false
  }
}

// ========== 分组 CRUD ==========

function openGroupEdit(row) {
  if (row) {
    groupForm.value = { id: row.id, name: row.name, description: row.description, permissions: [...(row.permissions || [])] }
  } else {
    groupForm.value = { id: null, name: '', description: '', permissions: [] }
  }
  groupDialogVisible.value = true
}

async function saveGroup() {
  if (!groupForm.value.name?.trim()) {
    ElMessage.warning('分组名不能为空')
    return
  }
  try {
    const payload = { name: groupForm.value.name, description: groupForm.value.description, permissions: groupForm.value.permissions }
    const res = groupForm.value.id
      ? await updateGroup(groupForm.value.id, payload)
      : await createGroup(payload)
    if (res.code === 0) {
      ElMessage.success('已保存')
      groupDialogVisible.value = false
      await loadGroups()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

async function delGroup(row) {
  const cnt = memberCount(row.id)
  try {
    await ElMessageBox.confirm(
      `确定删除分组 "${row.name}" 吗？${cnt > 0 ? `（${cnt} 个用户会被移到"未分组"）` : ''}`,
      '危险操作', { type: 'warning' }
    )
    const res = await deleteGroup(row.id)
    if (res.code === 0) {
      ElMessage.success('已删除')
      await reloadAll()
    } else ElMessage.error(res.msg)
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.msg || '删除失败')
  }
}

// ========== 分组管理员 ==========

async function onSetGroupAdmin(row, adminUserId) {
  try {
    const res = await setGroupAdmin(row.id, adminUserId ?? null)
    if (res.code === 0) {
      ElMessage.success(adminUserId ? '已设置分组管理员' : '已取消分组管理员')
      await loadGroups()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '设置失败')
    await loadGroups()
  }
}

// ========== 分组成员 ==========

async function openMembers(row) {
  currentGroup.value = row
  memberToAdd.value = null
  currentGroupMembers.value = []
  membersVisible.value = true
  await loadGroupMembers()
}

async function loadGroupMembers() {
  if (!currentGroup.value) return
  try {
    const res = await listGroupMembers(currentGroup.value.id)
    currentGroupMembers.value = res.data || []
  } catch (e) { ElMessage.error('加载成员失败') }
}

async function doAddMember() {
  if (!memberToAdd.value) return
  try {
    const res = await addGroupMember(currentGroup.value.id, memberToAdd.value)
    if (res.code === 0) {
      ElMessage.success('已添加')
      memberToAdd.value = null
      await Promise.all([loadGroupMembers(), loadUsers()])
    } else ElMessage.error(res.msg)
  } catch (e) { ElMessage.error(e?.response?.data?.msg || '添加失败') }
}

async function doRemoveMember(row) {
  try {
    await ElMessageBox.confirm(`确定把 ${row.username} 从本组移出吗？（变为未分组）`, '提示', { type: 'warning' })
    const res = await removeGroupMember(currentGroup.value.id, row.id)
    if (res.code === 0) {
      ElMessage.success('已移出')
      await Promise.all([loadGroupMembers(), loadUsers()])
    } else ElMessage.error(res.msg)
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.msg || '移出失败')
  }
}

// ========== 角色 CRUD ==========

function openRoleEdit(row) {
  if (row) {
    roleForm.value = {
      id: row.id, code: row.code, name: row.name,
      description: row.description, permissions: [...(row.permissions || [])],
      isSystem: row.isSystem, isSuperAdmin: row.isSuperAdmin
    }
  } else {
    roleForm.value = { id: null, code: '', name: '', description: '', permissions: [], isSystem: false, isSuperAdmin: false }
  }
  roleDialogVisible.value = true
}

async function saveRole() {
  if (!roleForm.value.code?.trim()) { ElMessage.warning('角色代码不能为空'); return }
  if (!roleForm.value.name?.trim()) { ElMessage.warning('角色名不能为空'); return }
  try {
    const payload = {
      code: roleForm.value.code,
      name: roleForm.value.name,
      description: roleForm.value.description,
      permissions: roleForm.value.permissions
    }
    const res = roleForm.value.id
      ? await updateRole(roleForm.value.id, payload)
      : await createRole(payload)
    if (res.code === 0) {
      ElMessage.success('已保存')
      roleDialogVisible.value = false
      await loadRoles()
    } else ElMessage.error(res.msg)
  } catch (e) {
    ElMessage.error(e?.response?.data?.msg || '保存失败')
  }
}

async function delRole(row) {
  try {
    await ElMessageBox.confirm(`确定删除角色 "${row.name}" 吗？`, '危险操作', { type: 'warning' })
    const res = await deleteRole(row.id)
    if (res.code === 0) {
      ElMessage.success('已删除')
      await loadRoles()
    } else ElMessage.error(res.msg)
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e?.response?.data?.msg || '删除失败')
  }
}

function formatTime(t) {
  if (!t) return '-'
  return t.replace('T', ' ').slice(0, 19)
}

onMounted(reloadAll)
</script>

<style scoped>
.user-manage { padding: 24px; height: 100%; overflow-y: auto; }
.page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; }
.page-header h2 { margin: 0; font-size: 20px; color: #303133; }
.header-actions { display: flex; align-items: center; gap: 16px; }
.register-toggle { display: flex; align-items: center; gap: 8px; font-size: 14px; color: #606266; }
.manage-tabs { border-radius: 8px; }
.username-cell { font-weight: 600; color: #409eff; }
.group-toolbar { display: flex; align-items: center; gap: 12px; margin-bottom: 16px; }
.hint { font-size: 13px; color: #909399; }
.text-muted { color: #c0c4cc; }
.members-toolbar { display: flex; gap: 8px; margin-bottom: 16px; }
</style>
