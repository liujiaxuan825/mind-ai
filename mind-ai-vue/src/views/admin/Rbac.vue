<template>
  <div class="rbac-container">
    <div class="page-header">
      <div class="header-left">
        <h2>RBAC管理</h2>
        <p class="subtitle">管理用户角色权限分配</p>
      </div>
      <div class="header-right">
        <el-button type="primary" :icon="Refresh" @click="refreshData">刷新数据</el-button>
      </div>
    </div>

    <el-row :gutter="20">
      <!-- 用户选择 -->
      <el-col :span="8">
        <el-card class="card-shadow" v-loading="loading">
          <template #header>
            <div class="card-header">
              <span>用户列表</span>
              <el-input
                v-model="searchUser"
                placeholder="搜索用户"
                :prefix-icon="Search"
                style="width: 200px"
                @input="filterUsers"
              />
            </div>
          </template>
          <div class="user-list">
            <div
              v-for="user in filteredUsers"
              :key="user.id"
              :class="['user-item', { active: selectedUser?.id === user.id }]"
              @click="selectUser(user)"
            >
              <el-avatar :size="32" :src="user.avatar">
                {{ user.nickname?.charAt(0) }}
              </el-avatar>
              <div class="user-info">
                <div class="user-name">{{ user.nickname }}</div>
                <div class="user-id">ID: {{ user.id }}</div>
              </div>
              <el-icon v-if="selectedUser?.id === user.id" class="check-icon">
                <Check />
              </el-icon>
            </div>
          </div>
        </el-card>
      </el-col>

      <!-- 角色分配 -->
      <el-col :span="8">
        <el-card class="card-shadow" v-loading="loadingRoles">
          <template #header>
            <div class="card-header">
              <span>用户角色</span>
              <span class="role-count">{{ selectedUserRoles.length }} / {{ roleList.length }}</span>
            </div>
          </template>
          <div v-if="selectedUser" class="role-assignment">
            <div
              v-for="role in roleList"
              :key="role.id"
              :class="['role-item', { active: selectedUserRoles.some(r => r.id === role.id) }]"
              @click="handleRoleClick(role)"
            >
              <div class="role-info">
                <div class="role-name">{{ role.roleName }}</div>
                <div class="role-code">{{ role.roleCode }}</div>
              </div>
              <el-icon v-if="selectedUserRoles.some(r => r.id === role.id)" class="check-icon">
                <Check />
              </el-icon>
            </div>
          </div>
          <div v-else class="no-selection">
            <el-empty description="请先选择用户" />
          </div>
          <div v-if="selectedUser" class="action-buttons">
            <el-button
              type="primary"
              :icon="Check"
              :disabled="!hasRoleChanges"
              @click="assignRolesToUser"
            >
              保存角色分配
            </el-button>
            <el-button @click="cancelRoleAssignment">取消</el-button>
          </div>
        </el-card>
      </el-col>

      <!-- 权限分配 -->
      <el-col :span="8">
        <el-card class="card-shadow" v-loading="loadingPermissions">
          <template #header>
            <div class="card-header">
              <span>角色权限</span>
              <span class="permission-count">{{ selectedRolePermissions.length }} / {{ permissionList.length }}</span>
            </div>
          </template>
          <div v-if="selectedRole" class="permission-assignment">
            <div
              v-for="permission in permissionList"
              :key="permission.id"
              :class="['permission-item', { active: selectedRolePermissions.some(p => p.id === permission.id) }]"
              @click="togglePermission(permission)"
            >
              <div class="permission-info">
                <div class="permission-name">{{ permission.permName }}</div>
                <div class="permission-code">{{ permission.permCode }}</div>
              </div>
              <el-icon v-if="selectedRolePermissions.some(p => p.id === permission.id)" class="check-icon">
                <Check />
              </el-icon>
            </div>
          </div>
          <div v-else class="no-selection">
            <el-empty description="请先选择角色" />
          </div>
          <div v-if="selectedRole" class="action-buttons">
            <el-button
              type="primary"
              :icon="Check"
              :disabled="!hasPermissionChanges"
              @click="assignPermissionsToRole"
            >
              保存权限分配
            </el-button>
            <el-button @click="cancelPermissionAssignment">取消</el-button>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 用户详情弹窗 -->
    <el-dialog
      v-model="userDetailVisible"
      title="用户详情"
      width="600px"
    >
      <div v-if="selectedUser" class="user-detail">
        <div class="detail-item">
          <span class="label">用户ID：</span>
          <span class="value">{{ selectedUser.id }}</span>
        </div>
        <div class="detail-item">
          <span class="label">用户名：</span>
          <span class="value">{{ selectedUser.nickname }}</span>
        </div>
        <div class="detail-item">
          <span class="label">邮箱：</span>
          <span class="value">{{ selectedUser.email }}</span>
        </div>
        <div class="detail-item">
          <span class="label">手机号：</span>
          <span class="value">{{ selectedUser.phone }}</span>
        </div>
        <div class="detail-item">
          <span class="label">用户角色：</span>
          <div class="role-tags">
            <el-tag
              v-for="role in selectedUserRoles"
              :key="role.id"
              type="primary"
              size="small"
            >
              {{ role.roleName }}
            </el-tag>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import {
  Refresh,
  Search,
  Check
} from '@element-plus/icons-vue'
import {
  listUsers
} from '@/api/user'
import {
  listRoles,
  listPermissions,
  assignRoles,
  assignPermissions,
  listRolesByUserId,
  listPermissionsByRoleId
} from '@/api/rbac'
import type { UserVO, RoleVO, PermissionVO } from '@/types'

// 数据列表
const userList = ref<UserVO[]>([])
const roleList = ref<RoleVO[]>([])
const permissionList = ref<PermissionVO[]>([])
const selectedUser = ref<UserVO | null>(null)
const selectedRole = ref<RoleVO | null>(null)
const selectedUserRoles = ref<RoleVO[]>([])
const selectedRolePermissions = ref<PermissionVO[]>([])

// 搜索
const searchUser = ref('')

// 加载状态
const loading = ref(false)
const loadingRoles = ref(false)
const loadingPermissions = ref(false)

// 弹窗
const userDetailVisible = ref(false)

// 计算属性
const filteredUsers = computed(() => {
  if (!searchUser.value) return userList.value
  return userList.value.filter(user =>
    user.nickname?.toLowerCase().includes(searchUser.value.toLowerCase()) ||
    user.email?.toLowerCase().includes(searchUser.value.toLowerCase())
  )
})

const hasRoleChanges = computed(() => {
  if (!selectedUser.value) return false
  const currentRoleIds = selectedUserRoles.value.map(r => r.id)
  const allRoleIds = roleList.value.map(r => r.id)
  return currentRoleIds.length !== allRoleIds.length || currentRoleIds.length === 0
})

const hasPermissionChanges = computed(() => {
  if (!selectedRole.value) return false
  const currentPermissionIds = selectedRolePermissions.value.map(p => p.id)
  const allPermissionIds = permissionList.value.map(p => p.id)
  return currentPermissionIds.length !== allPermissionIds.length || currentPermissionIds.length === 0
})

// 方法
const loadData = async () => {
  try {
    loading.value = true
    const [users, roles, permissions] = await Promise.all([
      listUsers(),
      listRoles(),
      listPermissions()
    ])
    userList.value = users
    roleList.value = roles
    permissionList.value = permissions
  } catch (error) {
    console.error('加载 RBAC 数据失败:', error)
  } finally {
    loading.value = false
  }
}

const refreshData = () => {
  loadData()
  selectedUser.value = null
  selectedRole.value = null
  selectedUserRoles.value = []
  selectedRolePermissions.value = []
}

const selectUser = async (user: UserVO) => {
  selectedUser.value = user
  selectedRole.value = null
  selectedRolePermissions.value = []
  
  try {
    loadingRoles.value = true
    const roles = await listRolesByUserId(user.id)
    selectedUserRoles.value = roles
  } catch (error) {
    console.error('获取用户角色失败:', error)
  } finally {
    loadingRoles.value = false
  }
}

const selectRole = async (role: RoleVO) => {
  selectedRole.value = role
  
  try {
    loadingPermissions.value = true
    const permissions = await listPermissionsByRoleId(role.id)
    selectedRolePermissions.value = permissions
  } catch (error) {
    console.error('获取角色权限失败:', error)
  } finally {
    loadingPermissions.value = false
  }
}

const toggleRole = (role: RoleVO) => {
  const index = selectedUserRoles.value.findIndex(r => r.id === role.id)
  if (index > -1) {
    selectedUserRoles.value.splice(index, 1)
  } else {
    selectedUserRoles.value.push(role)
  }
}

const handleRoleClick = (role: RoleVO) => {
  toggleRole(role)
  selectRole(role)
}

const togglePermission = (permission: PermissionVO) => {
  const index = selectedRolePermissions.value.findIndex(p => p.id === permission.id)
  if (index > -1) {
    selectedRolePermissions.value.splice(index, 1)
  } else {
    selectedRolePermissions.value.push(permission)
  }
}

const assignRolesToUser = async () => {
  if (!selectedUser.value) return
  
  try {
    await assignRoles({
      userId: selectedUser.value.id,
      roleIds: selectedUserRoles.value.map(r => r.id)
    })
    ElMessage.success('角色分配成功')
    cancelRoleAssignment()
  } catch (error) {
    console.error('角色分配失败:', error)
  }
}

const assignPermissionsToRole = async () => {
  if (!selectedRole.value) return
  
  try {
    await assignPermissions({
      roleId: selectedRole.value.id,
      permissionIds: selectedRolePermissions.value.map(p => p.id)
    })
    ElMessage.success('权限分配成功')
    cancelPermissionAssignment()
  } catch (error) {
    console.error('权限分配失败:', error)
  }
}

const cancelRoleAssignment = () => {
  selectedUser.value = null
  selectedRole.value = null
  selectedUserRoles.value = []
  selectedRolePermissions.value = []
}

const cancelPermissionAssignment = () => {
  selectedRole.value = null
  selectedRolePermissions.value = []
}

const filterUsers = () => {
  // 搜索逻辑在 computed 中处理
}

// 初始化
onMounted(() => {
  loadData()
})
</script>

<style scoped>
.rbac-container {
  padding: 20px;
  background-color: #f5f7fa;
  min-height: calc(100vh - 100px);
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding: 0 10px;
}

.page-header h2 {
  margin: 0;
  color: #303133;
  font-size: 24px;
}

.subtitle {
  margin: 5px 0 0 0;
  color: #909399;
  font-size: 14px;
}

.card-shadow {
  border: none;
  box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.1);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.role-count, .permission-count {
  font-size: 12px;
  color: #909399;
}

.user-list {
  max-height: 400px;
  overflow-y: auto;
}

.user-item {
  display: flex;
  align-items: center;
  padding: 12px;
  margin-bottom: 8px;
  background: #fff;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.3s ease;
  border: 1px solid #e4e7ed;
}

.user-item:hover {
  background: #f5f7fa;
  border-color: #409eff;
}

.user-item.active {
  background: #ecf5ff;
  border-color: #409eff;
}

.user-info {
  flex: 1;
  margin-left: 12px;
}

.user-name {
  font-weight: 500;
  color: #303133;
}

.user-id {
  font-size: 12px;
  color: #909399;
}

.check-icon {
  color: #409eff;
  font-size: 16px;
}

.role-item, .permission-item {
  display: flex;
  align-items: center;
  padding: 12px;
  margin-bottom: 8px;
  background: #fff;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.3s ease;
  border: 1px solid #e4e7ed;
}

.role-item:hover, .permission-item:hover {
  background: #f5f7fa;
  border-color: #409eff;
}

.role-item.active, .permission-item.active {
  background: #ecf5ff;
  border-color: #409eff;
}

.role-info, .permission-info {
  flex: 1;
}

.role-name, .permission-name {
  font-weight: 500;
  color: #303133;
  margin-bottom: 4px;
}

.role-code, .permission-code {
  font-size: 12px;
  color: #909399;
  font-family: monospace;
}

.no-selection {
  text-align: center;
  padding: 40px 0;
}

.action-buttons {
  display: flex;
  gap: 10px;
  margin-top: 16px;
}

.user-detail {
  padding: 20px 0;
}

.detail-item {
  display: flex;
  margin-bottom: 16px;
}

.label {
  font-weight: 500;
  color: #606266;
  width: 100px;
  flex-shrink: 0;
}

.value {
  color: #303133;
  flex: 1;
}

.role-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

/* 响应式设计 */
@media (max-width: 1200px) {
  .el-row {
    flex-direction: column;
  }
  
  .el-col {
    width: 100%;
    margin-bottom: 20px;
  }
}

/* 滚动条样式 */
.user-list::-webkit-scrollbar,
.role-assignment::-webkit-scrollbar,
.permission-assignment::-webkit-scrollbar {
  width: 6px;
}

.user-list::-webkit-scrollbar-track,
.role-assignment::-webkit-scrollbar-track,
.permission-assignment::-webkit-scrollbar-track {
  background: #f1f1f1;
  border-radius: 3px;
}

.user-list::-webkit-scrollbar-thumb,
.role-assignment::-webkit-scrollbar-thumb,
.permission-assignment::-webkit-scrollbar-thumb {
  background: #c1c1c1;
  border-radius: 3px;
}

.user-list::-webkit-scrollbar-thumb:hover,
.role-assignment::-webkit-scrollbar-thumb:hover,
.permission-assignment::-webkit-scrollbar-thumb:hover {
  background: #a8a8a8;
}
</style>