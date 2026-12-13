<template>
  <div class="login-page">
    <div class="form-card">
      <h2 class="form-title">登录</h2>

      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        class="login-form"
        @submit.prevent="submit"
      >
        <el-form-item label="账号" prop="username">
          <el-input v-model="form.username" size="large" placeholder="请输入用户名" autocomplete="username">
            <template #prefix>
              <el-icon><User /></el-icon>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item label="密码" prop="password">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            placeholder="请输入密码"
            autocomplete="current-password"
            @keyup.enter="submit"
          >
            <template #prefix>
              <el-icon><Lock /></el-icon>
            </template>
          </el-input>
        </el-form-item>
      </el-form>

      <el-alert v-if="error" :title="error" type="error" :closable="false" class="error-alert" />

      <el-button type="primary" size="large" class="submit-btn" :loading="loading" @click="submit">
        登录
      </el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { useAuthStore } from '@/store/auth'
import { apiErrorMessage } from '@/api/client'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()

const formRef = ref<FormInstance>()
const loading = ref(false)
const error = ref('')
const form = reactive({ username: '', password: '' })

const rules: FormRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}

async function submit() {
  if (!formRef.value) {
    return
  }
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) {
    return
  }
  loading.value = true
  error.value = ''
  try {
    await auth.login(form.username.trim(), form.password)
    ElMessage.success('登录成功')
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    await router.replace(redirect)
  } catch (e) {
    error.value = apiErrorMessage(e, '登录失败')
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-page {
  position: relative;
  overflow: hidden;
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background:
    radial-gradient(1100px 560px at 12% 8%, rgba(31, 111, 235, 0.22), transparent 62%),
    radial-gradient(900px 520px at 88% 92%, rgba(99, 102, 241, 0.2), transparent 60%),
    linear-gradient(140deg, #eef4ff 0%, #f6f8fc 46%, #e9f0fb 100%);
}

/* 背景装饰光斑（不参与布局，不影响可读性） */
.login-page::before,
.login-page::after {
  content: '';
  position: absolute;
  border-radius: 50%;
  filter: blur(2px);
  pointer-events: none;
}

.login-page::before {
  width: 460px;
  height: 460px;
  top: -160px;
  right: -120px;
  background: radial-gradient(circle at 35% 35%, rgba(31, 111, 235, 0.28), rgba(31, 111, 235, 0) 70%);
}

.login-page::after {
  width: 520px;
  height: 520px;
  bottom: -220px;
  left: -160px;
  background: radial-gradient(circle at 65% 65%, rgba(99, 102, 241, 0.24), rgba(99, 102, 241, 0) 70%);
}

.form-card {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 400px;
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(8px);
  border: 1px solid var(--app-border);
  border-radius: 16px;
  box-shadow: 0 24px 60px -32px rgba(16, 24, 40, 0.35), 0 2px 6px rgba(16, 24, 40, 0.04);
  padding: 36px 32px;
}

.form-title {
  margin: 0 0 24px;
  font-size: 22px;
  font-weight: 700;
  color: var(--app-text);
  text-align: center;
}

.login-form :deep(.el-form-item__label) {
  font-weight: 500;
  color: var(--app-text-secondary);
  padding-bottom: 6px;
}

.error-alert {
  margin-bottom: 16px;
}

.submit-btn {
  width: 100%;
  height: 42px;
  font-size: 15px;
  border-radius: 10px;
}

@media (max-width: 900px) {
  .form-card {
    box-shadow: none;
    border: none;
    padding: 24px 4px;
  }
}
</style>
