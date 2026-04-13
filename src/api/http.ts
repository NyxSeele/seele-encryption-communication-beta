import axios from 'axios'
import router from '@/router'

const http = axios.create({
  baseURL: '/',
  timeout: 10000,
})

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('token')
  if (token) {
    config.headers.Authorization = `Bearer ${token}`
  }
  return config
})

/**
 * 仅对 401 做全局清会话 + 跳转登录。
 * 403 多为业务拒绝（非好友、无权限等），若也清会话会导致：
 * - ensurePrivateKey 里 getMe/updatePublicKey 返回 403 时误登出
 * - 用户仍停在 /chat，但 user/token 已被清空 → IndexedDB 来不及写入或解密显示「私钥未找到」
 */
http.interceptors.response.use(
  (response) => response,
  (error) => {
    const status = error.response?.status

    if (status === 401) {
      void import('@/stores/auth').then(({ useAuthStore }) => {
        try {
          useAuthStore().clearAuth()
        } catch {
          localStorage.removeItem('token')
          localStorage.removeItem('user')
          localStorage.removeItem('recent_chats')
          localStorage.removeItem('custom_groups')
        }
        router.replace('/login').catch(() => {})
      })
    }
    return Promise.reject(error)
  },
)

export default http
