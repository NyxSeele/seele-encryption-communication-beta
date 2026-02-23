import { Client, type IMessage } from '@stomp/stompjs'

type MessageHandler = (msg: any) => void

let client: Client | null = null
const handlers: MessageHandler[] = []
const friendRequestHandlers: MessageHandler[] = []
const onlineStatusHandlers: MessageHandler[] = []

export const wsService = {
  connect(token: string, userId: number): Promise<void> {
    return new Promise((resolve, reject) => {
      client = new Client({
        brokerURL: `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`,
        connectHeaders: { Authorization: `Bearer ${token}` },
        reconnectDelay: 5000,
        onConnect: () => {
          client!.subscribe('/user/queue/messages', (frame: IMessage) => {
            const msg = JSON.parse(frame.body)
            if (msg.type === 'ONLINE_STATUS') {
              onlineStatusHandlers.forEach((h) => h(msg))
            } else {
              handlers.forEach((h) => h(msg))
            }
          })
          client!.subscribe('/user/queue/friend-requests', (frame: IMessage) => {
            const req = JSON.parse(frame.body)
            friendRequestHandlers.forEach((h) => h(req))
          })
          resolve()
        },
        onStompError: (frame) => {
          console.error('STOMP error', frame)
          reject(new Error(frame.headers['message']))
        },
      })
      client.activate()
    })
  },

  disconnect() {
    client?.deactivate()
    client = null
  },

  sendMessage(payload: object) {
    if (client?.connected) {
      client.publish({ destination: '/app/chat.send', body: JSON.stringify(payload) })
    }
  },

  sendReadNotice(senderId: number, receiverId: number) {
    if (client?.connected) {
      client.publish({
        destination: '/app/chat.read',
        body: JSON.stringify({ senderId, receiverId, messageType: 'READ' }),
      })
    }
  },

  onMessage(handler: MessageHandler) {
    handlers.push(handler)
  },

  offMessage(handler: MessageHandler) {
    const idx = handlers.indexOf(handler)
    if (idx !== -1) handlers.splice(idx, 1)
  },

  onFriendRequest(handler: MessageHandler) {
    friendRequestHandlers.push(handler)
  },

  offFriendRequest(handler: MessageHandler) {
    const idx = friendRequestHandlers.indexOf(handler)
    if (idx !== -1) friendRequestHandlers.splice(idx, 1)
  },

  onOnlineStatus(handler: MessageHandler) {
    onlineStatusHandlers.push(handler)
  },

  offOnlineStatus(handler: MessageHandler) {
    const idx = onlineStatusHandlers.indexOf(handler)
    if (idx !== -1) onlineStatusHandlers.splice(idx, 1)
  },

  isConnected(): boolean {
    return client?.connected ?? false
  },
}
