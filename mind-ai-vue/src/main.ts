import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus, { ElMessage } from 'element-plus'
import 'element-plus/dist/index.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'
import App from './App.vue'
import router from './router'
import './styles/index.scss'

const app = createApp(App)
const pinia = createPinia()

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

// Vue 组件内未捕获异常：记录并给出统一兜底提示，不把堆栈直接丢给用户
app.config.errorHandler = (error, _instance, info) => {
  console.error('[vue-error]', info, error)
  if ((error as any)?.handled) return
  ElMessage({
    type: 'error',
    message: '页面发生异常，请刷新后重试',
    grouping: true
  })
}

// Promise 未被 catch：API 错误已由 request 拦截器提示过（handled=true），这里避免重复弹窗
window.addEventListener('unhandledrejection', (event) => {
  const reason: any = event.reason
  if (reason?.handled) {
    event.preventDefault()
    return
  }
  console.error('[unhandled-rejection]', reason)
  ElMessage({
    type: 'error',
    message: '操作未完成，请稍后重试',
    grouping: true
  })
})

app.use(pinia)
app.use(router)
app.use(ElementPlus)

app.mount('#app')
