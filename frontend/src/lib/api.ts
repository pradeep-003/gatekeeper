import axios from 'axios'
import type { LoginResponse } from './types'

let accessToken: string | null = null
export function setAccessToken(token: string | null) { accessToken = token }

const base = (value: string | undefined, fallback: string) => value || fallback
export const management = axios.create({ baseURL: base(import.meta.env.VITE_MANAGEMENT_BASE, '/management'), timeout: 15000 })
export const analytics = axios.create({ baseURL: base(import.meta.env.VITE_ANALYTICS_BASE, '/analytics'), timeout: 15000 })
export const gateway = axios.create({ baseURL: base(import.meta.env.VITE_GATEWAY_BASE, '/gateway'), timeout: 20000, validateStatus: () => true })

for (const client of [management, analytics, gateway]) {
  client.interceptors.request.use((config) => {
    if (accessToken) config.headers.set('Authorization', `Bearer ${accessToken}`)
    return config
  })
  client.interceptors.response.use((response) => {
    if (response.status === 401 && accessToken) window.dispatchEvent(new Event('gatekeeper:expired'))
    return response
  }, (error: unknown) => {
    if (axios.isAxiosError(error) && error.response?.status === 401 && accessToken) window.dispatchEvent(new Event('gatekeeper:expired'))
    return Promise.reject(error)
  })
}

export async function login(username: string, password: string) {
  const response = await management.post<LoginResponse>('/api/auth/login', { username, password })
  return response.data
}
export function message(error: unknown): string {
  if (axios.isAxiosError(error)) {
    const data: unknown = error.response?.data
    if (typeof data === 'object' && data !== null && 'message' in data && typeof data.message === 'string') return data.message
    if (error.response?.status === 403) return 'You do not have permission for this action.'
    if (error.response?.status === 401) return 'Your session has expired or your credentials are invalid.'
    return error.response ? `Request failed (${error.response.status}).` : 'Could not reach the service. Check that it is running.'
  }
  return error instanceof Error ? error.message : 'An unexpected error occurred.'
}
