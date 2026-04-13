import { ref } from 'vue'
import { defineStore } from 'pinia'
import { ElMessage } from 'element-plus'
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
    data.publicKey = publicKey

    const res = await authApi.register(data)
    const authData = res.data.data
    try {
      await cryptoService.savePrivateKey(authData.userId, privateKey)
    } catch (e) {
      console.error('IndexedDB 保存私钥失败', e)
      ElMessage.error('无法将加密私钥写入本机（请关闭无痕中「阻止第三方存储」或换用普通窗口后重试）')
      throw e
    }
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
    const uid = user.value?.userId
    if (uid === undefined) return

    // 用服务端最新公钥比对，避免 localStorage 过期导致误判并删掉正确私钥
    try {
      const res = await userApi.getMe()
      const me = res.data.data
      if (user.value && me?.publicKey) {
        user.value = { ...user.value, publicKey: me.publicKey }
        localStorage.setItem('user', JSON.stringify(user.value))
      }
    } catch {
      /* 网络失败时沿用登录缓存的 publicKey */
    }

    const serverPk = user.value?.publicKey ?? null
    const hadServerPublicKey = Boolean(serverPk?.trim())
    // verifyAgainstServer=false 允许使用不匹配的旧私钥，以便解密历史消息
    const existingKey = await cryptoService.loadPrivateKey(uid, serverPk, false)
    
    if (existingKey) {
      console.log('[Auth] 已加载本地私钥，历史消息可正常解密')
      return
    }
    
    // 没有私钥时生成新的，但不覆盖服务器已有的公钥（除非服务器也没有）
    console.warn('[Auth] 未找到本地私钥，正在生成新密钥对...')
    const { privateKey, publicKey } = await cryptoService.generateKeyPair()
    
    try {
      await cryptoService.savePrivateKey(uid, privateKey)
    } catch (e) {
      console.error('IndexedDB 保存私钥失败', e)
      ElMessage.error('无法将加密私钥写入本机，端到端解密不可用。请检查浏览器存储权限或勿在无痕中禁用站点数据。')
      return
    }
    
    // 生成新私钥后必须同时更新服务器公钥，否则无法解密自己发送的消息
    try {
      await userApi.updatePublicKey(publicKey)
      if (user.value) {
        user.value = { ...user.value, publicKey }
        localStorage.setItem('user', JSON.stringify(user.value))
      }
      if (hadServerPublicKey) {
        console.warn('[Auth] 新设备登录，已生成新密钥对并更新服务器公钥。可发送新消息，但无法解密历史消息。')
        ElMessage.warning('检测到您在新设备/浏览器登录，已生成新密钥。您可以发送新消息，但无法解密此前在其他设备上的历史消息。')
      } else {
        console.log('[Auth] 已生成并上传新公钥')
      }
    } catch (e) {
      console.error('公钥更新失败', e)
      ElMessage.error('无法同步公钥到服务器，消息加密功能不可用。请检查网络后刷新页面重试。')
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
    let prevId: number | undefined = user.value?.userId
    if (prevId === undefined) {
      try {
        const raw = localStorage.getItem('user')
        if (raw) prevId = JSON.parse(raw).userId
      } catch {
        prevId = undefined
      }
    }
    if (prevId !== undefined && prevId !== authData.userId) {
      clearLocalSessionArtifacts()
      void import('./chat').then(({ useChatStore }) => {
        try {
          useChatStore().resetChatState()
        } catch {
          /* Pinia 未就绪时忽略 */
        }
      })
    }
    token.value = authData.token
    user.value = authData
    isLoggedIn.value = true
    localStorage.setItem('token', authData.token)
    localStorage.setItem('user', JSON.stringify(authData))
  }

  /** 仅清本地与账号绑定的缓存（最近聊天、自定义分组等） */
  function clearLocalSessionArtifacts() {
    localStorage.removeItem('recent_chats')
    localStorage.removeItem('custom_groups')
  }

  function clearAuth() {
    token.value = ''
    user.value = null
    isLoggedIn.value = false
    localStorage.removeItem('token')
    localStorage.removeItem('user')
    clearLocalSessionArtifacts()
    void import('./chat').then(({ useChatStore }) => {
      try {
        useChatStore().resetChatState()
      } catch {
        /* Pinia 未就绪时忽略 */
      }
    })
  }

  return { token, user, isLoggedIn, register, login, logout, setAuth, clearAuth, ensurePrivateKey }
})
