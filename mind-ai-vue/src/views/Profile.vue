<template>
  <div class="profile-page">
    <section class="profile-hero">
      <div class="hero-identity">
        <div class="avatar-wrap" v-loading="avatarLoading">
          <el-upload
            class="avatar-uploader"
            :show-file-list="false"
            :before-upload="beforeAvatarUpload"
            :http-request="handleAvatarUpload"
            :disabled="avatarLoading"
            accept="image/*"
          >
            <div class="avatar-trigger">
              <el-avatar :size="86" :src="userInfo.avatar" class="hero-avatar">
                {{ userInfo.nickname?.charAt(0) || userInfo.username?.charAt(0) }}
              </el-avatar>
              <span class="avatar-overlay">
                <el-icon><Camera /></el-icon>
                <small>更换头像</small>
              </span>
            </div>
          </el-upload>
          <span class="avatar-status" :class="{ off: userInfo.status !== 'ENABLE' }"></span>
        </div>

        <div class="identity-copy">
          <span class="eyebrow">Your identity</span>
          <h1 class="display-title">{{ userInfo.nickname || userInfo.username || '未命名用户' }}<span class="accent">.</span></h1>
          <div class="identity-meta">
            <span class="mono">@{{ userInfo.username }}</span>
            <span class="meta-dot"></span>
            <span class="status-pill" :class="{ off: userInfo.status !== 'ENABLE' }">
              {{ userInfo.status === 'ENABLE' ? '账户正常' : userInfo.status }}
            </span>
          </div>
        </div>
      </div>

      <div class="hero-controls">
        <el-upload
          class="avatar-button-upload"
          :show-file-list="false"
          :before-upload="beforeAvatarUpload"
          :http-request="handleAvatarUpload"
          :disabled="avatarLoading"
          accept="image/*"
        >
          <button class="avatar-button" :disabled="avatarLoading">
            <el-icon><Camera /></el-icon>
            {{ avatarLoading ? '上传中…' : '更换头像' }}
          </button>
        </el-upload>

        <button class="refresh-btn" @click="refreshUserInfo">
          <el-icon><Refresh /></el-icon>
          刷新资料
        </button>
      </div>
    </section>

    <div class="profile-stats">
      <div class="stat-cell">
        <strong>{{ userRoles.length }}</strong>
        <span>角色</span>
      </div>
      <div class="stat-cell">
        <strong>{{ userPermissions.length }}</strong>
        <span>权限</span>
      </div>
      <div class="stat-cell wide">
        <strong>{{ formatDate(userInfo.createTime) }}</strong>
        <span>加入时间</span>
      </div>
    </div>

    <el-skeleton v-if="loading" :rows="6" animated class="profile-skeleton" />

    <div v-else class="profile-grid">
      <section class="info-panel">
        <div class="panel-head">
          <span class="panel-index">01</span>
          <div>
            <h2>基本信息</h2>
            <p>这些信息用于识别你在这个工作空间中的身份。</p>
          </div>
        </div>

        <div class="info-list">
          <div class="info-row">
            <span>用户 ID</span>
            <b class="mono">{{ userInfo.id }}</b>
          </div>
          <div class="info-row">
            <span>用户名</span>
            <b>{{ userInfo.username || '—' }}</b>
          </div>
          <div class="info-row">
            <span>昵称</span>
            <b>{{ userInfo.nickname || '—' }}</b>
          </div>
          <div class="info-row">
            <span>邮箱</span>
            <b>{{ userInfo.email || '未设置' }}</b>
          </div>
          <div class="info-row">
            <span>手机号</span>
            <b>{{ userInfo.phone || '未设置' }}</b>
          </div>
          <div class="info-row">
            <span>最后登录</span>
            <b>{{ formatDate(userInfo.lastLoginTime) }}</b>
          </div>
        </div>
      </section>

      <aside class="side-stack">
        <section class="role-panel">
          <div class="panel-head compact">
            <span class="panel-index">02</span>
            <div>
              <h2>我的角色</h2>
              <p>{{ userRoles.length }} 个身份</p>
            </div>
          </div>

          <div class="role-cards">
            <div v-for="(role, index) in userRoles" :key="role.id" class="role-card">
              <span class="role-orb" :style="{ '--hue': `${235 + index * 26}` }">
                <el-icon><User /></el-icon>
              </span>
              <div class="role-copy">
                <strong>{{ role.roleName }}</strong>
                <small class="mono">{{ role.roleCode || 'ROLE' }}</small>
              </div>
              <span class="role-mark">active</span>
            </div>

            <div v-if="userRoles.length === 0" class="panel-empty">
              还没有分配角色
            </div>
          </div>
        </section>

        <section class="permission-panel">
          <div class="panel-head compact">
            <span class="panel-index">03</span>
            <div>
              <h2>访问权限</h2>
              <p>{{ userPermissions.length }} 项授权</p>
            </div>
          </div>

          <div class="permission-list">
            <span v-for="permission in userPermissions" :key="permission.id" class="permission-chip">
              <i></i>
              {{ permission.permCode }}
            </span>
            <div v-if="userPermissions.length === 0" class="panel-empty">
              当前没有任何权限
            </div>
          </div>
        </section>
      </aside>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { Refresh, User, Camera } from '@element-plus/icons-vue'
import { getMe, updateAvatar } from '@/api/user'
import { uploadImage } from '@/api/upload'
import { listMyPermissions, listMyRoles } from '@/api/rbac'
import { useUserStore } from '@/stores/user'
import type { RoleVO, PermissionVO } from '@/types'

const userStore = useUserStore()
const loading = ref(false)
const avatarLoading = ref(false)
const userInfo = ref<any>({
  id: 0,
  username: '',
  email: '',
  nickname: '',
  avatar: '',
  phone: '',
  status: 'ENABLE',
  lastLoginTime: '',
  createTime: '',
  roleCodes: [] as string[]
})
const userRoles = ref<RoleVO[]>([])
const userPermissions = ref<PermissionVO[]>([])

const formatDate = (dateStr: string) => {
  if (!dateStr) return '—'
  return new Date(dateStr).toLocaleDateString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  })
}

const loadUserInfo = async () => {
  try {
    loading.value = true
    const [meRes, permRes, roleRes] = await Promise.allSettled([
      getMe(),
      listMyPermissions(),
      listMyRoles()
    ])

    if (meRes.status !== 'fulfilled') {
      throw meRes.reason
    }

    const me = meRes.value
    userInfo.value = { ...userInfo.value, ...me }
    userPermissions.value = permRes.status === 'fulfilled' ? permRes.value : []
    userRoles.value = roleRes.status === 'fulfilled' ? roleRes.value : []

    const failed: string[] = []
    if (permRes.status === 'rejected') failed.push('我的权限')
    if (roleRes.status === 'rejected') failed.push('我的角色')
    if (failed.length > 0) {
      console.warn('[profile] 部分信息加载失败:', permRes, roleRes)
      ElMessage.warning(`${failed.join('、')}加载失败，其余信息已正常显示`)
    }
  } catch (error) {
    console.error('加载用户信息失败:', error)
    // 错误提示由 request 拦截器统一处理
  } finally {
    loading.value = false
  }
}

const refreshUserInfo = () => {
  loadUserInfo()
}

const beforeAvatarUpload = (file: File) => {
  if (!file.type.startsWith('image/')) {
    ElMessage.error('只能上传图片文件')
    return false
  }
  if (file.size / 1024 / 1024 >= 2) {
    ElMessage.error('头像图片不能超过 2MB')
    return false
  }
  return true
}

const handleAvatarUpload = async (options: { file: File }) => {
  avatarLoading.value = true
  try {
    const url = await uploadImage(options.file)
    await updateAvatar(url)

    userInfo.value.avatar = url
    if (userStore.userInfo) {
      userStore.setUserInfo({ ...userStore.userInfo, avatar: url })
    }
    ElMessage.success('头像已更新')
  } catch (error) {
    console.error('头像上传失败:', error)
    // 错误提示由 request 拦截器统一处理
  } finally {
    avatarLoading.value = false
  }
}

onMounted(() => {
  loadUserInfo()
})
</script>

<style scoped lang="scss">
.profile-page {
  padding-top: 18px;

  .mono {
    font-family: ui-monospace, "SFMono-Regular", Menlo, monospace;
    font-size: 10.5px;
    letter-spacing: 0.02em;
  }
}

.profile-hero {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 24px;
  padding: 20px 4px 26px;


  .hero-identity {
    display: flex;
    align-items: center;
    gap: 22px;

    .avatar-wrap {
      position: relative;

      .avatar-uploader {
        display: block;
      }

      .avatar-trigger {
        position: relative;
        width: 86px;
        height: 86px;
        border-radius: 28px;
        overflow: hidden;
        cursor: pointer;
      }

      .avatar-overlay {
        position: absolute;
        inset: 0;
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
        gap: 3px;
        background: rgba(24, 22, 32, 0.52);
        color: #fff;
        font-size: 9px;
        letter-spacing: 0.02em;
        opacity: 0;
        transition: opacity 0.2s ease;

        .el-icon {
          font-size: 17px;
        }
      }

      .avatar-trigger:hover .avatar-overlay {
        opacity: 1;
      }

      .hero-avatar {
        border-radius: 28px;
        background: linear-gradient(135deg, #5b57ff, #b06dff 55%, #ff8f7a);
        color: #fff;
        font-size: 32px;
        font-weight: 700;
        box-shadow: 0 20px 50px rgba(91, 87, 255, 0.28);
      }

      .avatar-status {
        position: absolute;
        right: 2px;
        bottom: 2px;
        z-index: 3;
        width: 14px;
        height: 14px;
        border-radius: 50%;
        background: var(--mint);
        border: 3px solid var(--paper);
        box-shadow: 0 0 0 1px rgba(47, 191, 160, 0.4);

        &.off {
          background: var(--coral);
        }
      }
    }

    .identity-copy {
      .eyebrow {
        margin-bottom: 6px;
      }

      .display-title {
        font-size: clamp(38px, 5vw, 58px);
      }

      .identity-meta {
        display: flex;
        align-items: center;
        flex-wrap: wrap;
        gap: 8px;
        margin-top: 10px;

        .mono {
          color: var(--ink-3);
          font-size: 11px;
        }

        .meta-dot {
          width: 3px;
          height: 3px;
          border-radius: 50%;
          background: var(--line-strong);
        }

        .status-pill {
          padding: 4px 9px;
          border-radius: 999px;
          background: rgba(47, 191, 160, 0.1);
          color: #168f76;
          font-size: 9.5px;
          font-weight: 700;

          &.off {
            background: rgba(255, 122, 102, 0.1);
            color: #b24535;
          }
        }
      }
    }
  }

  .hero-controls {
    display: flex;
    align-items: center;
    gap: 10px;

    .avatar-button-upload {
      display: block;
    }

    .avatar-button {
      display: inline-flex;
      align-items: center;
      gap: 7px;
      height: 38px;
      padding: 0 15px;
      border: 1px solid rgba(27, 26, 32, 0.12);
      border-radius: 13px;
      background: rgba(255, 253, 250, 0.8);
      color: var(--ink);
      font-size: 11.5px;
      font-weight: 600;
      cursor: pointer;
      transition: all 0.2s ease;

      &:hover:not(:disabled) {
        transform: translateY(-2px);
        border-color: rgba(91, 87, 255, 0.35);
        background: #fff;
      }

      &:disabled {
        cursor: wait;
        opacity: 0.65;
      }
    }
  }

  .refresh-btn {
    display: inline-flex;
    align-items: center;
    gap: 7px;
    height: 38px;
    padding: 0 15px;
    border: none;
    border-radius: 13px;
    background: var(--ink);
    color: #fff;
    font-size: 11.5px;
    font-weight: 600;
    cursor: pointer;
    box-shadow: 0 12px 28px rgba(27, 26, 32, 0.18);
    transition: all 0.2s ease;

    &:hover {
      transform: translateY(-2px);
      background: #2b2933;
    }
  }
}

.profile-stats {
  display: flex;
  gap: 10px;
  margin-bottom: 20px;

  .stat-cell {
    flex: 1;
    display: flex;
    flex-direction: column;
    gap: 3px;
    padding: 14px 18px;
    border-radius: 18px;
    border: 1px solid rgba(255, 255, 255, 0.7);
    background: rgba(255, 253, 250, 0.62);

    strong {
      color: var(--ink);
      font-size: 20px;
      letter-spacing: -0.03em;
    }

    span {
      color: var(--ink-3);
      font-size: 9.5px;
      letter-spacing: 0.1em;
      text-transform: uppercase;
    }

    &.wide {
      flex: 1.4;

      strong {
        font-size: 14px;
        line-height: 1.5;
      }
    }
  }
}

.profile-skeleton {
  padding: 30px;
  border-radius: 24px;
  background: rgba(255, 253, 250, 0.6);
}

.profile-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(300px, 0.9fr);
  gap: 16px;

}

.info-panel,
.role-panel,
.permission-panel {
  padding: 24px;
  border-radius: 24px;
  border: 1px solid rgba(255, 255, 255, 0.7);
  background: rgba(255, 253, 250, 0.66);
  box-shadow: var(--shadow-sm);
}

.panel-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 18px;

  .panel-index {
    color: var(--ink-3);
    font-family: ui-monospace, monospace;
    font-size: 9px;
    letter-spacing: 0.1em;
    padding-top: 4px;
  }

  h2 {
    margin: 0;
    font-size: 18px;
    letter-spacing: -0.03em;
  }

  p {
    margin-top: 4px;
    color: var(--ink-3);
    font-size: 10.5px;
    line-height: 1.6;
  }

  &.compact {
    margin-bottom: 14px;

    h2 {
      font-size: 16px;
    }
  }
}

.info-list {
  border-top: 1px solid var(--line);

  .info-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 16px;
    padding: 13px 2px;
    border-bottom: 1px solid var(--line);

    span {
      color: var(--ink-3);
      font-size: 11.5px;
    }

    b {
      color: var(--ink);
      font-size: 12.5px;
      font-weight: 600;
      text-align: right;
      word-break: break-all;
    }
  }
}

.side-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.role-cards {
  display: flex;
  flex-direction: column;
  gap: 8px;

  .role-card {
    display: flex;
    align-items: center;
    gap: 10px;
    padding: 11px;
    border-radius: 14px;
    background: rgba(27, 26, 32, 0.035);
    transition: background 0.2s ease;

    &:hover {
      background: rgba(27, 26, 32, 0.055);
    }

    .role-orb {
      width: 34px;
      height: 34px;
      display: grid;
      place-items: center;
      border-radius: 11px;
      background: hsl(var(--hue) 90% 62% / 0.14);
      color: hsl(var(--hue) 70% 45%);
      font-size: 15px;
      flex-shrink: 0;
    }

    .role-copy {
      flex: 1;
      min-width: 0;
      display: flex;
      flex-direction: column;
      gap: 2px;

      strong {
        font-size: 12px;
      }

      small {
        color: var(--ink-3);
        font-size: 9px;
      }
    }

    .role-mark {
      padding: 3px 7px;
      border-radius: 999px;
      background: rgba(47, 191, 160, 0.1);
      color: #168f76;
      font-size: 8px;
      font-weight: 700;
      letter-spacing: 0.06em;
    }
  }
}

.permission-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;

  .permission-chip {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 6px 9px;
    border-radius: 9px;
    background: rgba(27, 26, 32, 0.045);
    color: var(--ink-2);
    font-family: ui-monospace, monospace;
    font-size: 9px;

    i {
      width: 4px;
      height: 4px;
      border-radius: 50%;
      background: var(--violet);
      flex-shrink: 0;
    }
  }
}

.panel-empty {
  padding: 20px 0;
  color: var(--ink-3);
  font-size: 11px;
  text-align: center;
}

@media (max-width: 1080px) {
  .profile-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .profile-hero {
    flex-direction: column;
    align-items: flex-start;

    .refresh-btn {
      width: 100%;
      justify-content: center;
    }
  }

  .profile-stats {
    flex-wrap: wrap;

    .stat-cell {
      min-width: calc(50% - 5px);
    }
  }
}
</style>
