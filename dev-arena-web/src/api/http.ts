import axios, { type AxiosRequestConfig } from 'axios'
import { isObject } from './catalog'

export function resolveOrigin(configured: string | undefined, pageOrigin: string) {
  const value = configured?.trim()
  if (!value) return pageOrigin
  const url = new URL(value)
  if (
    !['http:', 'https:'].includes(url.protocol) ||
    url.username ||
    url.password ||
    url.pathname !== '/' ||
    url.search ||
    url.hash
  ) {
    throw new Error('VITE_API_ORIGIN 只接受 HTTP(S) 协议、主机与端口')
  }
  return url.origin
}

export function apiOrigin() {
  return resolveOrigin(import.meta.env.VITE_API_ORIGIN, window.location.origin)
}

export class ApiError extends Error {
  constructor(
    readonly code: string,
    message: string,
    readonly status?: number,
    readonly executionId?: string,
    readonly data?: unknown,
  ) {
    super(message)
    this.name = 'ApiError'
  }
}

export function apiError(error: unknown): ApiError {
  if (error instanceof ApiError) return error
  if (axios.isAxiosError(error)) {
    if (error.code === 'ECONNABORTED' || error.code === 'ETIMEDOUT') {
      return new ApiError('TIMEOUT', '连接超时，请确认后端正在运行。')
    }
    const response = error.response
    if (response) {
      const { status, data, headers } = response
      const info = isObject(data) ? data : {}
      const code = typeof info.code === 'string' ? info.code : `HTTP_${status}`
      const message =
        typeof info.message === 'string' && info.message
          ? info.message
          : `请求失败（HTTP ${status}），请检查服务连接。`
      return new ApiError(code, message, status, headers['x-execution-id'], data)
    }
    return new ApiError('NETWORK', '无法连接后端，请检查服务地址和跨域设置。')
  }
  return new ApiError('INVALID_RESPONSE', '后端响应格式异常，请核对接口地址和服务版本。')
}

const client = axios.create({
  timeout: 10_000,
  headers: { Accept: 'application/json' },
  withCredentials: false,
})

// JSON 接口统一处理 HTTP 错误，保留响应头、业务错误码与恢复信息，不自动重发。
export async function request<T>(options: AxiosRequestConfig, parse: (data: unknown) => T) {
  try {
    const response = await client.request<unknown>({
      baseURL: apiOrigin() + '/api/v1',
      ...options,
      allowAbsoluteUrls: false,
    })
    return { data: parse(response.data), headers: response.headers, status: response.status }
  } catch (error) {
    if (axios.isCancel(error)) throw error
    throw apiError(error)
  }
}
