import http from './http'

export interface MessageDTO {
  id: number
  sender: { id: number; username: string; avatarUrl: string }
  receiver: { id: number; username: string; avatarUrl: string }
  messageType: string
  content: string
  encryptedKeyForReceiver?: string
  encryptedKeyForSender?: string
  isRead: boolean
  sendStatus: string
  fileUrl: string
  fileName: string
  createdAt: string
}

export interface SendMessageData {
  receiverId: number
  content: string
  messageType?: string
  encryptedKeyForReceiver?: string
  encryptedKeyForSender?: string
  fileUrl?: string
  fileName?: string
}

export const fileApi = {
  upload: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return http.post<{ data: string }>('/api/files/upload', form, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  },
}

export const messageApi = {
  send: (data: SendMessageData) => http.post<{ data: MessageDTO }>('/api/messages', data),
  getConversation: (friendId: number) =>
    http.get<{ data: MessageDTO[] }>(`/api/messages/conversation/${friendId}`),
  getConversationPaged: (friendId: number, page = 0, size = 20) =>
    http.get(`/api/messages/conversation/${friendId}/paged`, { params: { page, size } }),
  markAsRead: (senderId: number) => http.put(`/api/messages/read/${senderId}`),
  countUnread: () => http.get<{ data: number }>('/api/messages/unread/count'),
  getHistory: (friendId: number, date: string) =>
    http.get<{ data: MessageDTO[] }>(`/api/messages/conversation/${friendId}/history`, { params: { date } }),
  recall: (messageId: number) => http.put(`/api/messages/${messageId}/recall`),
  delete: (messageId: number) => http.delete(`/api/messages/${messageId}`),
}
