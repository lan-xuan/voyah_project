import createClient from 'openapi-fetch'
import type { components, paths } from './schema'

export type Models = components['schemas']

export class ApiError extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
  }
}

type Result<Data> = { data?: Data; error?: Models['Problem']; response: Response }

export function unwrap<Data>(result: Result<Data>): Data {
  if (!result.response.ok) {
    const status = result.response.status
    throw new ApiError(status, result.error?.detail || `请求失败（${status}）`)
  }
  return result.data as Data
}

export function errorMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : '无法完成请求，请检查服务是否启动后重试。'
}

export const api = createClient<paths>({ credentials: 'same-origin' })

api.use({
  async onRequest({ request }) {
    if (!['GET', 'HEAD', 'OPTIONS'].includes(request.method)) {
      const csrf = unwrap(await api.GET('/api/auth/csrf'))
      request.headers.set(csrf.headerName, csrf.token)
    }
    return request
  },
  onResponse({ request, response }) {
    if (response.status === 401 && new URL(request.url).pathname.startsWith('/api/admin/')) {
      window.dispatchEvent(new Event('lan-session-expired'))
    }
  },
})
