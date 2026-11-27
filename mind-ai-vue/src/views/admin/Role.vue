<template>
  <div class="role-container">
    <div class="page-header">
      <div class="header-left">
        <h2>角色管理</h2>
        <p class="subtitle">管理系统角色及其权限配置</p>
      </div>
      <div class="header-right">
        <el-button type="primary" :icon="Plus" @click="handleAdd">
          <el-icon><Plus /></el-icon>
          添加角色
        </el-button>
      </div>
    </div>

    <el-card class="card-shadow" v-loading="loading">
      <div class="table-toolbar">
        <div class="toolbar-left">
          <el-input
            v-model="searchText"
            placeholder="搜索角色名称或编码"
            :prefix-icon="Search"
            style="width: 300px"
            @input="handleSearch"
          />
        </div>
        <div class="toolbar-right">
          <el-button :icon="Refresh" @click="fetchData">刷新</el-button>
        </div>
      </div>

      <el-table
        :data="filteredRoleList"
        style="width: 100%"
        stripe
        border
        highlight-current-row
        @current-change="handleCurrentChange"
      >
        <el-table-column prop="id" label="ID" width="80" align="center" />
        <el-table-column prop="roleCode" label="角色编码" min-width="150" align="center">
          <template #default="{ row }">
            <el-tag type="info" size="small">{{ row.roleCode }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="roleName" label="角色名称" min-width="150" />
        <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">
              <el-icon><CircleCheckFilled v-if="row.status === 1" /><CircleCloseFilled v-else /></el-icon>
              {{ row.status === 1 ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" align="center">
          <template #default="{ row }">
            <span class="time-text">{{ formatDate(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" align="center">
          <template #default="{ row }">
            <el-button type="primary" link :icon="Edit" @click="handleEdit(row)">
              编辑
            </el-button>
            <el-button type="danger" link :icon="Delete" @click="handleDelete(row)">
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑角色' : '添加角色'"
      width="600px"
      :close-on-click-modal="false"
      @close="resetForm"
    >
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="120px">
        <el-form-item label="角色编码" prop="roleCode">
          <el-input
            v-model="formData.roleCode"
            placeholder="请输入角色编码（如：ADMIN、USER）"
            :disabled="isEdit"
            maxlength="50"
          />
        </el-form-item>
        <el-form-item label="角色名称" prop="roleName">
          <el-input
            v-model="formData.roleName"
            placeholder="请输入角色名称"
            maxlength="100"
          />
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input
            v-model="formData.description"
            type="textarea"
            :rows="4"
            placeholder="请输入角色描述"
            maxlength="500"
          />
        </el-form-item>
        <el-form-item label="状态" prop="status">
          <el-radio-group v-model="formData.status">
            <el-radio :label="1">
              <el-icon><CircleCheckFilled /></el-icon>
              启用
            </el-radio>
            <el-radio :label="0">
              <el-icon><CircleCloseFilled /></el-icon>
              停用
            </el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="submitLoading" @click="handleSubmit">
          确定
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { Plus, Edit, Delete, Refresh, Search, CircleCheckFilled, CircleCloseFilled } from '@element-plus/icons-vue'
import { listRoles, addRole, updateRole, deleteRole } from '@/api/role'
import type { RoleVO, RoleDTO } from '@/types'

const loading = ref(false)
const submitLoading = ref(false)
const dialogVisible = ref(false)
const isEdit = ref(false)
const formRef = ref<FormInstance>()
const searchText = ref('')
const currentRow = ref<RoleVO | null>(null)
const roleList = ref<RoleVO[]>([])
const formData = reactive<RoleDTO>({
  id: undefined,
  roleCode: '',
  roleName: '',
  description: '',
  status: 1
})

const formRules: FormRules = {
  roleCode: [
    { required: true, message: '请输入角色编码', trigger: 'blur' },
    { min: 2, max: 50, message: '角色编码长度在 2 到 50 个字符', trigger: 'blur' }
  ],
  roleName: [
    { required: true, message: '请输入角色名称', trigger: 'blur' },
    { min: 2, max: 100, message: '角色名称长度在 2 到 100 个字符', trigger: 'blur' }
  ],
  description: [
    { max: 500, message: '描述长度不能超过 500 个字符', trigger: 'blur' }
  ]
}

const filteredRoleList = computed(() => {
  if (!searchText.value) return roleList.value
  const search = searchText.value.toLowerCase()
  return roleList.value.filter(role =>
    role.roleName?.toLowerCase().includes(search) ||
    role.roleCode?.toLowerCase().includes(search)
  )
})

const formatDate = (dateStr: string) => {
  if (!dateStr) return '-'
  return new Date(dateStr).toLocaleString('zh-CN')
}

const fetchData = async () => {
  loading.value = true
  try {
    roleList.value = await listRoles()
  } catch (error) {
    console.error('获取角色列表失败:', error)
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  // 搜索逻辑在 computed 中处理
}

const handleCurrentChange = (row: RoleVO) => {
  currentRow.value = row
}

const handleAdd = () => {
  isEdit.value = false
  resetForm()
  dialogVisible.value = true
}

const handleEdit = (row: RoleVO) => {
  isEdit.value = true
  formData.id = row.id
  formData.roleCode = row.roleCode
  formData.roleName = row.roleName
  formData.description = row.description
  formData.status = row.status
  dialogVisible.value = true
}

const handleDelete = async (row: RoleVO) => {
  try {
    await ElMessageBox.confirm(
      `确定要删除角色 "${row.roleName}" 吗？删除后不可恢复。`,
      '删除确认',
      {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
    
    await deleteRole(row.id)
    ElMessage.success('删除成功')
    fetchData()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') {
      console.error('删除角色失败:', error)
      // 错误提示由 request 拦截器统一处理
    }
  }
}

const handleSubmit = async () => {
  if (!formRef.value) return
  await formRef.value.validate(async (valid) => {
    if (valid) {
      submitLoading.value = true
      try {
        if (isEdit.value && formData.id) {
          await updateRole(formData)
          ElMessage.success('更新成功')
        } else {
          await addRole(formData)
          ElMessage.success('添加成功')
        }
        dialogVisible.value = false
        fetchData()
      } catch (error) {
        console.error('提交失败:', error)
        // 错误提示由 request 拦截器统一处理
      } finally {
        submitLoading.value = false
      }
    }
  })
}

const resetForm = () => {
  formData.id = undefined
  formData.roleCode = ''
  formData.roleName = ''
  formData.description = ''
  formData.status = 1
  formRef.value?.resetFields()
}

onMounted(() => {
  fetchData()
})
</script>

<style scoped lang="scss">
.role-container {
  padding: 20px;
  background-color: #f5f7fa;
  min-height: calc(100vh - 100px);

  .page-header {
    display: flex;
    justify-content: space-between;
    align-items: center;
    margin-bottom: 20px;
    padding: 0 10px;

    .header-left {
      h2 {
        margin: 0;
        color: #303133;
        font-size: 24px;
      }

      .subtitle {
        margin: 5px 0 0 0;
        color: #909399;
        font-size: 14px;
      }
    }

    .header-right {
      .el-button {
        display: flex;
        align-items: center;
        gap: 5px;
      }
    }
  }

  .card-shadow {
    border: none;
    box-shadow: 0 2px 12px 0 rgba(0, 0, 0, 0.1);
    
    .table-toolbar {
      display: flex;
      justify-content: space-between;
      align-items: center;
      margin-bottom: 16px;

      .toolbar-left {
        .el-input {
          border-radius: 20px;
        }
      }

      .toolbar-right {
        .el-button {
          border-radius: 20px;
        }
      }
    }

    .time-text {
      color: #606266;
      font-size: 12px;
    }
  }
}

// 响应式设计
@media (max-width: 768px) {
  .role-container {
    padding: 10px;

    .page-header {
      flex-direction: column;
      gap: 10px;
      align-items: flex-start;

      .header-right {
        width: 100%;
        
        .el-button {
          width: 100%;
        }
      }
    }

    .card-shadow {
      .table-toolbar {
        flex-direction: column;
        gap: 10px;

        .toolbar-left {
          width: 100%;
          
          .el-input {
            width: 100%;
          }
        }
      }
    }
  }
}
</style>