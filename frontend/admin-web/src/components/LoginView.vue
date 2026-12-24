<script setup lang="ts">
import { ref } from 'vue'
import { useAdminStore } from '../composables/useAdminStore'

const store = useAdminStore()
const username = ref('admin')
const password = ref('123456')
const showPwd = ref(false)
const submitting = ref(false)

async function handleSubmit() {
  if (!username.value.trim() || !password.value) {
    store.showToast('请输入管理员账号和密码', 'warning')
    return
  }
  submitting.value = true
  try {
    await store.login(username.value, password.value)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <div class="login-card card">
      <div class="login-brand">
        <img src="/jobmeet.svg" width="28" height="28" alt="" />
        <div>
          <div class="login-brand-name">职遇 JobMeet</div>
          <div class="login-brand-sub">平台运营与风控管理后台</div>
        </div>
      </div>

      <form class="login-form" @submit.prevent="handleSubmit">
        <div class="form-group">
          <label class="form-label" for="admin-username">管理员账号</label>
          <input
            id="admin-username"
            v-model="username"
            class="input"
            type="text"
            autocomplete="username"
            placeholder="请输入管理员账号"
          />
        </div>

        <div class="form-group">
          <label class="form-label" for="admin-password">登录密码</label>
          <div class="pwd-wrap">
            <input
              id="admin-password"
              v-model="password"
              class="input pwd-input"
              :type="showPwd ? 'text' : 'password'"
              autocomplete="current-password"
              placeholder="请输入密码"
            />
            <button
              type="button"
              class="pwd-toggle"
              :aria-label="showPwd ? '隐藏密码' : '显示密码'"
              @click="showPwd = !showPwd"
            >
              {{ showPwd ? '隐藏' : '显示' }}
            </button>
          </div>
        </div>

        <button type="submit" class="btn btn-primary login-btn" :disabled="submitting">
          {{ submitting ? '正在验证身份...' : '登录管理后台' }}
        </button>
      </form>

      <div class="login-hint">
        演示管理员账号：<code>admin</code> / <code>123456</code>
      </div>
    </div>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  background: var(--bg-page);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
}

.login-card {
  width: 100%;
  max-width: 400px;
  padding: 32px 28px;
}

.login-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 24px;
}

.login-brand-name {
  font-size: 18px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 24px;
}

.login-brand-sub {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.login-btn {
  width: 100%;
  height: 38px;
  margin-top: 6px;
}

.pwd-wrap {
  position: relative;
  display: flex;
  align-items: center;
}

.pwd-input {
  padding-right: 54px;
}

.pwd-toggle {
  position: absolute;
  right: 8px;
  border: none;
  background: transparent;
  color: var(--text-muted);
  font-size: 12px;
  padding: 3px 6px;
  border-radius: 4px;
  cursor: pointer;
}

.pwd-toggle:hover {
  color: var(--primary);
  background: var(--bg-subtle);
}

.login-hint {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--border-light);
  font-size: 12px;
  color: var(--text-muted);
  text-align: center;
}

.login-hint code {
  padding: 1px 5px;
  border-radius: 4px;
  background: var(--bg-subtle);
  color: var(--text-secondary);
}
</style>
