<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { useChatStore } from '@/stores/chat'
import { friendApi } from '@/api/friend'
import { userApi } from '@/api/user'
import { wsService } from '@/utils/websocket'
import type { UserDTO } from '@/api/user'
import type { FriendRequest } from '@/api/friend'

const emit = defineEmits<{ logout: [] }>()

const authStore = useAuthStore()
const chatStore = useChatStore()

const searchKeyword = ref('')
const searchResults = ref<UserDTO[]>([])
const sentRequestIds = ref<Set<number>>(new Set())
const showSearchDialog = ref(false)
const showPendingDialog = ref(false)
const pendingRequests = ref<FriendRequest[]>([])
const pendingCount = ref(0)

async function handleSearch() {
  if (!searchKeyword.value.trim()) return
  const res = await userApi.search(searchKeyword.value.trim())
  searchResults.value = res.data.data
}

async function sendFriendRequest(userId: number) {
  try {
    await friendApi.sendRequest(userId)
    sentRequestIds.value.add(userId)
    ElMessage.success('好友请求已发送')
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || '发送失败')
  }
}

async function loadPending() {
  try {
    const res = await friendApi.getPending()
    pendingRequests.value = res.data.data
    pendingCount.value = pendingRequests.value.length
    showPendingDialog.value = true
  } catch (e: any) {
    ElMessage.error('加载好友请求失败')
  }
}

async function acceptRequest(id: number) {
  try {
    await friendApi.acceptRequest(id)
    ElMessage.success('已接受好友请求')
    pendingRequests.value = pendingRequests.value.filter((r) => r.id !== id)
    pendingCount.value = pendingRequests.value.length
    await chatStore.loadFriends()
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || '操作失败')
  }
}

async function deleteFriend(friendId: number, username: string) {
  try {
    await ElMessageBox.confirm(`确定删除好友 ${username}？`, '提示', { type: 'warning' })
    await friendApi.deleteFriend(friendId)
    ElMessage.success('已删除好友')
    await chatStore.loadFriends()
    if (chatStore.activeFriend?.id === friendId) {
      chatStore.activeFriend = null
    }
  } catch {
    // cancelled
  }
}

function isFriend(userId: number) {
  return chatStore.friends.some((f) => f.id === userId)
}

function hasSentRequest(userId: number) {
  return sentRequestIds.value.has(userId)
}

function handleFriendRequestNotification(req: FriendRequest) {
  pendingRequests.value.push(req)
  pendingCount.value = pendingRequests.value.length
  ElMessage({
    message: `${req.user.username} 请求添加你为好友`,
    type: 'info',
    duration: 5000,
  })
}

onMounted(async () => {
  chatStore.loadUnreadCount()
  // 初始加载待处理请求数量（不弹窗）
  try {
    const res = await friendApi.getPending()
    pendingRequests.value = res.data.data
    pendingCount.value = pendingRequests.value.length
  } catch {}
  wsService.onFriendRequest(handleFriendRequestNotification)
})

onUnmounted(() => {
  wsService.offFriendRequest(handleFriendRequestNotification)
})
</script>

<template>
  <div class="sidebar">
    <div class="sidebar-header">
      <div class="user-info">
        <el-avatar :size="40" class="avatar">
          {{ authStore.user?.username?.charAt(0).toUpperCase() }}
        </el-avatar>
        <div class="user-meta">
          <span class="username">{{ authStore.user?.username }}</span>
          <span class="status online">在线</span>
        </div>
      </div>
      <div class="header-actions">
        <el-tooltip content="添加好友">
          <el-button :icon="'Plus'" circle size="small" @click="showSearchDialog = true" />
        </el-tooltip>
        <el-tooltip content="好友请求">
          <el-badge :value="pendingCount || undefined" :hidden="!pendingCount">
            <el-button :icon="'Bell'" circle size="small" @click="loadPending" />
          </el-badge>
        </el-tooltip>
        <el-tooltip content="退出登录">
          <el-button :icon="'SwitchButton'" circle size="small" @click="emit('logout')" />
        </el-tooltip>
      </div>
    </div>

    <div class="sidebar-title">
      <span>好友列表</span>
      <span class="count">{{ chatStore.friends.length }}</span>
    </div>

    <div class="friend-list">
      <div
        v-for="friend in chatStore.friends"
        :key="friend.id"
        class="friend-item"
        :class="{ active: chatStore.activeFriend?.id === friend.id }"
        @click="chatStore.activeFriend?.id === friend.id ? (chatStore.activeFriend = null) : chatStore.selectFriend(friend)"
      >
        <el-badge
          :value="chatStore.friendUnreadCounts[friend.id] || 0"
          :hidden="!chatStore.friendUnreadCounts[friend.id]"
          :max="99"
          class="friend-badge"
        >
          <el-avatar :size="42" class="friend-avatar">
            {{ friend.username.charAt(0).toUpperCase() }}
          </el-avatar>
        </el-badge>
        <div class="friend-info">
          <span class="friend-name">{{ friend.username }}</span>
          <span class="friend-status" :class="friend.isOnline ? 'online' : 'offline'">
            {{ friend.isOnline ? '在线' : '离线' }}
          </span>
        </div>
        <div class="friend-actions" @click.stop>
          <el-dropdown trigger="click">
            <el-button :icon="'MoreFilled'" link size="small" />
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="deleteFriend(friend.id, friend.username)">
                  删除好友
                </el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
        <span v-if="friend.isOnline" class="online-dot" />
      </div>

      <div v-if="chatStore.friends.length === 0" class="empty-friends">
        <p>暂无好友</p>
        <el-button type="primary" link @click="showSearchDialog = true">添加好友</el-button>
      </div>
    </div>

    <!-- 搜索好友弹窗 -->
    <el-dialog v-model="showSearchDialog" title="搜索用户" width="400px">
      <div class="search-box">
        <el-input
          v-model="searchKeyword"
          placeholder="输入用户名搜索"
          @keyup.enter="handleSearch"
        >
          <template #append>
            <el-button @click="handleSearch">搜索</el-button>
          </template>
        </el-input>
      </div>
      <div class="search-results">
        <div v-for="user in searchResults" :key="user.id" class="search-result-item">
          <el-avatar :size="36">{{ user.username.charAt(0).toUpperCase() }}</el-avatar>
          <span class="result-name">{{ user.username }}</span>
          <el-button
            v-if="user.id !== authStore.user?.userId && !isFriend(user.id) && !hasSentRequest(user.id)"
            type="primary"
            size="small"
            @click="sendFriendRequest(user.id)"
          >
            添加
          </el-button>
          <el-tag v-else-if="isFriend(user.id)" type="success" size="small">已是好友</el-tag>
          <el-tag v-else-if="hasSentRequest(user.id)" type="info" size="small">已发送</el-tag>
        </div>
        <div v-if="searchResults.length === 0 && searchKeyword" class="no-result">未找到用户</div>
      </div>
    </el-dialog>

    <!-- 好友请求弹窗 -->
    <el-dialog v-model="showPendingDialog" title="好友请求" width="400px">
      <div v-if="pendingRequests.length === 0" class="no-result">暂无好友请求</div>
      <div v-for="req in pendingRequests" :key="req.id" class="pending-item">
        <el-avatar :size="36">{{ req.user.username.charAt(0).toUpperCase() }}</el-avatar>
        <span class="result-name">{{ req.user.username }}</span>
        <el-button type="primary" size="small" @click="acceptRequest(req.id)">接受</el-button>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.sidebar {
  width: 280px;
  background: #2c2c3e;
  display: flex;
  flex-direction: column;
  height: 100vh;
  flex-shrink: 0;
}

.sidebar-header {
  padding: 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
}

.user-info {
  display: flex;
  align-items: center;
  gap: 10px;
}

.avatar {
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: white;
  font-weight: 700;
}

.user-meta {
  display: flex;
  flex-direction: column;
}

.username {
  color: white;
  font-weight: 600;
  font-size: 14px;
}

.status.online {
  color: #67c23a;
  font-size: 11px;
}

.header-actions {
  display: flex;
  gap: 4px;
}

.header-actions .el-button {
  color: rgba(255, 255, 255, 0.6);
  background: rgba(255, 255, 255, 0.08);
  border: none;
}

.sidebar-title {
  padding: 12px 16px 8px;
  color: rgba(255, 255, 255, 0.4);
  font-size: 12px;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.5px;
  display: flex;
  justify-content: space-between;
}

.count {
  background: rgba(255, 255, 255, 0.15);
  border-radius: 10px;
  padding: 1px 7px;
}

.friend-list {
  flex: 1;
  overflow-y: auto;
  padding: 4px 8px;
}

.friend-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 10px;
  border-radius: 10px;
  cursor: pointer;
  transition: background 0.2s;
  position: relative;
}

.friend-item:hover {
  background: rgba(255, 255, 255, 0.08);
}

.friend-item.active {
  background: rgba(102, 126, 234, 0.3);
}

.friend-badge {
  flex-shrink: 0;
}

.friend-avatar {
  background: linear-gradient(135deg, #f093fb, #f5576c);
  color: white;
  font-weight: 700;
  display: block;
}

.friend-info {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.friend-name {
  color: white;
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.friend-status {
  font-size: 11px;
}

.friend-status.online {
  color: #67c23a;
}

.friend-status.offline {
  color: rgba(255, 255, 255, 0.3);
}

.friend-actions {
  opacity: 0;
  transition: opacity 0.2s;
}

.friend-item:hover .friend-actions {
  opacity: 1;
}

.online-dot {
  position: absolute;
  bottom: 10px;
  left: 44px;
  width: 10px;
  height: 10px;
  background: #67c23a;
  border-radius: 50%;
  border: 2px solid #2c2c3e;
}

.empty-friends {
  text-align: center;
  padding: 40px 20px;
  color: rgba(255, 255, 255, 0.3);
}

.search-box {
  margin-bottom: 16px;
}

.search-results,
.pending-item {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.search-result-item,
.pending-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border-radius: 8px;
  background: #f5f7fa;
}

.result-name {
  flex: 1;
  font-size: 14px;
}

.no-result {
  text-align: center;
  color: #999;
  padding: 20px;
}
</style>
