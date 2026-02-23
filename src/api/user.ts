import http from './http'

export interface UserDTO {
  id: number
  username: string
  email: string
  phone: string
  avatarUrl: string
  publicKey: string
  isOnline: boolean
}

export const userApi = {
  getMe: () => http.get<{ data: UserDTO }>('/api/users/me'),
  getById: (id: number) => http.get<{ data: UserDTO }>(`/api/users/${id}`),
  search: (keyword: string) => http.get<{ data: UserDTO[] }>('/api/users/search', { params: { keyword } }),
  updatePublicKey: (publicKey: string) => http.put('/api/users/public-key', { publicKey }),
}
