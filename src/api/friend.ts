import http from './http'
import type { UserDTO } from './user'

export interface FriendRequest {
  id: number
  user: UserDTO
  friend: UserDTO
  status: string
  groupName: string
  createdAt: string
}

export const friendApi = {
  getList: () => http.get<{ data: UserDTO[] }>('/api/friends'),
  sendRequest: (targetUserId: number) => http.post(`/api/friends/request/${targetUserId}`),
  acceptRequest: (friendshipId: number) => http.put(`/api/friends/accept/${friendshipId}`),
  deleteFriend: (friendId: number) => http.delete(`/api/friends/${friendId}`),
  getPending: () => http.get<{ data: FriendRequest[] }>('/api/friends/pending'),
  updateGroup: (friendId: number, groupName: string) =>
    http.put(`/api/friends/${friendId}/group`, { groupName }),
}
