<template>
  <el-dialog
    v-model="visible"
    title="个人资料"
    width="500px"
    :before-close="handleClose"
  >
    <el-form :model="form" :rules="rules" ref="formRef" label-width="80px">
      <!-- 头像上传 -->
      <el-form-item label="头像">
        <div class="avatar-upload">
          <el-avatar :size="80" :src="resolveMediaUrl(form.avatarUrl)">
            {{ form.username?.charAt(0).toUpperCase() }}
          </el-avatar>
          <div class="upload-actions">
            <el-button size="small" type="primary" @click="triggerFileSelect">选择头像</el-button>
            <el-button v-if="form.avatarUrl" size="small" @click="form.avatarUrl = ''">
              移除头像
            </el-button>
            <input
              ref="fileInputRef"
              type="file"
              accept="image/*"
              style="display: none"
              @change="onFileSelected"
            />
          </div>
        </div>
      </el-form-item>

      <!-- 用户名 -->
      <el-form-item label="用户名" prop="username">
        <el-input v-model="form.username" placeholder="请输入用户名" />
      </el-form-item>

      <!-- 邮箱 -->
      <el-form-item label="邮箱" prop="email">
        <el-input v-model="form.email" placeholder="请输入邮箱" />
      </el-form-item>

      <!-- 手机号 -->
      <el-form-item label="手机号" prop="phone">
        <el-input v-model="form.phone" placeholder="请输入手机号" />
      </el-form-item>

      <!-- 个性签名 -->
      <el-form-item label="个性签名">
        <el-input
          v-model="form.signature"
          type="textarea"
          :rows="3"
          placeholder="写点什么介绍一下自己吧..."
          maxlength="200"
          show-word-limit
        />
      </el-form-item>
    </el-form>

    <template #footer>
      <div class="dialog-footer">
        <el-button @click="handleClose">取消</el-button>
        <el-button type="primary" :loading="saving" @click="handleSave">
          保存
        </el-button>
      </div>
    </template>
  </el-dialog>

  <!-- 头像裁剪弹窗 -->
  <el-dialog
    v-model="cropDialogVisible"
    title="裁剪头像"
    width="500px"
    :close-on-click-modal="false"
  >
    <div class="cropper-container">
      <Cropper
        ref="cropperRef"
        class="cropper"
        :src="cropImageSrc"
        :stencil-props="{ aspectRatio: 1 }"
        :stencil-component="CircleStencil"
      />
    </div>
    <template #footer>
      <el-button @click="cropDialogVisible = false">取消</el-button>
      <el-button type="primary" :loading="uploading" @click="confirmCrop">确认裁剪并上传</el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { ref, reactive, watch } from 'vue'
import { ElMessage, type FormInstance } from 'element-plus'
import { Cropper, CircleStencil } from 'vue-advanced-cropper'
import 'vue-advanced-cropper/dist/style.css'
import { useAuthStore } from '@/stores/auth'
import { userApi, type UpdateProfileData } from '@/api/user'
import { fileApi } from '@/api/message'
import { resolveMediaUrl } from '@/utils/media'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  'updated': []
}>()

const authStore = useAuthStore()
const formRef = ref<FormInstance>()
const saving = ref(false)
const fileInputRef = ref<HTMLInputElement>()
const cropperRef = ref<InstanceType<typeof Cropper>>()
const cropDialogVisible = ref(false)
const cropImageSrc = ref('')
const uploading = ref(false)

const visible = ref(props.modelValue)
const form = reactive({
  username: '',
  email: '',
  phone: '',
  avatarUrl: '',
  signature: ''
})

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    { min: 2, max: 20, message: '用户名长度在 2 到 20 个字符', trigger: 'blur' }
  ],
  email: [
    { type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' }
  ],
  phone: [
    { pattern: /^1[3-9]\d{9}$/, message: '请输入正确的手机号', trigger: 'blur' }
  ]
}

watch(() => props.modelValue, (val) => {
  visible.value = val
  if (val && authStore.user) {
    // 初始化表单数据
    Object.assign(form, {
      username: authStore.user.username || '',
      email: authStore.user.email || '',
      phone: authStore.user.phone || '',
      avatarUrl: authStore.user.avatarUrl || '',
      signature: authStore.user.signature || ''
    })
  }
})

watch(visible, (val) => {
  emit('update:modelValue', val)
})

function handleClose() {
  visible.value = false
}

function triggerFileSelect() {
  fileInputRef.value?.click()
}

function onFileSelected(e: Event) {
  const target = e.target as HTMLInputElement
  const file = target.files?.[0]
  if (!file) return
  if (!file.type.startsWith('image/')) {
    ElMessage.error('只能上传图片格式!')
    return
  }
  const reader = new FileReader()
  reader.onload = (ev) => {
    cropImageSrc.value = ev.target?.result as string
    cropDialogVisible.value = true
  }
  reader.readAsDataURL(file)
  // 重置input以允许再次选择同一文件
  target.value = ''
}

async function confirmCrop() {
  if (!cropperRef.value) return
  uploading.value = true
  try {
    const { canvas } = cropperRef.value.getResult()
    if (!canvas) {
      ElMessage.error('裁剪失败')
      return
    }
    const blob = await new Promise<Blob>((resolve, reject) => {
      canvas.toBlob((b: Blob | null) => {
        if (b) resolve(b)
        else reject(new Error('转换失败'))
      }, 'image/png')
    })
    const file = new File([blob], 'avatar.png', { type: 'image/png' })
    const res = await fileApi.upload(file)
    form.avatarUrl = res.data.data
    cropDialogVisible.value = false
    ElMessage.success('头像上传成功')
  } catch {
    ElMessage.error('头像上传失败')
  } finally {
    uploading.value = false
  }
}

async function handleSave() {
  if (!formRef.value) return

  try {
    await formRef.value.validate()
    saving.value = true

    const updateData: UpdateProfileData = {}
    
    // 只更新有变化的字段
    if (form.username !== authStore.user?.username) {
      updateData.username = form.username
    }
    if (form.email !== authStore.user?.email) {
      updateData.email = form.email
    }
    if (form.phone !== authStore.user?.phone) {
      updateData.phone = form.phone
    }
    if (form.avatarUrl !== authStore.user?.avatarUrl) {
      updateData.avatarUrl = form.avatarUrl
    }
    if (form.signature !== authStore.user?.signature) {
      updateData.signature = form.signature
    }

    if (Object.keys(updateData).length === 0) {
      ElMessage.info('没有需要更新的内容')
      handleClose()
      return
    }

    const res = await userApi.updateProfile(updateData)
    
    // 更新本地用户信息（整体重新赋值确保响应式触发）
    if (authStore.user) {
      const updated = res.data.data
      authStore.user = {
        ...authStore.user,
        username: updated.username,
        email: updated.email,
        phone: updated.phone,
        avatarUrl: updated.avatarUrl,
        publicKey: updated.publicKey,
        signature: updated.signature,
      }
      localStorage.setItem('user', JSON.stringify(authStore.user))
    }

    ElMessage.success('个人资料更新成功')
    emit('updated')
    handleClose()
  } catch (error: any) {
    ElMessage.error(error.response?.data?.message || '更新失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.avatar-upload {
  display: flex;
  align-items: center;
  gap: 16px;
}

.upload-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.dialog-footer {
  text-align: right;
}

.cropper-container {
  height: 400px;
  width: 100%;
}

.cropper {
  height: 100%;
  width: 100%;
}
</style>
