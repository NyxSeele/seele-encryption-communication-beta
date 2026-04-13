import { ref } from 'vue'
import { defineStore } from 'pinia'
import { friendApi } from '@/api/friend'
import { messageApi } from '@/api/message'
import { wsService } from '@/utils/websocket'
import type { UserDTO } from '@/api/user'
import type { MessageDTO } from '@/api/message'

export const useChatStore = defineStore('chat', () => {
  const friends = ref<UserDTO[]>([])
  const activeFriend = ref<UserDTO | null>(null)
  const messages = ref<MessageDTO[]>([])
  const unreadCount = ref<number>(0)
  // 每个好友的未读消息数 { [friendId]: count }
  const friendUnreadCounts = ref<Record<number, number>>({})
  // 保存最近发送的原文消息，用于发送失败时显示
  const lastSentPlainText = ref('')

  async function loadFriends() {
    const res = await friendApi.getList()
    friends.value = res.data.data
    // 同步更新activeFriend的数据（头像、用户名等可能已变更）
    if (activeFriend.value) {
      const updated = friends.value.find(f => f.id === activeFriend.value!.id)
      if (updated) {
        activeFriend.value = { ...updated }
      }
    }
  }

  async function selectFriend(friend: UserDTO) {
    activeFriend.value = friend
    // 清除该好友的未读计数
    friendUnreadCounts.value[friend.id] = 0
    try {
      await loadMessages(friend.id)
    } catch {
      // 非好友或其他错误，消息列表可能为空
      messages.value = []
    }
    try {
      await messageApi.markAsRead(friend.id)
      // 通过 WebSocket 发送已读通知，让对方实时看到已读状态
      // senderId: 好友（原消息发送方），receiverId: 当前用户（消息接收方）
      if (wsService.isConnected()) {
        const currentUserId = JSON.parse(localStorage.getItem('user') || '{}').userId
        wsService.sendReadNotice(friend.id, currentUserId)
      }
    } catch {
      // 非好友关系时标记已读可能失败，忽略
    }
  }

  async function loadMessages(friendId: number) {
    const res = await messageApi.getConversation(friendId)
    messages.value = res.data.data
  }

  function addMessage(msg: MessageDTO, fromFriendId?: number) {
    messages.value.push(msg)
    // 如果是对方发来的消息，且当前没有打开该好友的对话，则增加未读计数
    if (fromFriendId && activeFriend.value?.id !== fromFriendId) {
      incrementUnread(fromFriendId)
    }
  }

  function incrementUnread(friendId: number) {
    // 用展开赋值确保 Vue 能检测到新属性的添加
    friendUnreadCounts.value = {
      ...friendUnreadCounts.value,
      [friendId]: (friendUnreadCounts.value[friendId] || 0) + 1,
    }
  }

  function markMessagesRead(readerId: number) {
    // 收到 readerId 用户的已读通知，把我发给他的消息标记为已读
    messages.value.forEach((msg) => {
      if (msg.receiver.id === readerId) {
        msg.isRead = true
      }
    })
  }

  function updateFriendOnlineStatus(userId: number, isOnline: boolean) {
    const friend = friends.value.find((f) => f.id === userId)
    if (friend) {
      friend.isOnline = isOnline
    }
    // 当前聊天对象也要更新，否则顶部“在线/离线”不刷新
    if (activeFriend.value?.id === userId) {
      activeFriend.value = { ...activeFriend.value, isOnline }
    }
  }

  /** 退出登录 / 会话失效 / 切换账号时清空聊天相关内存状态 */
  function resetChatState() {
    friends.value = []
    activeFriend.value = null
    messages.value = []
    unreadCount.value = 0
    friendUnreadCounts.value = {}
  }

  async function loadUnreadCount() {
    const res = await messageApi.countUnread()
    unreadCount.value = res.data.data
  }

  return {
    friends,
    activeFriend,
    messages,
    unreadCount,
    friendUnreadCounts,
    lastSentPlainText,
    loadFriends,
    selectFriend,
    loadMessages,
    addMessage,
    incrementUnread,
    markMessagesRead,
    updateFriendOnlineStatus,
    loadUnreadCount,
    resetChatState,
  }
})
