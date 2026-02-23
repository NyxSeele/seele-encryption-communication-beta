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

  async function loadFriends() {
    const res = await friendApi.getList()
    friends.value = res.data.data
  }

  async function selectFriend(friend: UserDTO) {
    activeFriend.value = friend
    // 清除该好友的未读计数
    friendUnreadCounts.value[friend.id] = 0
    await loadMessages(friend.id)
    await messageApi.markAsRead(friend.id)
    // 通过 WebSocket 发送已读通知，让对方实时看到已读状态
    if (wsService.isConnected()) {
      wsService.sendReadNotice(friend.id, friend.id)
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
    loadFriends,
    selectFriend,
    loadMessages,
    addMessage,
    incrementUnread,
    markMessagesRead,
    updateFriendOnlineStatus,
    loadUnreadCount,
  }
})
