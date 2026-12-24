import axios from 'axios'

export const TOKEN_KEY = 'jobmeet_cand_token'

export const http = axios.create({
  baseURL: '/api',
  timeout: 60000
})

let unauthorizedHandler: (() => void) | null = null

export function setUnauthorizedHandler(fn: () => void) {
  unauthorizedHandler = fn
}

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY)
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

http.interceptors.response.use(
  (resp) => resp,
  (err) => {
    if (err?.response?.status === 401 && !String(err?.config?.url || '').includes('/auth/login')) {
      localStorage.removeItem(TOKEN_KEY)
      unauthorizedHandler?.()
    }
    return Promise.reject(err)
  }
)

export function extractErrorMessage(err: any): string {
  const data = err?.response?.data
  if (data && typeof data === 'object') {
    if (typeof data.message === 'string' && data.message) return data.message
    if (typeof data.detail === 'string' && data.detail) return data.detail
    if (Array.isArray(data.detail) && data.detail.length) {
      const msg = data.detail.map((d: any) => d?.msg || String(d)).filter(Boolean).join('；')
      if (msg) return msg
    }
  }
  return err?.message || '请求失败'
}

export async function unwrap<T>(promise: Promise<{ data: any }>): Promise<T> {
  try {
    const { data } = await promise
    if (data && typeof data === 'object' && 'code' in data) {
      if (data.code !== 200) throw new Error(data.message || '请求失败')
      return data.data as T
    }
    return data as T
  } catch (err: any) {
    throw new Error(extractErrorMessage(err))
  }
}

export function parseJsonArray(raw: unknown): string[] {
  if (Array.isArray(raw)) return raw.map(String)
  if (typeof raw !== 'string' || !raw.trim()) return []
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed.map(String) : []
  } catch {
    return []
  }
}

export function parseJsonObject<T = Record<string, any>>(raw: unknown): T | null {
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) return raw as T
  if (typeof raw !== 'string' || !raw.trim()) return null
  try {
    const parsed = JSON.parse(raw)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as T) : null
  } catch {
    return null
  }
}

export function parseJsonList<T = any>(raw: unknown): T[] {
  if (Array.isArray(raw)) return raw as T[]
  if (typeof raw !== 'string' || !raw.trim()) return []
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? (parsed as T[]) : []
  } catch {
    return []
  }
}
