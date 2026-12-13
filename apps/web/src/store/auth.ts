import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { api, TOKEN_KEY, USER_KEY } from '@/api/client'
import type { User } from '@/api/types'

interface LoginResponse {
  token: string
  expiresInSeconds: number
  user: User
}

function parseUser(): User | null {
  const raw = localStorage.getItem(USER_KEY)
  if (!raw) {
    return null
  }
  try {
    return JSON.parse(raw) as User
  } catch {
    return null
  }
}

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>(localStorage.getItem(TOKEN_KEY) || '')
  const user = ref<User | null>(parseUser())

  const isAuthenticated = computed(() => Boolean(token.value))
  const role = computed(() => user.value?.role ?? '')
  const canOperate = computed(() => role.value === 'ADMIN' || role.value === 'OPERATOR')
  const canReview = computed(() => role.value === 'ADMIN' || role.value === 'REVIEWER')

  async function login(username: string, password: string) {
    const { data } = await api.post<LoginResponse>('/api/auth/login', { username, password })
    token.value = data.token
    user.value = data.user
    localStorage.setItem(TOKEN_KEY, data.token)
    localStorage.setItem(USER_KEY, JSON.stringify(data.user))
  }

  function logout() {
    token.value = ''
    user.value = null
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USER_KEY)
  }

  return { token, user, isAuthenticated, role, canOperate, canReview, login, logout }
})
