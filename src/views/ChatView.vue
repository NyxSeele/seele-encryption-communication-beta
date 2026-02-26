<script setup lang="ts">
import { onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { useChatStore } from '@/stores/chat'
import { wsService } from '@/utils/websocket'
import { cryptoService } from '@/utils/crypto'
import { userApi } from '@/api/user'
import { messageApi } from '@/api/message'
import type { MessageDTO } from '@/api/message'
import SideBar from '@/components/SideBar.vue'
import ChatWindow from '@/components/ChatWindow.vue'

const router = useRouter()
const authStore = useAuthStore()
const chatStore = useChatStore()

function handleOnlineStatus(data: any) {
  chatStore.updateFriendOnlineStatus(data.userId, data.isOnline)
}

async function handleIncomingMessage(raw: any) {
  const msgType = raw.messageType || raw.type

  if (msgType === 'READ') {
    // 接收到已读回执：receiverId 是读者（对方），标记我发给他的消息为已读
    chatStore.markMessagesRead(raw.receiverId)
    return
  }

  // FRIEND_DELETED 由 SideBar 直接处理（SideBar中有addToRecentChats方法）
  if (msgType === 'FRIEND_DELETED') {
    return
  }

  // 处理发送失败通知（删除后双方发送失败逻辑保持完全一致）
  if (msgType === 'SEND_FAILED') {
    const currentUser = authStore.user!
    if (!currentUser) return

    // friendId 始终表示“对方”的 id，无论当前我是 sender 还是 receiver
    const friendId =
      currentUser.userId === raw.senderId ? raw.receiverId : raw.senderId

    // 只有当前正在和这位好友聊天时，才在当前会话里展示失败气泡和系统提示
    if (chatStore.activeFriend?.id === friendId) {

      // 标记最后一条自己发出的消息为FAILED（保留原内容，只改状态）
      let matched = false
      for (let i = chatStore.messages.length - 1; i >= 0; i--) {
        if (chatStore.messages[i].sender.id === currentUser.userId) {
          chatStore.messages[i].sendStatus = 'FAILED'
          matched = true
          break
        }
      }

      // 如果列表中还没有这条失败的消息（例如后端只推送 SEND_FAILED 通知），本地补一条失败消息出来
      if (!matched) {
        const failedMsg: MessageDTO = {
          id: raw.messageId || Date.now(),
          sender: {
            id: currentUser.userId,
            username: currentUser.username,
            avatarUrl: currentUser.avatarUrl,
          },
          receiver: {
            id: friendId,
            username: chatStore.activeFriend.username,
            avatarUrl: chatStore.activeFriend.avatarUrl,
          },
          messageType: 'TEXT',
          content: raw.content || '消息发送失败',
          encryptedKeyForReceiver: undefined,
          encryptedKeyForSender: undefined,
          isRead: true,
          sendStatus: 'FAILED',
          fileUrl: undefined,
          fileName: undefined,
          createdAt: raw.createdAt || new Date().toISOString(),
        }
        chatStore.addMessage(failedMsg)
      }

      // 追加灰色居中系统提示（QQ风格）
      const systemMsg: MessageDTO = {
        id: Date.now(),
        sender: { id: 0, username: '', avatarUrl: '' },
        receiver: { id: 0, username: '', avatarUrl: '' },
        messageType: 'SYSTEM',
        content: '对方已不是你的好友，发送消息失败。请先添加对方为好友。',
        isRead: true,
        createdAt: new Date().toISOString(),
      }
      chatStore.addMessage(systemMsg)
    }
    return
  }
  
  // 处理撤回和删除通知
  if (raw.messageType === 'RECALL' || raw.messageType === 'DELETE') {
    const messageId = raw.messageId
    const idx = chatStore.messages.findIndex((m) => m.id === messageId)
    if (idx !== -1) {
      if (raw.messageType === 'RECALL') {
        // 撤回：更新消息内容
        chatStore.messages[idx] = {
          ...chatStore.messages[idx],
          content: '[已撤回]',
          messageType: 'TEXT',
          encryptedKeyForReceiver: undefined,
          encryptedKeyForSender: undefined,
        }
      } else {
        // 删除：从列表中移除
        chatStore.messages.splice(idx, 1)
      }
    }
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

    // 接收方正在查看该好友对话 → 自动标记已读并通知发送方
    if (isReceiver && raw.senderId === activeFriendId) {
      messageApi.markAsRead(raw.senderId)
      if (wsService.isConnected()) {
        wsService.sendReadNotice(raw.senderId, currentUser.userId)
      }
    }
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

  try {
    await chatStore.loadFriends()
  } catch (e: any) {
    if (e.response?.status === 403) {
      ElMessage.error('登录已过期，请重新登录')
      wsService.disconnect()
      await authStore.logout()
      router.push('/login')
      return
    }
  }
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
