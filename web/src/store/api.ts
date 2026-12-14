import { api, ApiError, unwrap, type Models } from '../api/client'

export type StoreModel = Models
export type StoreItem = Models['StoreItem']
export type StoreProject = Models['StoreProject']
export type StoreCustomer = Models['StoreCustomer']
export type Page<Row> = { items: Row[]; total: number; page: number; size: number }
export type Query = Record<string, string | number | undefined>

export function storePath(storeId: number, path: string, query: Query = {}) {
  const params = new URLSearchParams()
  for (const [name, value] of Object.entries(query)) {
    if (value !== undefined && value !== '') params.set(name, String(value))
  }
  return `/api/stores/${storeId}/${path}${params.size ? `?${params}` : ''}`
}

export async function storeRequest<Data>(path: string, method = 'GET', body?: unknown): Promise<Data> {
  const headers = new Headers()
  if (method !== 'GET') {
    const csrf = unwrap(await api.GET('/api/auth/csrf'))
    headers.set(csrf.headerName, csrf.token)
  }
  if (body !== undefined && !(body instanceof FormData)) headers.set('Content-Type', 'application/json')
  const response = await fetch(path, {
    method, headers, credentials: 'same-origin',
    body: body === undefined ? undefined : body instanceof FormData ? body : JSON.stringify(body),
  })
  if (!response.ok) {
    if (response.status === 401) window.dispatchEvent(new Event('lan-session-expired'))
    const problem = await response.json().catch(() => null) as Models['Problem'] | null
    throw new ApiError(response.status, problem?.detail || `门店请求失败（${response.status}）`)
  }
  return (response.status === 204 ? undefined : await response.json()) as Data
}

export function currency(cents: number | null | undefined) {
  return cents == null ? '—' : (cents / 100).toLocaleString('zh-CN', { style: 'currency', currency: 'CNY' })
}

export function localDateTime() {
  return new Date(Date.now() + 8 * 3600_000).toISOString().slice(0, 16)
}
