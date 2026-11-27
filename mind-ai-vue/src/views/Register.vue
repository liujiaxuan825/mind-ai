<template>
  <div class="register-page">
    <div class="register-ambient">
      <span class="orb orb-a"></span>
      <span class="orb orb-b"></span>
    </div>

    <aside class="register-story">
      <div class="story-brand">
        <span class="brand-mark"><el-icon><Cpu /></el-icon></span>
        <span>Mind <em>AI</em></span>
      </div>

      <div class="story-copy">
        <span class="story-eyebrow">Start your workspace</span>
        <h1>建一座<br /><span>自己的知识库.</span></h1>
        <p>从第一份文档开始。注册后即可创建知识空间、上传资料并让检索与对话读懂它们。</p>
      </div>

      <div class="story-steps">
        <div class="story-step">
          <span>01</span>
          <div>
            <strong>创建空间</strong>
            <small>按主题组织你的文档</small>
          </div>
        </div>
        <div class="story-step">
          <span>02</span>
          <div>
            <strong>解析入库</strong>
            <small>自动抽取正文与切片</small>
          </div>
        </div>
        <div class="story-step">
          <span>03</span>
          <div>
            <strong>检索与对话</strong>
            <small>从记得的那句话开始</small>
          </div>
        </div>
      </div>
    </aside>

    <main class="register-panel">
      <div class="register-card">
        <div class="card-head">
          <span class="mini-brand">Mind AI · Create account</span>
          <h2>创建你的账号</h2>
          <p>填写基本信息，建立属于你的知识工作区。</p>
        </div>

        <el-form
          ref="registerFormRef"
          :model="registerForm"
          :rules="registerRules"
          class="register-form"
          label-position="top"
        >
          <div class="form-grid">
            <el-form-item label="用户名" prop="username">
              <el-input v-model="registerForm.username" placeholder="3–20 个字符" size="large" />
            </el-form-item>

            <el-form-item label="昵称" prop="nickname">
              <el-input v-model="registerForm.nickname" placeholder="展示用名称" size="large" />
            </el-form-item>

            <el-form-item label="手机号" prop="phone">
              <el-input v-model="registerForm.phone" placeholder="11 位手机号" size="large" />
            </el-form-item>

            <el-form-item label="邮箱（选填）" prop="email">
              <el-input v-model="registerForm.email" placeholder="name@example.com" size="large" />
            </el-form-item>
          </div>

          <el-form-item label="密码" prop="password">
            <el-input
              v-model="registerForm.password"
              type="password"
              placeholder="至少 6 位"
              size="large"
              show-password
            />
          </el-form-item>

          <el-form-item label="确认密码" prop="passwordAgain">
            <el-input
              v-model="registerForm.passwordAgain"
              type="password"
              placeholder="再次输入密码"
              size="large"
              show-password
            />
          </el-form-item>

          <el-button
            type="primary"
            size="large"
            class="register-btn"
            :loading="loading"
            @click="handleRegister"
          >
            {{ loading ? '正在创建…' : '创建账号并进入' }}
          </el-button>

          <div class="register-footer">
            <span>已经有账号？</span>
            <router-link to="/login" class="login-link">直接登录</router-link>
          </div>
        </el-form>
      </div>
    </main>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { Cpu } from '@element-plus/icons-vue'
import { userRegister } from '@/api/user'
import type { UserRegisterDTO } from '@/types'

const router = useRouter()

const registerFormRef = ref<FormInstance>()
const loading = ref(false)

const registerForm = reactive<UserRegisterDTO>({
  username: '',
  nickname: '',
  phone: '',
  email: '',
  password: '',
  passwordAgain: ''
})

const validateConfirmPassword = (_rule: any, value: string, callback: any) => {
  if (value !== registerForm.password) {
    callback(new Error('两次输入的密码不一致'))
  } else {
    callback()
  }
}

const registerRules: FormRules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 3, max: 20, message: '用户名长度在3-20个字符', trigger: 'blur' }
  ],
  nickname: [
    { required: true, message: '请输入昵称', trigger: 'blur' }
  ],
  phone: [
    { required: true, message: '请输入手机号', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' }
  ],
  email: [
    { type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }
  ],
  password: [
    { required: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, message: '密码长度不能少于6位', trigger: 'blur' }
  ],
  passwordAgain: [
    { required: true, message: '请确认密码', trigger: 'blur' },
    { validator: validateConfirmPassword, trigger: 'blur' }
  ]
}

const handleRegister = async () => {
  if (!registerFormRef.value) return

  await registerFormRef.value.validate(async (valid) => {
    if (valid) {
      loading.value = true
      try {
        await userRegister(registerForm)
        ElMessage.success('注册成功，请登录')
        router.push('/login')
      } catch (error) {
        console.error('注册失败:', error)
      } finally {
        loading.value = false
      }
    }
  })
}
</script>

<style scoped lang="scss">
.register-page {
  position: relative;
  width: 100%;
  min-height: 100vh;
  display: flex;
  overflow: hidden;
  background: #121118;
  color: #f7f5f2;
}

.register-ambient {
  position: absolute;
  inset: 0;
  pointer-events: none;

  .orb {
    position: absolute;
    border-radius: 50%;
    filter: blur(90px);
  }

  .orb-a {
    width: 48vw;
    height: 48vw;
    left: -14%;
    top: -18%;
    background: radial-gradient(circle, rgba(124, 92, 255, 0.58), transparent 66%);
  }

  .orb-b {
    width: 38vw;
    height: 38vw;
    right: -8%;
    bottom: -16%;
    background: radial-gradient(circle, rgba(47, 191, 160, 0.22), transparent 68%);
  }
}

.register-story {
  position: relative;
  z-index: 2;
  flex: 1;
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
      font-size: clamp(44px, 5.4vw, 78px);
      font-weight: 700;
      line-height: 1.02;
      letter-spacing: -0.06em;

      span {
        color: rgba(247, 245, 242, 0.4);
      }
    }

    p {
      max-width: 460px;
      margin-top: 22px;
      color: rgba(247, 245, 242, 0.55);
      font-size: 13.5px;
      line-height: 1.8;
    }
  }

  .story-steps {
    display: flex;
    gap: 30px;

    .story-step {
      display: flex;
      gap: 9px;

      > span {
        color: rgba(247, 245, 242, 0.3);
        font-family: ui-monospace, monospace;
        font-size: 10px;
        padding-top: 2px;
      }

      div {
        display: flex;
        flex-direction: column;
        gap: 3px;

        strong {
          color: rgba(247, 245, 242, 0.78);
          font-size: 11.5px;
        }

        small {
          color: rgba(247, 245, 242, 0.36);
          font-size: 9.5px;
        }
      }
    }
  }
}

.register-panel {
  position: relative;
  z-index: 3;
  flex: 0.95;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 36px;
}

.register-card {
  width: min(480px, 100%);
  max-height: calc(100vh - 72px);
  overflow-y: auto;
  padding: 32px 32px 24px;
  border-radius: 28px;
  background: rgba(255, 253, 250, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.12);
  box-shadow: 0 40px 100px rgba(0, 0, 0, 0.34);

  &::-webkit-scrollbar {
    width: 4px;
  }

  &::-webkit-scrollbar-thumb {
    background: rgba(255, 255, 255, 0.14);
    border-radius: 4px;
  }

  .card-head {
    margin-bottom: 22px;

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
      font-size: 28px;
      letter-spacing: -0.04em;
    }

    p {
      margin-top: 8px;
      color: rgba(247, 245, 242, 0.45);
      font-size: 12px;
    }
  }

  .form-grid {
    display: grid;
    grid-template-columns: 1fr 1fr;
    column-gap: 12px;
  }

  :deep(.el-form-item) {
    margin-bottom: 16px;
  }

  :deep(.el-form-item__label) {
    color: rgba(247, 245, 242, 0.55);
    font-size: 10.5px;
    letter-spacing: 0.05em;
  }

  :deep(.el-input__wrapper) {
    background: rgba(255, 255, 255, 0.05);
    box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.1) inset;
    border-radius: 12px;
    min-height: 42px;

    &:focus-within {
      background: rgba(255, 255, 255, 0.08);
      box-shadow: 0 0 0 1px rgba(167, 139, 250, 0.6) inset, 0 0 0 4px rgba(124, 92, 255, 0.12);
    }
  }

  :deep(.el-input__inner) {
    color: #f7f5f2;
    font-size: 12.5px;

    &::placeholder {
      color: rgba(247, 245, 242, 0.3);
    }
  }

  .register-btn {
    width: 100%;
    height: 46px;
    margin-top: 4px;
    border-radius: 13px;
    font-size: 12.5px;
    letter-spacing: 0.04em;
  }

  .register-footer {
    margin-top: 16px;
    text-align: center;
    color: rgba(247, 245, 242, 0.4);
    font-size: 11.5px;

    .login-link {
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
}

@media (max-width: 980px) {
  .register-story {
    display: none;
  }

  .register-page {
    justify-content: center;
  }

  .register-panel {
    flex: none;
    width: 100%;
    padding: 20px;
  }

  .register-card {
    max-height: none;
  }
}

@media (max-width: 560px) {
  .register-card .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
