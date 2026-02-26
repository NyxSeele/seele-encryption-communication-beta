<script setup lang="ts">
import { ref, reactive } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { authApi } from '@/api/auth'

const router = useRouter()

const loading = ref(false)
const sendingCode = ref(false)
const countdown = ref(0)
let timer: ReturnType<typeof setInterval> | null = null

const form = reactive({
  email: '',
  code: '',
  newPassword: '',
  confirmPassword: '',
})

async function handleSendCode() {
  if (!form.email) {
    ElMessage.warning('请输入邮箱地址')
    return
  }
  sendingCode.value = true
  try {
    await authApi.sendCode(form.email)
    ElMessage.success('验证码已发送到您的邮箱')
    countdown.value = 60
    timer = setInterval(() => {
      countdown.value--
      if (countdown.value <= 0) {
        clearInterval(timer!)
        timer = null
      }
    }, 1000)
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || '验证码发送失败')
  } finally {
    sendingCode.value = false
  }
}

async function handleReset() {
  if (!form.email || !form.code || !form.newPassword) {
    ElMessage.warning('请填写完整信息')
    return
  }
  if (form.newPassword.length < 6) {
    ElMessage.warning('密码长度不能少于6位')
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }
  loading.value = true
  try {
    await authApi.resetPassword(form.email, form.code, form.newPassword)
    ElMessage.success('密码重置成功，请重新登录')
    router.push('/login')
  } catch (e: any) {
    ElMessage.error(e.response?.data?.message || '密码重置失败')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="auth-container">
    <div class="auth-card">
      <div class="auth-header">
        <div class="logo">🔑</div>
        <h1>找回密码</h1>
        <p>通过邮箱验证码重置密码</p>
      </div>

      <el-form @submit.prevent="handleReset" class="auth-form">
        <el-form-item>
          <el-input
            v-model="form.email"
            placeholder="注册时使用的邮箱"
            size="large"
            prefix-icon="Message"
          />
        </el-form-item>
        <el-form-item>
          <div class="code-row">
            <el-input
              v-model="form.code"
              placeholder="验证码"
              size="large"
              prefix-icon="Key"
              class="code-input"
            />
            <el-button
              type="primary"
              size="large"
              :loading="sendingCode"
              :disabled="countdown > 0"
              @click="handleSendCode"
              class="code-btn"
            >
              {{ countdown > 0 ? `${countdown}s` : '发送验证码' }}
            </el-button>
          </div>
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.newPassword"
            type="password"
            placeholder="新密码（至少6位）"
            size="large"
            prefix-icon="Lock"
            show-password
          />
        </el-form-item>
        <el-form-item>
          <el-input
            v-model="form.confirmPassword"
            type="password"
            placeholder="确认新密码"
            size="large"
            prefix-icon="Lock"
            show-password
            @keyup.enter="handleReset"
          />
        </el-form-item>
        <el-button
          type="primary"
          size="large"
          :loading="loading"
          class="submit-btn"
          @click="handleReset"
        >
          重置密码
        </el-button>
      </el-form>

      <div class="auth-footer">
        <span>想起密码了？</span>
        <router-link to="/login">返回登录</router-link>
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
}

.auth-card {
  background: white;
  border-radius: 16px;
  padding: 48px 40px;
  width: 400px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.15);
}

.auth-header {
  text-align: center;
  margin-bottom: 36px;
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
  font-size: 14px;
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.code-row {
  display: flex;
  gap: 8px;
  width: 100%;
}

.code-input {
  flex: 1;
}

.code-btn {
  flex-shrink: 0;
  height: 40px;
  border-radius: 8px;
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
