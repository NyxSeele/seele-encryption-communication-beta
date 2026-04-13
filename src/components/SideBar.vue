<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, ArrowDown } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { useChatStore } from '@/stores/chat'
import { useThemeStore } from '@/stores/theme'
import { friendApi } from '@/api/friend'
import { userApi } from '@/api/user'
import { wsService } from '@/utils/websocket'
import type { UserDTO } from '@/api/user'
import type { FriendRequest } from '@/api/friend'
import ProfileDialog from '@/components/ProfileDialog.vue'
import { resolveMediaUrl } from '@/utils/media'

const emit = defineEmits<{ logout: [] }>()

const authStore = useAuthStore()
const chatStore = useChatStore()
const themeStore = useThemeStore()

const searchKeyword = ref('')
const searchResults = ref<UserDTO[]>([])
const sentRequestIds = ref<Set<number>>(new Set())
const showSearchDialog = ref(false)
const showPendingDialog = ref(false)
const pendingRequests = ref<FriendRequest[]>([])
const pendingCount = ref(0)
const showProfileDialog = ref(false)

// 分组展开/折叠状态
const collapsedGroups = ref<Set<string>>(new Set())

// 本地自定义分组列表（支持空分组显示）
const LOCAL_GROUPS_KEY = 'custom_groups'
const customGroups = ref<string[]>(JSON.parse(localStorage.getItem(LOCAL_GROUPS_KEY) || '[]'))

function saveCustomGroups() {
  localStorage.setItem(LOCAL_GROUPS_KEY, JSON.stringify(customGroups.value))
}

// 按分组归类好友
const groupedFriends = computed(() => {
  const groups: Record<string, UserDTO[]> = {}
  // 先初始化本地自定义分组（确保空分组也显示）
  for (const gn of customGroups.value) {
    groups[gn] = []
  }
  // 确保默认分组存在
  if (!groups['默认分组']) groups['默认分组'] = []
  // 将好友归入对应分组
  for (const f of chatStore.friends) {
    const gn = f.groupName || '默认分组'
    if (!groups[gn]) groups[gn] = []
    groups[gn].push(f)
  }
  return groups
})

// 获取所有分组名称列表（默认分组排在最前）
const groupNames = computed(() => {
  const names = Object.keys(groupedFriends.value)
  // 默认分组排在最前
  names.sort((a, b) => {
    if (a === '默认分组') return -1
    if (b === '默认分组') return 1
    return 0
  })
  return names
})

function toggleGroup(name: string) {
  if (collapsedGroups.value.has(name)) {
    collapsedGroups.value.delete(name)
  } else {
    collapsedGroups.value.add(name)
  }
  // 触发响应式
  collapsedGroups.value = new Set(collapsedGroups.value)
}

// 新建分组（直接创建空分组，不弹第二个输入框）
async function createGroup() {
  try {
    const { value } = await ElMessageBox.prompt('请输入分组名称', '新建分组', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      inputPattern: /\S+/,
      inputErrorMessage: '分组名称不能为空',
    })
    if (!value || !value.trim()) return
    const newGroupName = value.trim()
    if (customGroups.value.includes(newGroupName) || groupNames.value.includes(newGroupName)) {
      ElMessage.warning('该分组已存在')
      return
    }
    customGroups.value.push(newGroupName)
    saveCustomGroups()
    ElMessage.success(`分组 "${newGroupName}" 已创建`)
  } catch {
    // cancelled
  }
}

// 移动好友到分组（下拉选择）
const showMoveGroupDialog = ref(false)
const moveGroupTarget = ref('')
const moveGroupFriendId = ref(0)

function moveFriendToGroup(friendId: number) {
  hideFriendCtxMenu()
  moveGroupFriendId.value = friendId
  moveGroupTarget.value = groupNames.value[0] || '默认分组'
  showMoveGroupDialog.value = true
}

async function confirmMoveGroup() {
  if (!moveGroupTarget.value) return
  try {
    await friendApi.updateGroup(moveGroupFriendId.value, moveGroupTarget.value)
    ElMessage.success('已移动到分组：' + moveGroupTarget.value)
    await chatStore.loadFriends()
  } catch (e: any) {
    ElMessage.error('移动失败')
  }
  showMoveGroupDialog.value = false
}

// 最近聊天列表（本地存储，被删除好友后仍保留）
const RECENT_CHATS_KEY = 'recent_chats'
const recentChats = ref<UserDTO[]>(JSON.parse(localStorage.getItem(RECENT_CHATS_KEY) || '[]'))
const collapsedRecentChats = ref(false)

function saveRecentChats() {
  localStorage.setItem(RECENT_CHATS_KEY, JSON.stringify(recentChats.value))
}

// 当选中好友聊天时，自动加入最近聊天列表
function addToRecentChats(friend: UserDTO) {
  const idx = recentChats.value.findIndex(c => c.id === friend.id)
  if (idx !== -1) {
    // 已存在，更新信息并移到最前
    recentChats.value.splice(idx, 1)
  }
  recentChats.value.unshift({ ...friend })
  // 最多保留20条
  if (recentChats.value.length > 20) recentChats.value.pop()
  saveRecentChats()
}

// 从最近聊天中移除
function removeFromRecentChats(userId: number) {
  recentChats.value = recentChats.value.filter(c => c.id !== userId)
  saveRecentChats()
}

// 计算出"仅在最近聊天中显示"的条目（不在好友列表中的）
const recentChatsOnly = computed(() => {
  const friendIds = new Set(chatStore.friends.map(f => f.id))
  return recentChats.value.filter(c => !friendIds.has(c.id))
})

// 同步最近聊天里的头像、昵称等信息（避免头像更新后最近聊天仍旧显示旧数据）
watch(
  () => chatStore.friends.map(f => ({
    id: f.id,
    avatarUrl: f.avatarUrl,
    username: f.username,
    signature: f.signature,
    isOnline: f.isOnline,
  })),
  () => {
    let changed = false
    const updated: UserDTO[] = recentChats.value.map(rc => {
      const latest = chatStore.friends.find(f => f.id === rc.id)
      if (!latest) return rc
      changed = true
      return {
        ...rc,
        avatarUrl: latest.avatarUrl,
        username: latest.username,
        signature: latest.signature,
        isOnline: latest.isOnline,
      }
    })
    if (changed) {
      recentChats.value = updated
      saveRecentChats()
    }
  },
)

// 好友列表右键菜单
const friendCtxMenu = ref({ visible: false, x: 0, y: 0, friend: null as UserDTO | null })

function showFriendCtxMenu(e: MouseEvent, friend: UserDTO) {
  e.preventDefault()
  e.stopPropagation()
  friendCtxMenu.value = { visible: true, x: e.clientX, y: e.clientY, friend }
}

function hideFriendCtxMenu() {
  friendCtxMenu.value.visible = false
}

// 查看好友资料弹窗
const showFriendProfile = ref(false)
const friendProfileData = ref<UserDTO | null>(null)

async function viewFriendProfile(userId?: number) {
  hideFriendCtxMenu()
  const id = userId || friendCtxMenu.value.friend?.id
  if (!id) return
  try {
    const res = await userApi.getById(id)
    friendProfileData.value = res.data.data
    showFriendProfile.value = true
  } catch {
    ElMessage.error('获取用户资料失败')
  }
}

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
    if (e.response?.status === 403) {
      ElMessage.warning('登录已过期，请重新登录')
    } else {
      ElMessage.error('加载好友请求失败')
    }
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
    await ElMessageBox.confirm(`确定删除好友 ${username}？删除后对方将移至最近聊天栏。`, '提示', { type: 'warning' })
    // 删除前先把好友信息保存到最近聊天
    const friend = chatStore.friends.find(f => f.id === friendId)
    if (friend) addToRecentChats(friend)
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
  // 如果是好友接受通知（ACCEPTED），自动刷新好友列表
  if (req.status === 'ACCEPTED') {
    chatStore.loadFriends()
    ElMessage({
      message: `${req.friend.username} 已接受你的好友请求`,
      type: 'success',
      duration: 3000,
    })
    return
  }
  pendingRequests.value.push(req)
  pendingCount.value = pendingRequests.value.length
  ElMessage({
    message: `${req.user.username} 请求添加你为好友`,
    type: 'info',
    duration: 5000,
  })
}

// 监听WebSocket消息，处理好友相关通知（删除、资料更新等）
function handleWsMessage(raw: any) {
  const msgType = raw.messageType || raw.type

  // 好友资料更新（头像/昵称/签名），保证好友列表 / 最近聊天 / 聊天框上方头像一致
  if (msgType === 'PROFILE_UPDATED') {
    const updatedUserId = raw.userId as number | undefined
    if (!updatedUserId) return

    // 1）更新好友列表中的该用户
    const friend = chatStore.friends.find(f => f.id === updatedUserId)
    if (friend) {
      if (typeof raw.username === 'string') friend.username = raw.username
      if (typeof raw.avatarUrl === 'string') friend.avatarUrl = raw.avatarUrl
      if (typeof raw.signature === 'string') friend.signature = raw.signature
    }

    // 2）更新最近聊天列表中的该用户（即使已不是好友，也可能仍在最近聊天里）
    let changed = false
    recentChats.value = recentChats.value.map(rc => {
      if (rc.id !== updatedUserId) return rc
      changed = true
      return {
        ...rc,
        username: typeof raw.username === 'string' ? raw.username : rc.username,
        avatarUrl: typeof raw.avatarUrl === 'string' ? raw.avatarUrl : rc.avatarUrl,
        signature: typeof raw.signature === 'string' ? raw.signature : rc.signature,
      }
    })
    if (changed) saveRecentChats()

    // 3）如果当前正在和这个用户聊天，更新聊天框上方头像 / 昵称
    if (chatStore.activeFriend?.id === updatedUserId) {
      chatStore.activeFriend = {
        ...chatStore.activeFriend,
        username: raw.username ?? chatStore.activeFriend.username,
        avatarUrl: raw.avatarUrl ?? chatStore.activeFriend.avatarUrl,
        signature: raw.signature ?? chatStore.activeFriend.signature,
      }
    }

    // 4）如果资料弹窗里正好是这个人，也一并刷新
    if (friendProfileData.value && friendProfileData.value.id === updatedUserId) {
      friendProfileData.value = {
        ...friendProfileData.value,
        username: raw.username ?? friendProfileData.value.username,
        avatarUrl: raw.avatarUrl ?? friendProfileData.value.avatarUrl,
        signature: raw.signature ?? friendProfileData.value.signature,
      }
    }

    return
  }

  // 好友被删除通知（兼容后端使用 messageType 或 type 字段）
  if (msgType === 'FRIEND_DELETED') {
    const currentUserId = authStore.user?.userId
    // 后端可能在不同端使用不同的 senderId/receiverId 语义，这里统一取“对方”的 id
    const senderId = raw.senderId
    const receiverId = raw.receiverId
    const deleterId =
      currentUserId && senderId === currentUserId && receiverId
        ? receiverId
        : senderId

    console.log('[SideBar] 收到 FRIEND_DELETED 通知, deleterId:', deleterId)
    // 在刷新好友列表前，先把删除方保存到最近聊天
    const friendToCache = chatStore.friends.find(f => f.id === deleterId)
    if (friendToCache) {
      addToRecentChats(friendToCache)
    }
    // 延迟刷新，确保后端事务完全提交
    setTimeout(() => {
      chatStore.loadFriends()
    }, 500)
  }
}

function handleOnlineForRecent(data: any) {
  if (data?.type !== 'ONLINE_STATUS') return
  const uid = data.userId as number
  const online = Boolean(data.isOnline)
  let changed = false
  recentChats.value = recentChats.value.map((c) => {
    if (c.id !== uid) return c
    changed = true
    return { ...c, isOnline: online }
  })
  if (changed) saveRecentChats()
}

onMounted(async () => {
  document.addEventListener('click', hideFriendCtxMenu)
  try { chatStore.loadUnreadCount() } catch {}
  // 初始加载待处理请求数量（不弹窗）
  try {
    const res = await friendApi.getPending()
    pendingRequests.value = res.data.data
    pendingCount.value = pendingRequests.value.length
  } catch {}
  wsService.onFriendRequest(handleFriendRequestNotification)
  wsService.onMessage(handleWsMessage)
  wsService.onOnlineStatus(handleOnlineForRecent)
})

onUnmounted(() => {
  document.removeEventListener('click', hideFriendCtxMenu)
  wsService.offFriendRequest(handleFriendRequestNotification)
  wsService.offMessage(handleWsMessage)
  wsService.offOnlineStatus(handleOnlineForRecent)
})
</script>

<template>
  <div class="sidebar" :class="themeStore.themeMode">
    <div class="sidebar-header">
      <div class="user-info" @click="showProfileDialog = true">
        <el-avatar :size="40" :src="resolveMediaUrl(authStore.user?.avatarUrl)" class="avatar">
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
      <el-tooltip content="新建分组">
        <span class="group-add-btn" @click="createGroup">＋</span>
      </el-tooltip>
    </div>

    <div class="friend-list">
      <!-- 最近聊天（常驻显示） -->
      <div class="friend-group">
        <div class="group-header" @click="collapsedRecentChats = !collapsedRecentChats">
          <el-icon class="group-arrow">
            <ArrowDown v-if="!collapsedRecentChats" />
            <ArrowRight v-else />
          </el-icon>
          <span class="group-name">最近聊天</span>
          <span class="group-count">{{ recentChats.length }}</span>
        </div>
        <template v-if="!collapsedRecentChats">
          <div v-if="recentChats.length === 0" class="empty-group-hint">暂无聊天记录</div>
          <div
            v-for="chat in recentChats"
            :key="'rc-' + chat.id"
            class="friend-item recent-chat-item"
            :class="{ active: chatStore.activeFriend?.id === chat.id }"
            @click="chatStore.activeFriend?.id === chat.id ? (chatStore.activeFriend = null) : (chatStore.selectFriend(chat), addToRecentChats(chat))"
          >
            <el-badge
              :value="chatStore.friendUnreadCounts[chat.id] || 0"
              :hidden="!chatStore.friendUnreadCounts[chat.id]"
              :max="99"
              class="friend-badge"
            >
              <el-avatar :size="42" :src="resolveMediaUrl(chat.avatarUrl)" class="friend-avatar">
                {{ chat.username.charAt(0).toUpperCase() }}
              </el-avatar>
            </el-badge>
            <div class="friend-info">
              <span class="friend-name">{{ chat.username }}</span>
              <span class="friend-status" :class="chat.isOnline ? 'online' : 'offline'" style="font-size:10px;">
                {{ chat.isOnline ? '在线' : '离线' }}
              </span>
            </div>
            <el-tooltip content="移除">
              <span class="recent-remove-btn" @click.stop="removeFromRecentChats(chat.id)">✕</span>
            </el-tooltip>
          </div>
        </template>
      </div>

      <div v-for="gName in groupNames" :key="gName" class="friend-group">
        <div class="group-header" @click="toggleGroup(gName)">
          <el-icon class="group-arrow">
            <ArrowDown v-if="!collapsedGroups.has(gName)" />
            <ArrowRight v-else />
          </el-icon>
          <span class="group-name">{{ gName }}</span>
          <span class="group-count">{{ groupedFriends[gName].length }}</span>
        </div>
        <template v-if="!collapsedGroups.has(gName)">
          <div
            v-for="friend in groupedFriends[gName]"
            :key="friend.id"
            class="friend-item"
            :class="{ active: chatStore.activeFriend?.id === friend.id }"
            @click="chatStore.activeFriend?.id === friend.id ? (chatStore.activeFriend = null) : (chatStore.selectFriend(friend), addToRecentChats(friend))"
            @contextmenu="showFriendCtxMenu($event, friend)"
          >
            <el-badge
              :value="chatStore.friendUnreadCounts[friend.id] || 0"
              :hidden="!chatStore.friendUnreadCounts[friend.id]"
              :max="99"
              class="friend-badge"
            >
              <el-avatar :size="42" :src="resolveMediaUrl(friend.avatarUrl)" class="friend-avatar">
                {{ friend.username.charAt(0).toUpperCase() }}
              </el-avatar>
            </el-badge>
            <div class="friend-info">
              <span class="friend-name">{{ friend.username }}</span>
              <span class="friend-status" :class="friend.isOnline ? 'online' : 'offline'">
                {{ friend.isOnline ? '在线' : '离线' }}
              </span>
            </div>
            <span v-if="friend.isOnline" class="online-dot" />
          </div>
        </template>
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
          <el-avatar :size="36" :src="resolveMediaUrl(user.avatarUrl)" class="clickable-avatar" @click="viewFriendProfile(user.id)">
            {{ user.username.charAt(0).toUpperCase() }}
          </el-avatar>
          <span class="result-name clickable" @click="viewFriendProfile(user.id)">{{ user.username }}</span>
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
        <el-avatar :size="36" :src="resolveMediaUrl(req.user.avatarUrl)" class="clickable-avatar" @click="viewFriendProfile(req.user.id)">
          {{ req.user.username.charAt(0).toUpperCase() }}
        </el-avatar>
        <span class="result-name clickable" @click="viewFriendProfile(req.user.id)">{{ req.user.username }}</span>
        <el-button type="primary" size="small" @click="acceptRequest(req.id)">接受</el-button>
      </div>
    </el-dialog>

    <!-- 个人资料编辑弹窗 -->
    <ProfileDialog
      v-model="showProfileDialog"
      @updated="chatStore.loadFriends"
    />

    <!-- 移动分组弹窗（下拉选择） -->
    <el-dialog v-model="showMoveGroupDialog" title="移动到分组" width="360px">
      <el-select v-model="moveGroupTarget" placeholder="请选择目标分组" style="width: 100%">
        <el-option v-for="gn in groupNames" :key="gn" :label="gn" :value="gn" />
      </el-select>
      <template #footer>
        <el-button @click="showMoveGroupDialog = false">取消</el-button>
        <el-button type="primary" @click="confirmMoveGroup">确定</el-button>
      </template>
    </el-dialog>

    <!-- 好友右键菜单 -->
    <teleport to="body">
      <div
        v-if="friendCtxMenu.visible"
        class="friend-ctx-menu"
        :style="{ left: friendCtxMenu.x + 'px', top: friendCtxMenu.y + 'px' }"
      >
        <div class="ctx-item" @click="viewFriendProfile">
          <span class="ctx-icon">👤</span>
          查看资料
        </div>
        <div class="ctx-item" @click="moveFriendToGroup(friendCtxMenu.friend?.id!)">
          <span class="ctx-icon">📂</span>
          移动到分组
        </div>
        <div class="ctx-item" @click="deleteFriend(friendCtxMenu.friend?.id!, friendCtxMenu.friend?.username!)">
          <span class="ctx-icon">🗑️</span>
          删除好友
        </div>
      </div>
    </teleport>

    <!-- 好友资料查看弹窗 -->
    <el-dialog v-model="showFriendProfile" title="好友资料" width="400px">
      <div v-if="friendProfileData" class="friend-profile">
        <div class="profile-avatar">
          <el-avatar :size="80" :src="resolveMediaUrl(friendProfileData.avatarUrl)">
            {{ friendProfileData.username.charAt(0).toUpperCase() }}
          </el-avatar>
        </div>
        <div class="profile-info">
          <h3>{{ friendProfileData.username }}</h3>
          <p v-if="friendProfileData.signature" class="profile-signature">{{ friendProfileData.signature }}</p>
          <div class="profile-details">
            <p><strong>邮箱：</strong>{{ friendProfileData.email || '未填写' }}</p>
            <p><strong>手机：</strong>{{ friendProfileData.phone || '未填写' }}</p>
            <p><strong>状态：</strong>
              <span :class="friendProfileData.isOnline ? 'online' : 'offline'">
                {{ friendProfileData.isOnline ? '在线' : '离线' }}
              </span>
            </p>
          </div>
        </div>
      </div>
    </el-dialog>
  </div>
</template>

<style scoped>
.sidebar {
  width: 280px;
  background: white;
  display: flex;
  flex-direction: column;
  height: 100vh;
  flex-shrink: 0;
  transition: background 0.3s;
}

.sidebar.dark {
  background: #2c2c2c;
}

.sidebar.dark .sidebar-header {
  border-bottom-color: #3a3a3a;
}

.sidebar.dark .username {
  color: #e8e8e8;
}

.sidebar.dark .sidebar-title {
  color: #999;
}

.sidebar.dark .count {
  background: #3a3a3a;
  color: #aaa;
}

.sidebar.dark .group-add-btn {
  color: #999;
}

.sidebar.dark .group-add-btn:hover {
  color: #e8e8e8;
  background: #3a3a3a;
}

.sidebar.dark .group-header:hover {
  background: #3a3a3a;
}

.sidebar.dark .group-arrow,
.sidebar.dark .group-name,
.sidebar.dark .group-count {
  color: #aaa;
}

.sidebar.dark .friend-item:hover {
  background: #3a3a3a;
}

.sidebar.dark .friend-item.active {
  background: #4a4a4a;
}

.sidebar.dark .friend-name {
  color: #e8e8e8;
}

.sidebar.dark .friend-status.offline {
  color: #666;
}

.sidebar.dark .online-dot {
  border-color: #2c2c2c;
}

.sidebar.dark .empty-group-hint,
.sidebar.dark .empty-friends {
  color: #666;
}

.sidebar.dark .recent-remove-btn {
  color: #666;
}

.sidebar.dark .header-actions .el-button {
  color: #aaa;
  background: #3a3a3a;
}

.sidebar-header {
  padding: 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid #f0f0f0;
}

.user-info {
  display: flex;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  padding: 10px 14px;
  border-radius: 10px;
  flex: 1;
  min-width: 0;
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
  color: #1a1a2e;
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
  color: #666;
  background: #f5f5f5;
  border: none;
}

.sidebar-title {
  padding: 12px 16px 8px;
  color: #999;
  font-size: 12px;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.5px;
  display: flex;
  justify-content: space-between;
}

.count {
  background: #f0f0f0;
  border-radius: 10px;
  padding: 1px 7px;
  color: #666;
}

.group-add-btn {
  cursor: pointer;
  color: #999;
  font-size: 16px;
  font-weight: bold;
  margin-left: auto;
  padding: 0 4px;
  border-radius: 4px;
  transition: color 0.2s, background 0.2s;
}

.group-add-btn:hover {
  color: #333;
  background: #f0f0f0;
}

.friend-group {
  margin-bottom: 2px;
}

.group-header {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  cursor: pointer;
  border-radius: 6px;
  transition: background 0.2s;
  user-select: none;
}

.group-header:hover {
  background: #f8f8f8;
}

.group-arrow {
  color: #999;
  font-size: 12px;
  flex-shrink: 0;
}

.group-name {
  color: #666;
  font-size: 12px;
  font-weight: 600;
}

.group-count {
  color: #999;
  font-size: 11px;
  margin-left: auto;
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
  background: #f5f5f5;
}

.friend-item.active {
  background: #e6f0ff;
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
  color: #1a1a2e;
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
  color: #999;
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
  border: 2px solid white;
}

.empty-group-hint {
  padding: 8px 16px 8px 36px;
  font-size: 12px;
  color: #ccc;
}

.recent-chat-item {
  opacity: 0.85;
}

.recent-remove-btn {
  color: #999;
  cursor: pointer;
  font-size: 12px;
  padding: 2px 4px;
  border-radius: 4px;
  transition: color 0.2s, background 0.2s;
  opacity: 0;
}

.friend-item:hover .recent-remove-btn {
  opacity: 1;
}

.recent-remove-btn:hover {
  color: #f56c6c;
  background: rgba(245, 108, 108, 0.1);
}

.empty-friends {
  text-align: center;
  padding: 40px 20px;
  color: #ccc;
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

.result-name.clickable {
  cursor: pointer;
  transition: color 0.2s;
}

.result-name.clickable:hover {
  color: #409eff;
}

.clickable-avatar {
  cursor: pointer;
  transition: transform 0.2s;
}

.clickable-avatar:hover {
  transform: scale(1.1);
}

.no-result {
  text-align: center;
  color: #999;
}

/* 好友右键菜单样式 */
:global(.friend-ctx-menu) {
  position: fixed;
  background: white;
  border: 1px solid #e8e8e8;
  border-radius: 4px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  z-index: 9999;
  min-width: 100px;
  padding: 3px 0;
}

:global(.friend-ctx-menu .ctx-item) {
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 5px 10px;
  cursor: pointer;
  font-size: 12px;
  color: #606266;
  transition: background 0.15s;
  line-height: 1.4;
}

:global(.friend-ctx-menu .ctx-item:hover) {
  background: #f5f7fa;
}

:global(.friend-ctx-menu .ctx-icon) {
  font-size: 12px;
}

/* 好友资料弹窗样式 */
.friend-profile {
  text-align: center;
}

.profile-avatar {
  margin-bottom: 16px;
}

.profile-info h3 {
  margin: 0 0 8px 0;
  font-size: 18px;
  color: #303133;
}

.profile-signature {
  color: #909399;
  font-style: italic;
  margin-bottom: 16px;
}

.profile-details {
  text-align: left;
}

.profile-details p {
  margin: 8px 0;
  color: #606266;
}

.profile-details .online {
  color: #67c23a;
}

.profile-details .offline {
  color: #f56c6c;
}
</style>
