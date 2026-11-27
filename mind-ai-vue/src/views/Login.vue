<template>
  <div class="login-page">
    <div class="login-ambient">
      <span class="orb orb-a"></span>
      <span class="orb orb-b"></span>
      <span class="grid-lines"></span>
    </div>

    <aside class="login-story">
      <div class="story-brand">
        <span class="brand-mark"><el-icon><Cpu /></el-icon></span>
        <span>Mind <em>AI</em></span>
      </div>

      <div class="story-copy">
        <span class="story-eyebrow">Your second brain</span>
        <h1>让知识<br /><span>可被找到.</span></h1>
        <p>
          上传、解析、检索、对话。把散落在文件夹里的文档，
          变成一个真正能被使用的知识空间。
        </p>
      </div>

      <div class="story-bottom">
        <div class="story-stat">
          <strong>01</strong>
          <span>文档解析</span>
        </div>
        <div class="story-stat">
          <strong>02</strong>
          <span>全文检索</span>
        </div>
        <div class="story-stat">
          <strong>03</strong>
          <span>知识对话</span>
        </div>
      </div>
    </aside>

    <main class="login-panel">
      <div class="login-card">
        <div class="card-head">
          <span class="mini-brand">Mind AI · Workspace</span>
          <h2>欢迎回来</h2>
          <p>登录后继续整理你的知识空间。</p>
        </div>

        <el-form
          ref="loginFormRef"
          :model="loginForm"
          :rules="loginRules"
          class="login-form"
          label-position="top"
          @keyup.enter="handleLogin"
        >
          <el-form-item prop="username" label="用户名">
            <el-input
              v-model="loginForm.username"
              placeholder="输入你的用户名"
              size="large"
            >
              <template #prefix><el-icon><User /></el-icon></template>
            </el-input>
          </el-form-item>

          <el-form-item prop="password" label="密码">
            <el-input
              v-model="loginForm.password"
              type="password"
              placeholder="输入你的密码"
              size="large"
              show-password
            >
              <template #prefix><el-icon><Lock /></el-icon></template>
            </el-input>
          </el-form-item>

          <div class="login-options">
            <el-checkbox v-model="loginForm.isRememberMe">记住我</el-checkbox>
            <span class="hint">安全登录 · 会话保持</span>
          </div>

          <el-button
            type="primary"
            size="large"
            class="login-btn"
            :loading="loading"
            @click="handleLogin"
          >
            {{ loading ? '正在进入…' : '进入工作区' }}
          </el-button>
        </el-form>

        <div class="login-footer">
          <span>还没有账号？</span>
          <router-link to="/register" class="register-link">创建一个</router-link>
        </div>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Cpu, User, Lock } from '@element-plus/icons-vue'
import { useUserStore } from '@/stores/user'
import type { UserLoginDTO } from '@/types'

const router = useRouter()
const userStore = useUserStore()

const loginFormRef = ref<FormInstance>()
const loading = ref(false)

const loginForm = reactive<UserLoginDTO>({
  username: '',
  password: '',
  isRememberMe: false
})

const loginRules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码长度不能少于6位', trigger: 'blur' }
  ]
}

const handleLogin = async () => {
  if (!loginFormRef.value) return

  await loginFormRef.value.validate(async (valid) => {
    if (valid) {
      loading.value = true
      try {
        await userStore.login(loginForm)
        ElMessage.success('登录成功')
        router.push('/')
      } catch (error) {
        console.error('登录失败:', error)
      } finally {
        loading.value = false
      }
    }
  })
}
</script>

<style scoped lang="scss">
.login-page {
  position: relative;
  width: 100%;
  min-height: 100vh;
  display: flex;
  overflow: hidden;
  background: #121118;
  color: #f7f5f2;
}

.login-ambient {
  position: absolute;
  inset: 0;
  pointer-events: none;

  .orb {
    position: absolute;
    border-radius: 50%;
    filter: blur(90px);
  }

  .orb-a {
    width: 50vw;
    height: 50vw;
    left: -12%;
    top: -20%;
    background: radial-gradient(circle, rgba(124, 92, 255, 0.62), transparent 66%);
  }

  .orb-b {
    width: 42vw;
    height: 42vw;
    right: -10%;
    bottom: -18%;
    background: radial-gradient(circle, rgba(255, 122, 102, 0.28), transparent 68%);
  }

  .grid-lines {
    position: absolute;
    inset: 0;
    opacity: 0.22;
    background-image:
      linear-gradient(rgba(255, 255, 255, 0.06) 1px, transparent 1px),
      linear-gradient(90deg, rgba(255, 255, 255, 0.06) 1px, transparent 1px);
    background-size: 64px 64px;
    mask-image: radial-gradient(circle at 30% 40%, black, transparent 72%);
  }
}

.login-story {
  position: relative;
  z-index: 2;
  flex: 1.05;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 46px 56px 40px;

  .story-brand {
    display: flex;
    align-items: center;
    gap: 11px;
    font-size: 18px;
    font-weight: 700;
    letter-spacing: -0.03em;

    .brand-mark {
      width: 38px;
      height: 38px;
      display: grid;
      place-items: center;
      border-radius: 13px;
      background: linear-gradient(135deg, #6d5bff, #b06dff 60%, #ff8f7a);
      box-shadow: 0 12px 30px rgba(109, 91, 255, 0.4);
    }

    em {
      font-style: normal;
      background: linear-gradient(100deg, #c4b5fd, #ff9d8a);
      -webkit-background-clip: text;
      background-clip: text;
      color: transparent;
    }
  }

  .story-copy {
    max-width: 580px;

    .story-eyebrow {
      color: rgba(247, 245, 242, 0.45);
      font-size: 10px;
      font-weight: 700;
      letter-spacing: 0.18em;
      text-transform: uppercase;
    }

    h1 {
      margin: 18px 0 0;
      font-size: clamp(48px, 6vw, 86px);
      font-weight: 700;
      line-height: 0.98;
      letter-spacing: -0.06em;

      span {
        color: rgba(247, 245, 242, 0.4);
      }
    }

    p {
      max-width: 480px;
      margin-top: 24px;
      color: rgba(247, 245, 242, 0.58);
      font-size: 14px;
      line-height: 1.8;
    }
  }

  .story-bottom {
    display: flex;
    gap: 34px;

    .story-stat {
      display: flex;
      flex-direction: column;

      strong {
        color: rgba(247, 245, 242, 0.35);
        font-size: 11px;
        letter-spacing: 0.1em;
      }

      span {
        margin-top: 5px;
        color: rgba(247, 245, 242, 0.7);
        font-size: 11.5px;
      }
    }
  }
}

.login-panel {
  position: relative;
  z-index: 3;
  flex: 0.95;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px;
}

.login-card {
  width: min(420px, 100%);
  padding: 34px 34px 26px;
  border-radius: 28px;
  background: rgba(255, 253, 250, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.12);
  box-shadow: 0 40px 100px rgba(0, 0, 0, 0.34);

  .card-head {
    margin-bottom: 26px;

    .mini-brand {
      color: rgba(247, 245, 242, 0.4);
      font-size: 9px;
      font-weight: 700;
      letter-spacing: 0.16em;
      text-transform: uppercase;
    }

    h2 {
      margin: 10px 0 0;
      color: #f7f5f2;
      font-size: 30px;
      letter-spacing: -0.04em;
    }

    p {
      margin-top: 8px;
      color: rgba(247, 245, 242, 0.45);
      font-size: 12px;
    }
  }

  :deep(.el-form-item__label) {
    color: rgba(247, 245, 242, 0.55);
    font-size: 11px;
    letter-spacing: 0.06em;
  }

  :deep(.el-input__wrapper) {
    background: rgba(255, 255, 255, 0.05);
    box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
    border-radius: 13px;
    min-height: 46px;

    &:focus-within {
      background: rgba(255, 255, 255, 0.08);
      box-shadow: 0 0 0 1px rgba(167, 139, 250, 0.6) inset, 0 0 0 4px rgba(124, 92, 255, 0.12);
    }
  }

  :deep(.el-input__inner) {
    color: #f7f5f2;
    font-size: 13px;

    &::placeholder {
      color: rgba(247, 245, 242, 0.3);
    }
  }

  :deep(.el-input__prefix) {
    color: rgba(247, 245, 242, 0.45);
  }

  :deep(.el-checkbox__label) {
    color: rgba(247, 245, 242, 0.5);
    font-size: 11px;
  }
}

.login-options {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 4px 0 22px;

  .hint {
    color: rgba(247, 245, 242, 0.32);
    font-size: 9.5px;
    letter-spacing: 0.06em;
  }
}

.login-btn {
  width: 100%;
  height: 48px;
  border-radius: 14px;
  font-size: 13px;
  letter-spacing: 0.04em;
}

.login-footer {
  margin-top: 20px;
  text-align: center;
  color: rgba(247, 245, 242, 0.4);
  font-size: 11.5px;

  .register-link {
    margin-left: 5px;
    color: #c4b5fd;
    font-weight: 600;
    text-decoration: none;

    &:hover {
      color: #fff;
      text-decoration: underline;
    }
  }
}

@media (max-width: 960px) {
  .login-story {
    display: none;
  }

  .login-page {
    justify-content: center;
  }

  .login-panel {
    flex: none;
    width: 100%;
    padding: 24px;
  }

  .login-card {
    background: rgba(255, 253, 250, 0.08);
  }
}
</style>
