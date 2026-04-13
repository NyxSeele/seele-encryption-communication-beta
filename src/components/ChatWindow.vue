<script setup lang="ts">
import { ref, computed, nextTick, watch, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { useChatStore } from '@/stores/chat'
import { useThemeStore } from '@/stores/theme'
import { wsService } from '@/utils/websocket'
import { cryptoService, setCryptoLogger } from '@/utils/crypto'
import type { CryptoLogEntry } from '@/utils/crypto'
import { messageApi, fileApi } from '@/api/message'
import { userApi } from '@/api/user'
import type { MessageDTO } from '@/api/message'
import HistoryDialog from '@/components/HistoryDialog.vue'
import { resolveMediaUrl } from '@/utils/media'

const authStore = useAuthStore()
const chatStore = useChatStore()
const themeStore = useThemeStore()

const inputText = ref('')
const sending = ref(false)
const messagesEndRef = ref<HTMLElement | null>(null)
const decryptedCache = ref<Record<number, string>>({})
const fileInputRef = ref<HTMLInputElement | null>(null)
const imageInputRef = ref<HTMLInputElement | null>(null)
const backgroundInputRef = ref<HTMLInputElement | null>(null)
const showHistoryDialog = ref(false)
const showThemeMenu = ref(false)
const imagePreview = ref({ visible: false, url: '' })

// 加密/明文模式切换
const encryptionEnabled = ref(true)

// 气泡右键菜单
const contextMenu = ref({ visible: false, x: 0, y: 0, msg: null as MessageDTO | null })

function showContextMenu(e: MouseEvent, msg: MessageDTO) {
  e.preventDefault()
  
  // 菜单尺寸估算
  const menuWidth = 160
  const menuHeight = 120
  
  // 获取窗口尺寸
  const windowWidth = window.innerWidth
  const windowHeight = window.innerHeight
  
  // 计算菜单位置，防止超出边界
  let x = e.clientX
  let y = e.clientY
  
  // 右边界检查
  if (x + menuWidth > windowWidth) {
    x = windowWidth - menuWidth - 10
  }
  
  // 下边界检查
  if (y + menuHeight > windowHeight) {
    y = windowHeight - menuHeight - 10
  }
  
  // 左边界检查
  if (x < 10) {
    x = 10
  }
  
  // 上边界检查
  if (y < 10) {
    y = 10
  }
  
  contextMenu.value = { visible: true, x, y, msg }
}

function hideContextMenu() {
  contextMenu.value.visible = false
}

onMounted(() => { document.addEventListener('click', hideContextMenu) })
onUnmounted(() => { document.removeEventListener('click', hideContextMenu) })

async function handleRecall() {
  const msg = contextMenu.value.msg
  hideContextMenu()
  if (!msg) return

  // 2分钟撤回时限校验
  const msgTime = new Date(msg.createdAt).getTime()
  const now = Date.now()
  if (now - msgTime > 2 * 60 * 1000) {
    ElMessage.warning('消息发送已超过2分钟，无法撤回')
    return
  }

  try {
    await messageApi.recall(msg.id)
    // WebSocket 会自动广播撤回通知，无需本地更新
    ElMessage.success('消息已撤回')
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || '撤回失败')
  }
}

async function handleDelete() {
  const msg = contextMenu.value.msg
  hideContextMenu()
  if (!msg) return
  try {
    await ElMessageBox.confirm('确定删除这条消息？删除后不可恢复。', '删除消息', { type: 'warning' })
    await messageApi.delete(msg.id)
    // WebSocket 会自动广播删除通知，无需本地更新
    ElMessage.success('消息已删除')
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e.response?.data?.message || '删除失败')
  }
}

async function handleViewCrypto() {
  const msg = contextMenu.value.msg
  hideContextMenu()
  if (!msg) return
  showCryptoPanel.value = true
  await decryptMsg(msg, true)
}

// 加解密可视化面板
const showCryptoPanel = ref(false)
const cryptoLogs = ref<CryptoLogEntry[]>([])
const cryptoPanelTitle = ref('')

function startCryptoLog(title: string, forceOpen = false) {
  cryptoLogs.value = []
  cryptoPanelTitle.value = title
  if (forceOpen) showCryptoPanel.value = true
  setCryptoLogger((entry) => {
    cryptoLogs.value.push(entry)
  })
}

function stopCryptoLog() {
  setCryptoLogger(null)
}

const currentUserId = computed(() => authStore.user?.userId)

async function decryptMsg(msg: MessageDTO, showLog = false): Promise<string> {
  // showLog 模式：只有面板已打开时才更新内容，不强制弹出
  const panelOpen = showCryptoPanel.value
  const isSender = msg.sender.id === currentUserId.value

  // 图片/文件消息：面板展示文件信息而非解密过程
  if (msg.messageType === 'IMAGE' || msg.messageType === 'FILE') {
    if (showLog && panelOpen) {
      cryptoPanelTitle.value = msg.messageType === 'IMAGE' ? '🖼️ 图片消息' : '📎 文件消息'
      setCryptoLogger(null)
      cryptoLogs.value = [
        { step: 1, label: '消息类型', value: msg.messageType, type: 'info' },
        { step: 2, label: '文件名', value: msg.fileName || '未知', type: 'plain' },
        { step: 3, label: '文件地址', value: msg.fileUrl || '未知', type: 'info' },
        { step: 4, label: '说明', value: '文件/图片消息不经过端到端加密，直接存储于服务器', type: 'info' },
      ]
    }
    return msg.content
  }

  const cached = decryptedCache.value[msg.id]
  // showLog 时即使有缓存也要重新展示解密过程
  if (cached !== undefined && !showLog) return cached

  // 没有加密密钥说明是明文消息，直接返回
  // 或者是发送失败的消息（后端设置encryptedKey=null，content为原文）
  if (!msg.encryptedKeyForReceiver && !msg.encryptedKeyForSender) {
    if (showLog && panelOpen) {
      const title = msg.sendStatus === 'FAILED' ? '❌ 发送失败的消息' : '📝 明文消息'
      cryptoPanelTitle.value = title
      setCryptoLogger(null)
      cryptoLogs.value = [{ step: 1, label: '消息内容（未加密）', value: msg.content, type: 'plain' }]
    }
    return msg.content
  }

  const uid = authStore.user?.userId
  if (uid === undefined) return '[私钥未找到]'
  // 传入当前用户公钥用于私钥校验，但verifyAgainstServer=false允许解密历史消息
  const serverPk = authStore.user?.publicKey || null
  const privateKey = await cryptoService.loadPrivateKey(uid, serverPk, false)
  if (!privateKey) return '[私钥未找到]'

  // 我是发送方用 encryptedKeyForSender，我是接收方用 encryptedKeyForReceiver
  // 问题3修复：发送方点击对方消息时，没有 encryptedKeyForSender，不展示加解密
  const encryptedKey = isSender ? msg.encryptedKeyForSender : msg.encryptedKeyForReceiver
  if (!encryptedKey) {
    if (showLog && panelOpen) {
      cryptoPanelTitle.value = '⚠️ 无法查看'
      setCryptoLogger(null)
      cryptoLogs.value = [{ step: 1, label: '说明', value: isSender ? '这是对方发送的消息，发送方无法查看对方消息的解密过程' : '密钥缺失，无法解密', type: 'info' }]
    }
    return cached ?? '[密钥缺失]'
  }

  try {
    const doLog = showLog && panelOpen
    if (doLog) {
      // 同步写入初始状态，确保面板立即有内容
      cryptoPanelTitle.value = isSender ? '📤 发送方查看自己消息的解密过程' : '🔓 消息解密过程'
      setCryptoLogger((entry) => { cryptoLogs.value = [...cryptoLogs.value, entry] })
      cryptoLogs.value = []
    }
    const plain = await cryptoService.decryptMessage(msg.content, encryptedKey, privateKey, doLog)
    if (doLog) stopCryptoLog()
    decryptedCache.value[msg.id] = plain
    return plain
  } catch (e) {
    stopCryptoLog()
    console.error('解密失败', e, { isSender, encryptedKey: encryptedKey?.substring(0, 20) })
    return '[无法解密]'
  }
}

const decryptedMessages = ref<Array<{ msg: MessageDTO; text: string }>>([])

async function refreshDecrypted() {
  const results = []
  for (const msg of chatStore.messages) {
    const text = await decryptMsg(msg)
    // 存储浅拷贝，确保与 store 中的对象是不同引用，这样 isRead 变化时才能检测到
    results.push({ msg: { ...msg }, text })
  }
  decryptedMessages.value = results
  await nextTick()
  scrollToBottom()
}

// 监听消息数量变化（新消息到来 / 删除）—— 重新解密并渲染
watch(
  () => chatStore.messages.length,
  () => {
    refreshDecrypted()
  },
)

// 监听消息内容变化（isRead、撤回等）—— 同步更新 decryptedMessages
watch(
  () => chatStore.messages.map((m) => `${m.id}:${m.isRead}:${m.content}`),
  () => {
    chatStore.messages.forEach((msg, i) => {
      const item = decryptedMessages.value[i]
      if (item && item.msg.id === msg.id) {
        const contentChanged = item.msg.content !== msg.content
        if (item.msg.isRead !== msg.isRead || contentChanged) {
          item.msg = { ...msg }
          if (contentChanged) {
            delete decryptedCache.value[msg.id]
            decryptMsg(msg).then((text) => { item.text = text })
          }
        }
      }
    })
  },
)

watch(
  () => chatStore.activeFriend,
  () => {
    decryptedCache.value = {}
    refreshDecrypted()
  },
)

function scrollToBottom() {
  messagesEndRef.value?.scrollIntoView({ behavior: 'smooth' })
}

async function sendMessage() {
  const text = inputText.value.trim()
  if (!text || !chatStore.activeFriend || sending.value) return

  const friend = chatStore.activeFriend
  const myPublicKey = authStore.user?.publicKey

  // 好友公钥可能在好友列表中为空，实时获取
  let friendPublicKey = friend.publicKey
  if (!friendPublicKey) {
    try {
      const res = await userApi.getById(friend.id)
      friendPublicKey = res.data.data.publicKey
      friend.publicKey = friendPublicKey
    } catch {
      ElMessage.error('无法获取好友公钥，消息发送失败')
      return
    }
  }

  sending.value = true
  inputText.value = ''
  // 保存原文到store，用于发送失败时显示
  chatStore.lastSentPlainText = text

  try {
    let content = text
    let encryptedKeyForReceiver: string | undefined
    let encryptedKeyForSender: string | undefined

    // 只有加密模式且双方都有公钥时才加密
    if (encryptionEnabled.value && myPublicKey && friendPublicKey) {
      if (showCryptoPanel.value) {
        startCryptoLog('🔒 消息加密过程', false)
      }
      const encrypted = await cryptoService.encryptMessage(text, friendPublicKey, myPublicKey)
      stopCryptoLog()
      content = encrypted.ciphertext
      encryptedKeyForReceiver = encrypted.encryptedKeyForReceiver
      encryptedKeyForSender = encrypted.encryptedKeyForSender
    }
    // 明文模式：content 保持原文，不传 encryptedKey

    if (wsService.isConnected()) {
      wsService.sendMessage({
        receiverId: friend.id,
        content,
        messageType: 'TEXT',
        encryptedKeyForReceiver,
        encryptedKeyForSender,
      })
    } else {
      const res = await messageApi.send({
        receiverId: friend.id,
        content,
        messageType: 'TEXT',
        encryptedKeyForReceiver,
        encryptedKeyForSender,
      })
      chatStore.addMessage(res.data.data)
    }
  } catch (e: any) {
    const errMsg: string = e?.response?.data?.message || e?.message || ''
    const isNotFriend =
      errMsg.includes('不是你的好友') ||
      errMsg.includes('已不是你的好友') ||
      e?.response?.status === 403

    const currentUser = authStore.user

    // WebSocket 未连上、走 HTTP 且后端返回“不是好友”时，本地也模拟一条失败消息 + 灰色提示
    if (isNotFriend && currentUser && chatStore.activeFriend) {
      const failedMsg: MessageDTO = {
        id: Date.now(),
        sender: {
          id: currentUser.userId,
          username: currentUser.username,
          avatarUrl: currentUser.avatarUrl,
        },
        receiver: {
          id: chatStore.activeFriend.id,
          username: chatStore.activeFriend.username,
          avatarUrl: chatStore.activeFriend.avatarUrl,
        },
        messageType: 'TEXT',
        content: text,
        encryptedKeyForReceiver: undefined,
        encryptedKeyForSender: undefined,
        isRead: true,
        sendStatus: 'FAILED',
        fileUrl: '',
        fileName: '',
        createdAt: new Date().toISOString(),
      }
      chatStore.addMessage(failedMsg)

      const systemMsg: MessageDTO = {
        id: Date.now() + 1,
        sender: { id: 0, username: '', avatarUrl: '' },
        receiver: { id: 0, username: '', avatarUrl: '' },
        messageType: 'SYSTEM',
        content: '对方已不是你的好友，发送消息失败。请先添加对方为好友。',
        encryptedKeyForReceiver: undefined,
        encryptedKeyForSender: undefined,
        isRead: true,
        sendStatus: 'SENT',
        fileUrl: '',
        fileName: '',
        createdAt: new Date().toISOString(),
      }
      chatStore.addMessage(systemMsg)
    } else {
      ElMessage.error(errMsg || '发送失败')
      // 回填输入框，避免内容丢失
      inputText.value = text
    }
  } finally {
    sending.value = false
  }
}

/** 气泡区头像：历史接口/Ws 常缺对方 avatarUrl，用当前会话好友补全；相对路径走本站代理 */
function bubbleAvatarOther(msg: MessageDTO): string | undefined {
  let raw: string | undefined
  if (msg.sender.id === currentUserId.value) raw = authStore.user?.avatarUrl || undefined
  else if (chatStore.activeFriend?.id === msg.sender.id) {
    raw = chatStore.activeFriend.avatarUrl || msg.sender.avatarUrl || undefined
  } else raw = msg.sender.avatarUrl || undefined
  return resolveMediaUrl(raw)
}

function formatTime(dateStr: string) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  const now = new Date()
  const isToday = d.toDateString() === now.toDateString()
  if (isToday) {
    return d.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
  }
  return d.toLocaleDateString('zh-CN', { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit' })
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendMessage()
  }
}

function toggleTheme() {
  themeStore.setTheme(themeStore.themeMode === 'white' ? 'dark' : 'white')
}

function selectBackgroundImage() {
  backgroundInputRef.value?.click()
}

async function handleBackgroundUpload(e: Event) {
  const target = e.target as HTMLInputElement
  const file = target.files?.[0]
  if (!file) return
  
  if (!file.type.startsWith('image/')) {
    ElMessage.error('请选择图片文件')
    return
  }
  
  try {
    const res = await fileApi.upload(file)
    const url = res.data.data
    themeStore.setBackground(url)
    ElMessage.success('背景设置成功')
  } catch {
    ElMessage.error('背景上传失败')
  } finally {
    target.value = ''
  }
}

function clearBackground() {
  themeStore.clearBackground()
  ElMessage.success('已清除自定义背景')
}

function handleImageDblClick(url: string) {
  imagePreview.value = { visible: true, url: resolveMediaUrl(url) || '' }
}

function handleFileDblClick(url: string) {
  const fullUrl = resolveMediaUrl(url)
  if (fullUrl) {
    window.open(fullUrl, '_blank')
  }
}

async function sendFile(file: File, type: 'IMAGE' | 'FILE') {
  if (!chatStore.activeFriend) return
  const friend = chatStore.activeFriend

  try {
    ElMessage.info('文件上传中...')
    const res = await fileApi.upload(file)
    const fileUrl = res.data.data

    wsService.sendMessage({
      receiverId: friend.id,
      content: file.name,
      messageType: type,
      fileUrl,
      fileName: file.name,
    })
  } catch {
    ElMessage.error('文件上传失败')
  }
}

function onImageSelected(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0]
  if (file) sendFile(file, 'IMAGE')
  ;(e.target as HTMLInputElement).value = ''
}

function onFileSelected(e: Event) {
  const file = (e.target as HTMLInputElement).files?.[0]
  if (file) sendFile(file, 'FILE')
  ;(e.target as HTMLInputElement).value = ''
}
</script>

<template>
  <div class="chat-window">
    <!-- 无选中好友时的占位 -->
    <div v-if="!chatStore.activeFriend" class="empty-state">
      <div class="empty-icon">💬</div>
      <h2>选择一个好友开始聊天</h2>
      <p>所有消息均经过端到端加密保护</p>
    </div>

    <!-- 聊天区域 -->
    <template v-else>
      <div 
        class="chat-container-with-bg"
        :class="themeStore.themeMode"
        :style="themeStore.customBackground ? { backgroundImage: `url(${resolveMediaUrl(themeStore.customBackground)})`, backgroundSize: 'cover', backgroundPosition: 'center' } : {}"
      >
      <!-- 顶部栏 -->
      <div class="chat-header">
        <div class="chat-header-info">
          <el-avatar :size="56" :src="resolveMediaUrl(chatStore.activeFriend.avatarUrl)" class="header-avatar">
            {{ chatStore.activeFriend.username.charAt(0).toUpperCase() }}
          </el-avatar>
          <div>
            <div class="header-name-row">
              <span class="header-name">{{ chatStore.activeFriend.username }}</span>
              <span v-if="chatStore.activeFriend.signature" class="header-signature">
                {{ chatStore.activeFriend.signature }}
              </span>
            </div>
            <div class="header-status" :class="chatStore.activeFriend.isOnline ? 'online' : 'offline'">
              {{ chatStore.activeFriend.isOnline ? '在线' : '离线' }}
            </div>
          </div>
        </div>
        <div class="chat-header-right">
          <el-tooltip :content="encryptionEnabled ? '当前：端到端加密模式（点击切换）' : '当前：明文模式（点击切换）'">
            <el-switch
              v-model="encryptionEnabled"
              :active-text="'🔒 加密'"
              :inactive-text="'🔓 明文'"
              active-color="#52b788"
              inactive-color="#e76f51"
              style="margin-right: 8px"
            />
          </el-tooltip>
          <el-tag :type="encryptionEnabled ? 'success' : 'danger'" size="small" effect="plain">
            {{ encryptionEnabled ? '🔒 端到端加密' : '🔓 明文传输' }}
          </el-tag>
          <el-dropdown trigger="click" @command="(cmd: string) => { if (cmd === 'theme') toggleTheme(); else if (cmd === 'bg') selectBackgroundImage(); else if (cmd === 'clear') clearBackground() }">
            <el-button size="small" style="margin-left: 8px">🎨 主题</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="theme">
                  {{ themeStore.themeMode === 'white' ? '🌙 切换到暗色主题' : '☀️ 切换到白色主题' }}
                </el-dropdown-item>
                <el-dropdown-item command="bg">🖼️ 设置聊天背景</el-dropdown-item>
                <el-dropdown-item command="clear" v-if="themeStore.customBackground">🗑️ 清除背景</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
          <el-tooltip content="查看历史消息">
            <el-button size="small" @click="showHistoryDialog = true">历史消息</el-button>
          </el-tooltip>
        </div>
      </div>

      <!-- 消息列表 -->
      <div class="messages-container">
        <div v-if="decryptedMessages.length === 0" class="no-messages">
          <p>暂无消息，发送第一条加密消息吧 🔐</p>
        </div>

        <template v-for="item in decryptedMessages" :key="item.msg.id">
          <!-- 系统提示消息（居中灰色，QQ风格） -->
          <div v-if="item.msg.messageType === 'SYSTEM'" class="system-message">
            {{ item.text }}
          </div>

          <!-- 普通消息 -->
          <div v-else class="message-row" :class="{ 'is-mine': item.msg.sender.id === currentUserId }">
            <!-- 发送方头像 -->
                       <el-avatar
              v-if="item.msg.sender.id === currentUserId"
              :size="54"
              :src="resolveMediaUrl(authStore.user?.avatarUrl)"
              class="msg-avatar mine"
            >
              {{ authStore.user?.username?.charAt(0).toUpperCase() }}
            </el-avatar>

            <!-- 接收方头像 -->
            <el-avatar
              v-if="item.msg.sender.id !== currentUserId"
              :size="54"
              :src="bubbleAvatarOther(item.msg) || undefined"
              class="msg-avatar other"
            >
              {{ item.msg.sender.username.charAt(0).toUpperCase() }}
            </el-avatar>

            <div class="message-bubble-wrap">
              <div class="bubble-row">
                <span v-if="item.msg.sendStatus === 'FAILED'" class="msg-failed-icon" title="发送失败">
                  <svg width="20" height="20" viewBox="0 0 20 20"><circle cx="10" cy="10" r="10" fill="#f56c6c"/><text x="10" y="15" text-anchor="middle" fill="white" font-size="14" font-weight="bold">!</text></svg>
                </span>
                <!-- 图片消息：单张不显示气泡，直接显示图片 -->
                <template v-if="item.msg.messageType === 'IMAGE'">
                  <img 
                    :src="resolveMediaUrl(item.msg.fileUrl)" 
                    class="msg-image-standalone" 
                    alt="图片"
                    @dblclick="handleImageDblClick(item.msg.fileUrl)"
                    @contextmenu.prevent="showContextMenu($event, item.msg)"
                  />
                </template>
                <!-- 文件消息：单张不显示气泡，直接显示文件 -->
                <template v-else-if="item.msg.messageType === 'FILE'">
                  <div 
                    class="file-standalone"
                    @dblclick="handleFileDblClick(item.msg.fileUrl)"
                    @contextmenu.prevent="showContextMenu($event, item.msg)"
                  >
                    <span class="file-icon">📎</span>
                    <span class="file-name">{{ item.msg.fileName || '文件' }}</span>
                  </div>
                </template>
                <!-- 文本消息：显示气泡 -->
                <div
                  v-else
                  class="message-bubble"
                  :class="[item.msg.sender.id === currentUserId ? 'mine' : 'other']"
                  @contextmenu.prevent="showContextMenu($event, item.msg)"
                >
                  {{ item.text }}
                </div>
              </div>
              <div class="message-meta">
                <span class="msg-time">{{ formatTime(item.msg.createdAt) }}</span>
                <span
                  v-if="item.msg.encryptedKeyForReceiver || item.msg.encryptedKeyForSender"
                  class="msg-encrypt-tag encrypted"
                >
                  🔒
                </span>
                <span
                  v-if="item.msg.sender.id === currentUserId"
                  class="msg-status"
                  :class="item.msg.isRead ? 'is-read' : ''"
                >
                  {{ item.msg.isRead ? '✓✓ 已读' : '✓ 已发送' }}
                </span>
              </div>
            </div>
          </div>
        </template>

        <div ref="messagesEndRef" />
      </div>

      <!-- 右键菜单 -->
      <teleport to="body">
        <div
          v-if="contextMenu.visible"
          class="ctx-menu"
          :style="{ left: contextMenu.x + 'px', top: contextMenu.y + 'px' }"
          @click.stop
        >
          <div class="ctx-item" @click="handleViewCrypto">
            <span class="ctx-icon">{{ (contextMenu.msg?.encryptedKeyForReceiver || contextMenu.msg?.encryptedKeyForSender) ? '🔐' : '📝' }}</span>
            {{ (contextMenu.msg?.encryptedKeyForReceiver || contextMenu.msg?.encryptedKeyForSender) ? '查看加解密详情' : '查看消息详情（明文）' }}
          </div>
          <div class="ctx-divider" />
          <template v-if="contextMenu.msg?.sender.id === currentUserId">
            <div class="ctx-item" @click="handleRecall">
              <span class="ctx-icon">↩️</span> 撤回
            </div>
          </template>
          <div class="ctx-item danger" @click="handleDelete">
            <span class="ctx-icon">🗑️</span> 删除
          </div>
        </div>
      </teleport>

      <!-- 输入区域 -->
      <div class="input-area">
        <!-- 隐藏的文件选择器 -->
        <input
          ref="imageInputRef"
          type="file"
          accept="image/*"
          style="display:none"
          @change="onImageSelected"
        />
        <input
          ref="fileInputRef"
          type="file"
          style="display:none"
          @change="onFileSelected"
        />
        <input
          ref="backgroundInputRef"
          type="file"
          accept="image/*"
          style="display:none"
          @change="handleBackgroundUpload"
        />
        <div class="input-toolbar">
          <el-tooltip content="发送图片">
            <el-button :icon="'Picture'" link size="small" @click="imageInputRef?.click()" />
          </el-tooltip>
          <el-tooltip content="发送文件">
            <el-button :icon="'Paperclip'" link size="small" @click="fileInputRef?.click()" />
          </el-tooltip>
          <span class="encrypt-hint" :class="{ 'plaintext-hint': !encryptionEnabled }">
            {{ encryptionEnabled ? '🔒 消息将被加密发送' : '🔓 消息将以明文发送（不安全）' }}
          </span>
        </div>
        <div class="input-row">
          <el-input
            v-model="inputText"
            type="textarea"
            :rows="3"
            placeholder="输入消息，Enter 发送，Shift+Enter 换行"
            resize="none"
            @keydown="handleKeydown"
          />
          <el-button
            type="primary"
            :loading="sending"
            class="send-btn"
            @click="sendMessage"
          >
            发送
          </el-button>
        </div>
      </div>
      </div>

      <!-- 历史消息弹窗 -->
      <HistoryDialog
        v-if="showHistoryDialog"
        :friend-id="chatStore.activeFriend.id"
        :friend-name="chatStore.activeFriend.username"
        :friend-avatar-url="chatStore.activeFriend.avatarUrl"
        @close="showHistoryDialog = false"
      />

      <!-- 图片预览对话框 -->
      <div v-if="imagePreview.visible" class="image-preview-overlay" @click="imagePreview.visible = false">
        <img :src="imagePreview.url" class="image-preview-img" alt="预览" @click.stop />
      </div>

      <!-- 加解密可视化面板（右侧滑出覆盖层） -->
      <transition name="panel-slide">
        <div v-if="showCryptoPanel" class="crypto-panel">
          <div class="crypto-panel-header">
            <span class="crypto-panel-title">{{ cryptoPanelTitle }}</span>
            <el-button :icon="'Close'" link size="small" @click="showCryptoPanel = false" />
          </div>
          <div class="crypto-panel-body">
            <div v-if="cryptoLogs.length === 0" class="crypto-loading">
              <span>⏳ 等待加解密操作...</span>
              <p class="crypto-hint">发送消息或点击消息气泡查看加解密过程</p>
            </div>
            <div v-for="entry in cryptoLogs" :key="entry.step" class="crypto-step">
              <div class="crypto-step-header">
                <span class="step-badge">{{ entry.step }}</span>
                <span class="step-label">{{ entry.label }}</span>
              </div>
              <div class="crypto-step-value" :class="'type-' + entry.type">
                <code>{{ entry.value }}</code>
              </div>
            </div>
          </div>
          <div class="crypto-panel-footer">
            <span class="crypto-algo">🔐 RSA-OAEP 2048 + AES-GCM 256 端到端加密</span>
          </div>
        </div>
      </transition>
    </template>
  </div>
</template>

<style scoped>
.chat-window {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: white;
  overflow: hidden;
  position: relative;
}

.empty-state {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: #aaa;
  gap: 12px;
}

.empty-icon {
  font-size: 64px;
}

.empty-state h2 {
  font-size: 20px;
  color: #555;
}

.empty-state p {
  font-size: 14px;
  color: #aaa;
}

.chat-header {
  padding: 14px 20px;
  border-bottom: 1px solid #f0f0f0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: rgba(255, 255, 255, 0.7);
  backdrop-filter: blur(5px);
  -webkit-backdrop-filter: blur(5px);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.04);
}

.chat-header-info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.header-avatar {
  background: linear-gradient(135deg, #f093fb, #f5576c);
  color: white;
  font-weight: 700;
}

.header-name-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.header-name {
  font-size: 22px;
  font-weight: 600;
  color: #1a1a2e;
}

.header-signature {
  font-size: 11px;
  color: #333;
  max-width: 300px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.header-status {
  font-size: 12px;
}

.header-status.online {
  color: #67c23a;
}

.header-status.offline {
  color: #aaa;
}

.chat-container-with-bg {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #f8f9fb;
  transition: background 0.3s;
}

.chat-container-with-bg.dark {
  background: #1a1a1a;
}

.chat-container-with-bg.dark .messages-container {
  background: rgba(26, 26, 26, 0.6);
  backdrop-filter: blur(5px);
  -webkit-backdrop-filter: blur(5px);
}

.chat-container-with-bg.dark .chat-header {
  background: rgba(40, 40, 40, 0.7);
  backdrop-filter: blur(5px);
  -webkit-backdrop-filter: blur(5px);
  border-bottom-color: #3a3a3a;
}

.chat-container-with-bg.dark .header-name {
  color: #e8e8e8;
}

.chat-container-with-bg.dark .header-signature {
  color: #b0b0b0;
}

.chat-container-with-bg.dark .input-area {
  background: rgba(40, 40, 40, 0.7);
  backdrop-filter: blur(5px);
  -webkit-backdrop-filter: blur(5px);
  border-top-color: #3a3a3a;
}

.messages-container {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: transparent;
}

.chat-container-with-bg.dark .messages-container {
  background: #1a1a1a;
}

.no-messages {
  text-align: center;
  color: #bbb;
  margin-top: 40px;
  font-size: 14px;
}

.message-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.message-row.is-mine {
  flex-direction: row-reverse;
}

.msg-avatar {
  flex-shrink: 0;
}

.msg-avatar.other {
  background: linear-gradient(135deg, #4facfe, #00f2fe);
  color: white;
  font-weight: 700;
}

.msg-avatar.mine {
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: white;
  font-weight: 700;
}

.message-bubble-wrap {
  max-width: 60%;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.message-row.is-mine .message-bubble-wrap {
  align-items: flex-end;
}

.bubble-row {
  display: flex;
  align-items: center;
  gap: 6px;
}

.msg-failed-icon {
  flex-shrink: 0;
  cursor: pointer;
  display: flex;
  align-items: center;
  line-height: 1;
}

.system-message {
  text-align: center;
  color: #999;
  font-size: 12px;
  padding: 6px 0;
  line-height: 1.6;
}

.message-bubble {
  padding: 10px 14px;
  border-radius: 16px;
  font-size: 14px;
  line-height: 1.5;
  word-break: break-word;
}

.message-bubble.other {
  background: white;
  color: #333;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
}

.message-bubble.mine {
  background: #1890ff;
  color: white;
  border-bottom-right-radius: 4px;
}

.message-meta {
  display: flex;
  gap: 6px;
  align-items: center;
}

.msg-time {
  font-size: 11px;
  color: #bbb;
}

.msg-encrypt-tag {
  font-size: 10px;
}

.msg-encrypt-tag.encrypted {
  color: #52b788;
}

.msg-encrypt-tag.plaintext {
  color: #e76f51;
}

.msg-status {
  font-size: 11px;
  color: #bbb;
}

.msg-status.is-read {
  color: #67c23a;
}

.msg-image-standalone {
  max-width: 300px;
  max-height: 300px;
  border-radius: 12px;
  display: block;
  cursor: pointer;
  transition: transform 0.2s, box-shadow 0.2s;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}

.msg-image-standalone:hover {
  transform: scale(1.02);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.15);
}

.file-standalone {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px;
  background: white;
  border-radius: 12px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
  cursor: pointer;
  transition: all 0.2s;
  max-width: 300px;
}

.file-standalone:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.15);
}

.message-row.is-mine .file-standalone {
  background: #1890ff;
  color: white;
}

.file-icon {
  font-size: 24px;
  flex-shrink: 0;
}

.file-name {
  font-size: 14px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.msg-image {
  max-width: 200px;
  border-radius: 8px;
}

.file-link {
  color: inherit;
  text-decoration: underline;
}

.image-preview-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.9);
  z-index: 2000;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}

.image-preview-img {
  max-width: 90vw;
  max-height: 90vh;
  object-fit: contain;
  cursor: default;
}

.input-area {
  border-top: 1px solid #f0f0f0;
  background: rgba(255, 255, 255, 0.7);
  backdrop-filter: blur(5px);
  -webkit-backdrop-filter: blur(5px);
  padding: 12px 16px 16px;
}

.input-toolbar {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 8px;
}

.encrypt-hint {
  margin-left: auto;
  font-size: 11px;
  color: #67c23a;
}

.plaintext-hint {
  color: #e76f51;
  font-weight: 600;
}

.input-row {
  display: flex;
  gap: 10px;
  align-items: flex-end;
}

.input-row .el-textarea {
  flex: 1;
}

.send-btn {
  height: 72px;
  width: 72px;
  border-radius: 10px;
}

/* ===== 加解密可视化面板 ===== */
.crypto-panel {
  position: absolute;
  top: 0;
  right: 0;
  width: 360px;
  height: 100%;
  background: #0f1117;
  border-left: 2px solid #2d6a4f;
  display: flex;
  flex-direction: column;
  z-index: 100;
  box-shadow: -4px 0 20px rgba(0, 0, 0, 0.3);
}

.crypto-panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  background: #1a1f2e;
  border-bottom: 1px solid #2d6a4f;
}

.crypto-panel-title {
  font-size: 14px;
  font-weight: 700;
  color: #52b788;
  letter-spacing: 0.5px;
}

.crypto-panel-body {
  flex: 1;
  overflow-y: auto;
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.crypto-loading {
  text-align: center;
  padding: 40px 20px;
  color: #52b788;
  font-size: 14px;
}

.crypto-hint {
  font-size: 12px;
  color: #555;
  margin-top: 8px;
}

.crypto-step {
  background: #1a1f2e;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid #2a2f3e;
}

.crypto-step-header {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: #1e2535;
  border-bottom: 1px solid #2a2f3e;
}

.step-badge {
  background: #2d6a4f;
  color: #b7e4c7;
  font-size: 11px;
  font-weight: 700;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.step-label {
  font-size: 12px;
  color: #a8b2c8;
  font-weight: 500;
}

.crypto-step-value {
  padding: 8px 12px;
}

.crypto-step-value code {
  font-family: 'Courier New', monospace;
  font-size: 11px;
  word-break: break-all;
  line-height: 1.6;
  display: block;
}

.type-plain code {
  color: #95d5b2;
}

.type-key code {
  color: #ffd166;
}

.type-cipher code {
  color: #ef476f;
}

.type-info code {
  color: #8ecae6;
}

.crypto-panel-footer {
  padding: 10px 16px;
  background: #1a1f2e;
  border-top: 1px solid #2d6a4f;
}

.crypto-algo {
  font-size: 11px;
  color: #52b788;
}

/* 面板滑入动画 */
.panel-slide-enter-active,
.panel-slide-leave-active {
  transition: transform 0.3s ease;
}

.panel-slide-enter-from,
.panel-slide-leave-to {
  transform: translateX(100%);
}

/* chat-window 需要 relative 定位支持面板绝对定位 */

/* 右键菜单 - teleport 到 body，需要 :global */
:global(.ctx-menu) {
  position: fixed;
  z-index: 9999;
  background: white;
  border-radius: 4px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  padding: 3px 0;
  min-width: 100px;
  border: 1px solid #e8e8e8;
  animation: ctx-fade 0.1s ease;
}

@keyframes ctx-fade {
  from { opacity: 0; transform: scale(0.95); }
  to   { opacity: 1; transform: scale(1); }
}

:global(.ctx-item) {
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 5px 10px;
  font-size: 12px;
  color: #333;
  cursor: pointer;
  transition: background 0.15s;
  line-height: 1.4;
}

:global(.ctx-item:hover) {
  background: #f5f7fa;
}

:global(.ctx-item.danger) {
  color: #f56c6c;
}

:global(.ctx-item.danger:hover) {
  background: #fff0f0;
}

:global(.ctx-icon) {
  font-size: 12px;
  width: 14px;
  text-align: center;
}

:global(.ctx-divider) {
  height: 1px;
  background: #f0f0f0;
  margin: 2px 0;
}
</style>
