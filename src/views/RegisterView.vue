<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const authStore = useAuthStore()

const loading = ref(false)
const form = reactive({
  username: '',
  email: '',
  phone: '',
  password: '',
  confirmPassword: '',
})

function checkPasswordStrength(pwd: string): { level: number; text: string; color: string } {
  if (!pwd) return { level: 0, text: '', color: '' }
  let score = 0
  if (pwd.length >= 8) score++
  if (/[A-Z]/.test(pwd)) score++
  if (/[0-9]/.test(pwd)) score++
  if (/[^A-Za-z0-9]/.test(pwd)) score++
  if (score <= 1) return { level: score, text: '弱', color: '#f56c6c' }
  if (score === 2) return { level: score, text: '中', color: '#e6a23c' }
  return { level: score, text: '强', color: '#67c23a' }
}

const passwordStrength = ref({ level: 0, text: '', color: '' })

function onPasswordInput() {
  passwordStrength.value = checkPasswordStrength(form.password)
}

async function handleRegister() {
  if (!form.username || !form.password) {
    ElMessage.warning('用户名和密码不能为空')
    return
  }
  if (form.password.length < 6) {
    ElMessage.warning('密码至少6位')
    return
  }
  if (form.password !== form.confirmPassword) {
    ElMessage.warning('两次密码不一致')
    return
  }
  loading.value = true
  try {
    await authStore.register({
      username: form.username,
      email: form.email || undefined,
      phone: form.phone || undefined,
      password: form.password,
    })
    ElMessage.success('注册成功，密钥已生成并保存到本地')
    router.push('/chat')
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || '注册失败')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-container">
    <div class="auth-card">
      <div class="auth-header">
        <div class="logo">🔐</div>
        <h1>创建账号</h1>
        <p>注册时将自动生成您的加密密钥对</p>
      </div>

      <el-form @submit.prevent="handleRegister" class="auth-form">
        <el-form-item>
          <el-input
            v-model="form.username"
            placeholder="用户名（必填）"
            size="large"
            prefix-icon="User"
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.email"
            placeholder="邮箱（选填）"
            size="large"
            prefix-icon="Message"
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.phone"
            placeholder="手机号（选填）"
            size="large"
            prefix-icon="Phone"
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.password"
            type="password"
            placeholder="密码（至少6位）"
            size="large"
            prefix-icon="Lock"
            show-password
            @input="onPasswordInput"
          />
          <div v-if="passwordStrength.text" class="password-strength">
            <div class="strength-bars">
              <span
                v-for="i in 4"
                :key="i"
                class="bar"
                :style="{
                  background: i <= passwordStrength.level ? passwordStrength.color : '#e0e0e0',
                }"
              />
            </div>
            <span :style="{ color: passwordStrength.color }">{{ passwordStrength.text }}</span>
          </div>
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.confirmPassword"
            type="password"
            placeholder="确认密码"
            size="large"
            prefix-icon="Lock"
            show-password
          />
        </el-form-item>

        <div class="key-notice">
          <el-icon><InfoFilled /></el-icon>
          <span>注册时将自动生成 RSA-2048 密钥对，私钥仅保存在您的浏览器本地，服务器无法获取</span>
        </div>

        <el-button
          type="primary"
          size="large"
          :loading="loading"
          class="submit-btn"
          @click="handleRegister"
        >
          注册并生成密钥
        </el-button>
      </el-form>

      <div class="auth-footer">
        <span>已有账号？</span>
        <router-link to="/login">立即登录</router-link>
      </div>
    </div>
  </div>
</template>

<style scoped>
.auth-container {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  padding: 20px;
}

.auth-card {
  background: white;
  border-radius: 16px;
  padding: 48px 40px;
  width: 420px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.15);
}

.auth-header {
  text-align: center;
  margin-bottom: 32px;
}

.logo {
  font-size: 48px;
  margin-bottom: 12px;
}

.auth-header h1 {
  font-size: 24px;
  font-weight: 700;
  color: #1a1a2e;
  margin-bottom: 8px;
}

.auth-header p {
  color: #888;
  font-size: 13px;
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.password-strength {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
  font-size: 12px;
}

.strength-bars {
  display: flex;
  gap: 4px;
}

.bar {
  width: 32px;
  height: 4px;
  border-radius: 2px;
  transition: background 0.3s;
}

.key-notice {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  background: #f0f7ff;
  border: 1px solid #b3d8ff;
  border-radius: 8px;
  padding: 10px 12px;
  font-size: 12px;
  color: #555;
  margin: 8px 0;
}

.submit-btn {
  width: 100%;
  margin-top: 8px;
  height: 44px;
  font-size: 16px;
  border-radius: 8px;
}

.auth-footer {
  text-align: center;
  margin-top: 24px;
  color: #888;
  font-size: 14px;
}

.auth-footer a {
  color: #667eea;
  text-decoration: none;
  font-weight: 600;
  margin-left: 4px;
}
</style>
