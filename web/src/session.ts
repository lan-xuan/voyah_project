import { defineStore } from 'pinia'
import { ref } from 'vue'
import { api, ApiError, errorMessage, unwrap, type Models } from './api/client'

export const useSession = defineStore('session', () => {
  const account = ref<Models['Account'] | null>(null)
  const issue = ref('')
  let pending: Promise<void> | undefined

  async function refresh() {
    if (pending) return pending
    pending = (async () => {
      try {
        account.value = unwrap(await api.GET('/api/auth/me'))
        issue.value = ''
      } catch (error) {
        account.value = null
        issue.value = error instanceof ApiError && error.status === 401 ? '' : errorMessage(error)
      } finally {
        pending = undefined
      }
    })()
    return pending
  }

  async function login(username: string, password: string) {
    unwrap(await api.POST('/api/auth/login', {
      body: { username, password },
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      bodySerializer: (body) => new URLSearchParams(body),
    }))
    await refresh()
    if (!account.value) throw new ApiError(401, issue.value || '登录状态未建立，请重试。')
  }

  async function logout() {
    unwrap(await api.POST('/api/auth/logout'))
    account.value = null
    issue.value = ''
  }

  return { account, issue, refresh, login, logout }
})
