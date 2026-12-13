import axios from 'axios'

export const TOKEN_KEY = 'dedupe.token'
export const USER_KEY = 'dedupe.user'

export const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '',
  timeout: 20000
})

api.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

api.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error?.response?.status
    if (status === 401 && !window.location.pathname.startsWith('/login')) {
      localStorage.removeItem(TOKEN_KEY)
      localStorage.removeItem(USER_KEY)
      window.location.href = '/login'
    }
    return Promise.reject(error)
  }
)

interface BackendError {
  code?: string
  message?: string
  details?: string[]
}

export function apiErrorMessage(error: unknown, fallback = '请求失败，请稍后重试'): string {
  const candidate = error as { response?: { data?: BackendError }; message?: string }
  const data = candidate?.response?.data
  if (data?.message) {
    const details = data.details && data.details.length > 0 ? `（${data.details.join('; ')}）` : ''
    return `${data.message}${details}`
  }
  if (candidate?.message) {
    return candidate.message
  }
  return fallback
}
