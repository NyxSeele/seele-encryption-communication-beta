<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { cryptoService } from '@/utils/crypto'
import { messageApi } from '@/api/message'
import type { MessageDTO } from '@/api/message'

const props = defineProps<{ friendId: number; friendName: string }>()
const emit = defineEmits<{ close: [] }>()

const authStore = useAuthStore()
const currentUserId = computed(() => authStore.user?.userId)

const selectedDate = ref('')
const loading = ref(false)
const historyMessages = ref<Array<{ msg: MessageDTO; text: string }>>([])
// 'all' | 'IMAGE' | 'FILE'
const filterType = ref<'all' | 'IMAGE' | 'FILE'>('all')

const filteredMessages = computed(() => {
  if (filterType.value === 'all') return historyMessages.value
  return historyMessages.value.filter((item) => item.msg.messageType === filterType.value)
})

const backendUrl = 'http://localhost:8080'

function getImageUrl(url: string) {
  if (!url) return ''
  if (url.startsWith('http')) return url
  return backendUrl + url
}

async function loadHistory() {
  if (!selectedDate.value) {
    ElMessage.warning('请选择日期')
    return
  }
  loading.value = true
  historyMessages.value = []
  try {
    const res = await messageApi.getHistory(props.friendId, selectedDate.value)
    const msgs = res.data.data || []
    const privateKey = await cryptoService.loadPrivateKey()
    const results: Array<{ msg: MessageDTO; text: string }> = []
    for (const msg of msgs) {
      let text = msg.content
      if (msg.messageType === 'TEXT' && (msg.encryptedKeyForReceiver || msg.encryptedKeyForSender)) {
        if (privateKey) {
          const isSender = msg.sender.id === currentUserId.value
          const encKey = isSender ? msg.encryptedKeyForSender : msg.encryptedKeyForReceiver
          if (encKey) {
            try {
              text = await cryptoService.decryptMessage(msg.content, encKey, privateKey)
            } catch {
              text = '[无法解密]'
            }
          }
        }
      }
      results.push({ msg, text })
    }
    historyMessages.value = results
    if (results.length === 0) {
      ElMessage.info('该日期暂无消息记录')
    }
  } catch {
    ElMessage.error('加载历史消息失败')
  } finally {
    loading.value = false
  }
}

function formatTime(dateStr: string) {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  return d.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

function setToday() {
  selectedDate.value = new Date().toISOString().split('T')[0]
  loadHistory()
}
function setYesterday() {
  const d = new Date()
  d.setDate(d.getDate() - 1)
  selectedDate.value = d.toISOString().split('T')[0]
  loadHistory()
}
function setFilter(type: 'all' | 'IMAGE' | 'FILE') {
  filterType.value = type
}
</script>

<template>
  <div class="history-overlay" @click.self="emit('close')">
    <div class="history-dialog">
      <div class="history-header">
        <span class="history-title">📋 与 {{ friendName }} 的历史消息</span>
        <el-button :icon="'Close'" link @click="emit('close')" />
      </div>

      <div class="history-filter">
        <el-date-picker
          v-model="selectedDate"
          type="date"
          placeholder="选择日期"
          value-format="YYYY-MM-DD"
          :clearable="false"
          style="width: 150px"
          @change="loadHistory"
        />
        <el-button size="small" @click="setToday">今天</el-button>
        <el-button size="small" @click="setYesterday">昨天</el-button>
        <el-button type="primary" size="small" :loading="loading" @click="loadHistory">查询</el-button>
        <div class="filter-divider" />
        <el-button
          size="small"
          :type="filterType === 'all' ? 'primary' : 'default'"
          @click="setFilter('all')"
        >全部</el-button>
        <el-button
          size="small"
          :type="filterType === 'IMAGE' ? 'primary' : 'default'"
          @click="setFilter('IMAGE')"
        >🖼️ 图片</el-button>
        <el-button
          size="small"
          :type="filterType === 'FILE' ? 'primary' : 'default'"
          @click="setFilter('FILE')"
        >📎 文件</el-button>
      </div>

      <div class="history-body" v-loading="loading">
        <div v-if="filteredMessages.length === 0 && !loading" class="history-empty">
          <p v-if="!selectedDate">请选择日期查看历史消息</p>
          <p v-else-if="filterType !== 'all'">该日期暂无{{ filterType === 'IMAGE' ? '图片' : '文件' }}消息</p>
          <p v-else>该日期暂无消息记录</p>
        </div>

        <div
          v-for="item in filteredMessages"
          :key="item.msg.id"
          class="history-row"
          :class="{ 'is-mine': item.msg.sender.id === currentUserId }"
        >
          <el-avatar :size="30" :class="item.msg.sender.id === currentUserId ? 'avatar-mine' : 'avatar-other'">
            {{ item.msg.sender.username.charAt(0).toUpperCase() }}
          </el-avatar>
          <div class="history-bubble-wrap">
            <div class="history-bubble" :class="item.msg.sender.id === currentUserId ? 'mine' : 'other'">
              <template v-if="item.msg.messageType === 'IMAGE'">
                <img :src="getImageUrl(item.msg.fileUrl)" class="history-image" alt="图片" />
              </template>
              <template v-else-if="item.msg.messageType === 'FILE'">
                <a :href="getImageUrl(item.msg.fileUrl)" target="_blank" class="history-file">
                  📎 {{ item.msg.fileName || '文件' }}
                </a>
              </template>
              <template v-else>{{ item.text }}</template>
            </div>
            <div class="history-meta">
              <span class="history-sender">{{ item.msg.sender.username }}</span>
              <span class="history-time">{{ formatTime(item.msg.createdAt) }}</span>
              <span v-if="item.msg.sender.id === currentUserId" class="history-status" :class="item.msg.isRead ? 'read' : ''">
                {{ item.msg.isRead ? '✓✓ 已读' : '✓ 已发送' }}
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.history-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.5);
  z-index: 1000;
  display: flex;
  align-items: center;
  justify-content: center;
}

.history-dialog {
  width: 640px;
  max-width: 95vw;
  height: 70vh;
  background: white;
  border-radius: 16px;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.3);
}

.history-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid #f0f0f0;
  background: #fafafa;
}

.history-title {
  font-size: 15px;
  font-weight: 600;
  color: #1a1a2e;
}

.history-filter {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 16px;
  border-bottom: 1px solid #f0f0f0;
  background: #fafafa;
  flex-wrap: wrap;
}

.filter-divider {
  width: 1px;
  height: 20px;
  background: #e0e0e0;
  margin: 0 4px;
}

.history-body {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  background: #f8f9fb;
}

.history-empty {
  text-align: center;
  color: #bbb;
  padding: 60px 20px;
  font-size: 14px;
}

.history-row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
}

.history-row.is-mine {
  flex-direction: row-reverse;
}

.avatar-other {
  background: linear-gradient(135deg, #4facfe, #00f2fe);
  color: white;
  font-weight: 700;
  flex-shrink: 0;
}

.avatar-mine {
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: white;
  font-weight: 700;
  flex-shrink: 0;
}

.history-bubble-wrap {
  max-width: 65%;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.history-row.is-mine .history-bubble-wrap {
  align-items: flex-end;
}

.history-bubble {
  padding: 8px 12px;
  border-radius: 14px;
  font-size: 13px;
  line-height: 1.5;
  word-break: break-word;
}

.history-bubble.other {
  background: white;
  color: #333;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
}

.history-bubble.mine {
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: white;
  border-bottom-right-radius: 4px;
}

.history-meta {
  display: flex;
  gap: 6px;
  align-items: center;
  font-size: 11px;
  color: #bbb;
}

.history-status.read {
  color: #67c23a;
}

.history-image {
  max-width: 200px;
  max-height: 200px;
  border-radius: 8px;
  display: block;
}

.history-file {
  color: inherit;
  text-decoration: underline;
}
</style>
