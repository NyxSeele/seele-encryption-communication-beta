import http from './http'

export interface RegisterData {
  username: string
  email?: string
  phone?: string
  password: string
  publicKey?: string
}

export interface LoginData {
  username: string
  password: string
}

export interface AuthResponse {
  token: string
  userId: number
  username: string
  email: string
  phone: string
  avatarUrl: string
  signature: string
  publicKey: string
}

export const authApi = {
  register: (data: RegisterData) => http.post<{ data: AuthResponse }>('/api/auth/register', data),
  login: (data: LoginData) => http.post<{ data: AuthResponse }>('/api/auth/login', data),
  logout: () => http.post('/api/auth/logout'),
  sendCode: (email: string) => http.post('/api/auth/send-code', { email }),
  resetPassword: (email: string, code: string, newPassword: string) =>
    http.post('/api/auth/reset-password', { email, code, newPassword }),
}
