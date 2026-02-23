<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { useChatStore } from '@/stores/chat'
import { wsService } from '@/utils/websocket'
import { cryptoService } from '@/utils/crypto'
import { userApi } from '@/api/user'
import type { MessageDTO } from '@/api/message'
import SideBar from '@/components/SideBar.vue'
import ChatWindow from '@/components/ChatWindow.vue'

const router = useRouter()
const authStore = useAuthStore()
const chatStore = useChatStore()

function handleOnlineStatus(data: any) {
  chatStore.updateFriendOnlineStatus(data.userId, data.isOnline)
}

function handleIncomingMessage(raw: any) {
  if (raw.messageType === 'READ') {
    // 接收到已读回执，更新对应好友的所有消息为已读
    chatStore.markMessagesRead(raw.senderId)
    return
  }
  const currentUser = authStore.user!

  // 保留原始密文和加密密钥，由 ChatWindow.decryptMsg 统一解密
  const msg: MessageDTO = {
    id: raw.messageId,
    sender: { id: raw.senderId, username: raw.senderUsername, avatarUrl: '' },
    receiver: { id: raw.receiverId, username: '', avatarUrl: '' },
    messageType: raw.messageType || 'TEXT',
    content: raw.content,
    encryptedKeyForReceiver: raw.encryptedKeyForReceiver,
    encryptedKeyForSender: raw.encryptedKeyForSender,
    isRead: false,
    sendStatus: 'SENT',
    fileUrl: raw.fileUrl,
    fileName: raw.fileName,
    createdAt: raw.createdAt,
  }

  const activeFriendId = chatStore.activeFriend?.id
  const isSender = raw.senderId === currentUser.userId
  const isReceiver = raw.receiverId === currentUser.userId

  // 发送方回显：我发出去的消息，对方是当前聊天好友
  // 接收方：对方发来的消息，发送方是当前聊天好友
  if (
    activeFriendId &&
    ((isSender && raw.receiverId === activeFriendId) ||
      (isReceiver && raw.senderId === activeFriendId))
  ) {
    chatStore.addMessage(msg, isReceiver ? raw.senderId : undefined)
  } else if (isReceiver) {
    // 接收方没有打开该好友对话，增加未读计数
    chatStore.incrementUnread(raw.senderId)
  }

  if (!isSender) {
    chatStore.loadUnreadCount()
  }
}

async function handleLogout() {
  try {
    await ElMessageBox.confirm('确定要退出登录吗？', '提示', { type: 'warning' })
    wsService.disconnect()
    await authStore.logout()
    router.push('/login')
  } catch {
    // cancelled
  }
}

async function ensurePrivateKey() {
  const existingKey = await cryptoService.loadPrivateKey()
  if (!existingKey) {
    const { privateKey, publicKey } = await cryptoService.generateKeyPair()
    await cryptoService.savePrivateKey(privateKey)
    try {
      await userApi.updatePublicKey(publicKey)
      if (authStore.user) {
        authStore.user.publicKey = publicKey
        localStorage.setItem('user', JSON.stringify(authStore.user))
      }
      ElMessage.info('检测到密钥丢失，已自动重新生成')
    } catch (e) {
      console.error('公钥更新失败', e)
    }
  }
}

onMounted(async () => {
  // 先确保私钥存在（处理刷新页面、换浏览器等场景）
  await ensurePrivateKey()

  await chatStore.loadFriends()
  const token = authStore.token
  const userId = authStore.user?.userId
  if (token && userId) {
    try {
      await wsService.connect(token, userId)
      wsService.onMessage(handleIncomingMessage)
      wsService.onOnlineStatus(handleOnlineStatus)
    } catch {
      ElMessage.warning('实时连接失败，消息将不会实时推送')
    }
  }
})

onUnmounted(() => {
  wsService.offMessage(handleIncomingMessage)
  wsService.offOnlineStatus(handleOnlineStatus)
})
</script>

<template>
  <div class="chat-layout">
    <SideBar @logout="handleLogout" />
    <ChatWindow />
  </div>
</template>

<style scoped>
.chat-layout {
  display: flex;
  height: 100vh;
  overflow: hidden;
  background: #f0f2f5;
}
</style>
