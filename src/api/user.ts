import http from './http'

export interface UserDTO {
  id: number
  username: string
  email: string
  phone: string
  avatarUrl: string
  signature: string
  publicKey: string
  isOnline: boolean
  groupName?: string
}

export interface UpdateProfileData {
  username?: string
  email?: string
  phone?: string
  avatarUrl?: string
  signature?: string
}

export const userApi = {
  getMe: () => http.get<{ data: UserDTO }>('/api/users/me'),
  getById: (id: number) => http.get<{ data: UserDTO }>(`/api/users/${id}`),
  search: (keyword: string) => http.get<{ data: UserDTO[] }>('/api/users/search', { params: { keyword } }),
  updatePublicKey: (publicKey: string) => http.put('/api/users/public-key', { publicKey }),
  updateProfile: (data: UpdateProfileData) => http.put<{ data: UserDTO }>('/api/users/profile', data),
}
