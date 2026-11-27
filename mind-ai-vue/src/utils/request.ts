import axios, {
  AxiosError,
  AxiosInstance,
  AxiosRequestConfig,
  AxiosResponse,
  InternalAxiosRequestConfig
} from 'axios'
import { ElMessage, ElLoading } from 'element-plus'
import type { Result } from '@/types'
import router from '@/router'

/**
 * 前端统一错误对象。
 *
 * 约定：拦截器已经把后端 Result.message / HTTP 状态码归一成 ApiError，
 * 页面只处理业务分支，不再各自猜 error.response.data。
 */
export class ApiError extends Error {
  code?: number
  status?: number
  data?: unknown
  handled = false

  constructor(message: string, options: { code?: number; status?: number; data?: unknown } = {}) {
    super(message)
    this.name = 'ApiError'
    this.code = options.code
    this.status = options.status
    this.data = options.data
  }
}

type RequestConfig = AxiosRequestConfig & {
  noLoading?: boolean
  silent?: boolean
}

type InternalRequestConfig = InternalAxiosRequestConfig & {
  noLoading?: boolean
  silent?: boolean
  _loadingStarted?: boolean
}

const service: AxiosInstance = axios.create({
  baseURL: '/api',
  timeout: 30000,
  headers: {
    'Content-Type': 'application/json;charset=UTF-8'
  }
})

/* ==================== Loading ==================== */

let loadingInstance: ReturnType<typeof ElLoading.service> | null = null
let loadingCount = 0

const showLoading = () => {
  if (loadingCount === 0) {
    loadingInstance = ElLoading.service({
      lock: true,
      text: '正在处理…',
      background: 'rgba(27, 26, 32, 0.28)'
    })
  }
  loadingCount++
}

const hideLoading = () => {
  if (loadingCount <= 0) {
    loadingCount = 0
    return
  }
  loadingCount--
  if (loadingCount === 0) {
    loadingInstance?.close()
    loadingInstance = null
  }
}

/* ==================== 统一提示 & 登录失效 ==================== */

const notifyError = (message: string) => {
  ElMessage({
    type: 'error',
    message,
    grouping: true,
    duration: 3200
  })
}

const statusMessage = (status?: number) => {
  switch (status) {
    case 400:
      return '请求参数错误'
    case 401:
      return '登录状态已失效，请重新登录'
    case 403:
      return '没有权限执行该操作'
    case 404:
      return '请求的资源不存在'
    case 405:
      return '请求方法不支持'
    case 413:
      return '上传文件过大'
    case 429:
      return '请求过于频繁，请稍后再试'
    case 500:
      return '服务器处理失败，请稍后重试'
    case 502:
      return '上游服务暂不可用'
    case 503:
      return '服务暂时不可用，请稍后重试'
    case 504:
      return '上游服务响应超时'
    default:
      return status ? `请求失败（${status}）` : '请求失败'
  }
}

let authRedirecting = false

const redirectToLogin = (message?: string) => {
  localStorage.removeItem('satoken')
  if (authRedirecting) return
  authRedirecting = true

  if (router.currentRoute.value.path !== '/login') {
    notifyError(message || '登录状态已失效，请重新登录')
    router.replace('/login').finally(() => {
      window.setTimeout(() => {
        authRedirecting = false
      }, 1200)
    })
  } else {
    authRedirecting = false
  }
}

/* ==================== 响应归一 ==================== */

const isResult = (value: unknown): value is Result => {
  return typeof value === 'object'
    && value !== null
    && Object.prototype.hasOwnProperty.call(value, 'code')
}

const handleBusinessError = (result: Result, silent?: boolean): Promise<never> => {
  const code = Number(result.code)
  const message = result.message || statusMessage(code)

  if (code === 401) {
    redirectToLogin(message)
  } else if (!silent) {
    notifyError(message)
  }

  const error = new ApiError(message, { code, data: result.data })
  error.handled = true
  return Promise.reject(error)
}

const normalizeAxiosError = (error: AxiosError): ApiError => {
  if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
    return new ApiError('请求超时，请稍后重试')
  }

  if (!error.response) {
    return new ApiError('网络连接失败，请检查网络后重试')
  }

  const status = error.response.status
  const body = error.response.data as Partial<Result> | undefined
  const message = body?.message || statusMessage(status)

  return new ApiError(message, {
    code: body?.code ?? status,
    status,
    data: body?.data
  })
}

/* ==================== 拦截器 ==================== */

service.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const cfg = config as InternalRequestConfig
    const token = localStorage.getItem('satoken')
    if (token && cfg.headers) {
      cfg.headers['Authorization'] = `Bearer ${token}`
    }

    if (!cfg.noLoading) {
      cfg._loadingStarted = true
      showLoading()
    }

    return cfg
  },
  (error: AxiosError) => {
    const cfg = error.config as InternalRequestConfig | undefined
    if (cfg?._loadingStarted) {
      hideLoading()
      cfg._loadingStarted = false
    }
    return Promise.reject(normalizeAxiosError(error))
  }
)

service.interceptors.response.use(
  (response: AxiosResponse<Result>) => {
    const cfg = response.config as InternalRequestConfig
    if (cfg._loadingStarted) {
      hideLoading()
      cfg._loadingStarted = false
    }

    if (response.config.responseType === 'blob') {
      return response
    }

    const body: unknown = response.data

    // 空响应 / 原始数组 / 非 Result 包装的内部接口，直接交还给调用方
    if (body === undefined || body === null || Array.isArray(body) || !isResult(body)) {
      return body
    }

    if (Number(body.code) === 200) {
      return body.data
    }

    return handleBusinessError(body, cfg.silent)
  },
  (error: AxiosError) => {
    const cfg = error.config as InternalRequestConfig | undefined
    if (cfg?._loadingStarted) {
      hideLoading()
      cfg._loadingStarted = false
    }

    const apiError = normalizeAxiosError(error)

    if (apiError.status === 401) {
      redirectToLogin(apiError.message)
    } else if (!cfg?.silent) {
      notifyError(apiError.message)
    }

    apiError.handled = true
    return Promise.reject(apiError)
  }
)

const request = <T = unknown>(config: RequestConfig): Promise<T> => {
  return service(config) as Promise<T>
}

/* ==================== SSE / 流式接口 ==================== */

export interface SseController {
  abort: () => void
}

export const createSSEConnection = (
  url: string,
  params: { windowsId: string; ask: string },
  onMessage: (token: string) => void,
  onComplete: () => void,
  onError: (error: ApiError) => void
): SseController => {
  const token = localStorage.getItem('satoken')
  const controller = new AbortController()
  let settled = false

  const finish = () => {
    if (settled) return
    settled = true
    onComplete()
  }

  const fail = (error: unknown) => {
    if (settled) return
    settled = true
    const apiError = error instanceof ApiError
      ? error
      : new ApiError(error instanceof Error ? error.message : '流式连接失败')
    onError(apiError)
  }

  fetch(`/api${url}?windowsId=${encodeURIComponent(params.windowsId)}&ask=${encodeURIComponent(params.ask)}`, {
    method: 'POST',
    headers: {
      'Authorization': `Bearer ${token || ''}`,
      'satoken': token || '',
      'Accept': 'text/event-stream'
    },
    signal: controller.signal
  })
    .then(async (response) => {
      if (!response.ok) {
        let message = statusMessage(response.status)
        try {
          const body = await response.json() as Partial<Result>
          if (body?.message) message = body.message
        } catch {
          // 非 JSON 错误体，使用状态码兜底文案
        }
        if (response.status === 401) {
          redirectToLogin(message)
        }
        throw new ApiError(message, { status: response.status })
      }

      if (!response.body) {
        throw new ApiError('服务未返回可读的数据流')
      }

      const reader = response.body.getReader()
      const decoder = new TextDecoder()

      while (true) {
        const { done, value } = await reader.read()
        if (done) {
          finish()
          break
        }
        const chunk = decoder.decode(value, { stream: true })
        if (chunk) onMessage(chunk)
      }
    })
    .catch((error) => {
      if (settled || error?.name === 'AbortError') return
      fail(error)
    })

  return {
    abort: () => {
      if (settled) return
      settled = true
      controller.abort()
    }
  }
}

export default request
