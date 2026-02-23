import { ref } from 'vue'
import { defineStore } from 'pinia'
import { authApi } from '@/api/auth'
import { userApi } from '@/api/user'
import type { RegisterData, LoginData, AuthResponse } from '@/api/auth'
import { cryptoService } from '@/utils/crypto'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string>(localStorage.getItem('token') || '')
  const user = ref<AuthResponse | null>(
    localStorage.getItem('user') ? JSON.parse(localStorage.getItem('user')!) : null,
  )

  const isLoggedIn = ref<boolean>(!!token.value)

  async function register(data: RegisterData) {
    const { privateKey, publicKey } = await cryptoService.generateKeyPair()
    cryptoService.savePrivateKey(privateKey)
    data.publicKey = publicKey

    const res = await authApi.register(data)
    const authData = res.data.data
    setAuth(authData)
    return authData
  }

  async function login(data: LoginData) {
    const res = await authApi.login(data)
    const authData = res.data.data
    setAuth(authData)

    // 登录后检测本地私钥是否存在，不存在则重新生成并更新服务器公钥
    await ensurePrivateKey()

    return authData
  }

  async function ensurePrivateKey() {
    const existingKey = await cryptoService.loadPrivateKey()
    if (!existingKey) {
      // 私钥丢失（换了浏览器或清除了数据），重新生成密钥对
      const { privateKey, publicKey } = await cryptoService.generateKeyPair()
      await cryptoService.savePrivateKey(privateKey)
      // 将新公钥同步到服务器
      try {
        await userApi.updatePublicKey(publicKey)
        // 更新本地缓存的用户信息中的公钥
        if (user.value) {
          user.value.publicKey = publicKey
          localStorage.setItem('user', JSON.stringify(user.value))
        }
      } catch (e) {
        console.error('公钥更新失败', e)
      }
    }
  }

  async function logout() {
    try {
      await authApi.logout()
    } finally {
      clearAuth()
    }
  }

  function setAuth(authData: AuthResponse) {
    token.value = authData.token
    user.value = authData
    isLoggedIn.value = true
    localStorage.setItem('token', authData.token)
    localStorage.setItem('user', JSON.stringify(authData))
  }

  function clearAuth() {
    token.value = ''
    user.value = null
    isLoggedIn.value = false
    localStorage.removeItem('token')
    localStorage.removeItem('user')
  }

  return { token, user, isLoggedIn, register, login, logout, setAuth, clearAuth }
})
