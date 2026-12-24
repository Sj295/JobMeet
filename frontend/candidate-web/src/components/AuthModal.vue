<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import Icon from './Icon.vue'

const store = useCandidateStore()
const submitting = ref(false)
const mode = ref<'login' | 'register'>('login')
const showLoginPwd = ref(false)
const showRegPwd = ref(false)

const loginForm = reactive({
  username: 'cand_demo',
  password: '123456'
})

const registerForm = reactive({
  username: '',
  password: '',
  realName: '',
  email: '',
  phone: ''
})

watch(
  () => store.authModalOpen.value,
  (open) => {
    if (open) {
      mode.value = store.authModalMode.value
    }
  }
)

async function handleLogin() {
  if (!loginForm.username.trim() || !loginForm.password) {
    store.showToast('请输入账号和密码', 'warning')
    return
  }
  submitting.value = true
  try {
    await store.login(loginForm.username, loginForm.password)
  } finally {
    submitting.value = false
  }
}

async function handleRegister() {
  if (!registerForm.username.trim() || !registerForm.realName.trim()) {
    store.showToast('请填写登录账号和真实姓名', 'warning')
    return
  }
  if (registerForm.password.length < 6) {
    store.showToast('密码长度不能少于 6 位', 'warning')
    return
  }
  submitting.value = true
  try {
    await store.register(registerForm)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="store.authModalOpen.value" class="auth-overlay" @click.self="store.closeAuthModal()">
      <div class="auth-card card" role="dialog" aria-modal="true">
        <div class="auth-top">
          <div class="auth-brand">
            <img src="/jobmeet.svg" width="26" height="26" alt="" />
            <div>
              <div class="auth-brand-title">职遇 JobMeet · 应聘端</div>
              <div class="auth-brand-sub">聊聊想做的工作，看看有哪些机会。</div>
            </div>
          </div>
          <button type="button" class="btn-icon" aria-label="关闭" @click="store.closeAuthModal()">
            <Icon name="x" :size="18" />
          </button>
        </div>

        <div class="auth-tabs">
          <button
            type="button"
            class="auth-tab"
            :class="{ active: mode === 'login' }"
            @click="mode = 'login'"
          >
            账号登录
          </button>
          <button
            type="button"
            class="auth-tab"
            :class="{ active: mode === 'register' }"
            @click="mode = 'register'"
          >
            新用户注册
          </button>
        </div>

        <form v-if="mode === 'login'" class="auth-form" @submit.prevent="handleLogin">
          <div class="form-group">
            <label class="form-label" for="cand-username">求职者账号</label>
            <input
              id="cand-username"
              v-model="loginForm.username"
              class="input"
              type="text"
              autocomplete="username"
              placeholder="请输入账号"
            />
          </div>
          <div class="form-group">
            <label class="form-label" for="cand-password">登录密码</label>
            <div class="pwd-wrap">
              <input
                id="cand-password"
                v-model="loginForm.password"
                class="input pwd-input"
                :type="showLoginPwd ? 'text' : 'password'"
                autocomplete="current-password"
                placeholder="请输入密码"
              />
              <button
                type="button"
                class="pwd-toggle"
                :aria-label="showLoginPwd ? '隐藏密码' : '显示密码'"
                @click="showLoginPwd = !showLoginPwd"
              >
                {{ showLoginPwd ? '隐藏' : '显示' }}
              </button>
            </div>
          </div>
          <button type="submit" class="btn btn-primary auth-submit" :disabled="submitting">
            {{ submitting ? '正在登录...' : '立即登录' }}
          </button>
          <div class="auth-hint">
            演示求职者账号：<code>cand_demo</code> / <code>123456</code>
          </div>
        </form>

        <form v-else class="auth-form" @submit.prevent="handleRegister">
          <div class="form-row-2">
            <div class="form-group">
              <label class="form-label">登录账号 <span class="form-required">*</span></label>
              <input v-model="registerForm.username" class="input" type="text" placeholder="英文字母/数字" />
            </div>
            <div class="form-group">
              <label class="form-label">姓名 <span class="form-required">*</span></label>
              <input v-model="registerForm.realName" class="input" type="text" placeholder="用于简历与投递展示" />
            </div>
          </div>
          <div class="form-group">
            <label class="form-label" for="cand-reg-pwd">设置密码 <span class="form-required">*</span></label>
            <div class="pwd-wrap">
              <input
                id="cand-reg-pwd"
                v-model="registerForm.password"
                class="input pwd-input"
                :type="showRegPwd ? 'text' : 'password'"
                placeholder="至少 6 位字符"
              />
              <button
                type="button"
                class="pwd-toggle"
                :aria-label="showRegPwd ? '隐藏密码' : '显示密码'"
                @click="showRegPwd = !showRegPwd"
              >
                {{ showRegPwd ? '隐藏' : '显示' }}
              </button>
            </div>
          </div>
          <div class="form-row-2">
            <div class="form-group">
              <label class="form-label">联系邮箱</label>
              <input v-model="registerForm.email" class="input" type="email" placeholder="选填" />
            </div>
            <div class="form-group">
              <label class="form-label">手机号</label>
              <input v-model="registerForm.phone" class="input" type="tel" placeholder="选填" />
            </div>
          </div>
          <button type="submit" class="btn btn-primary auth-submit" :disabled="submitting">
            {{ submitting ? '正在创建账号...' : '注册并登录' }}
          </button>
        </form>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.auth-overlay {
  position: fixed;
  inset: 0;
  background: rgba(29, 33, 41, 0.44);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
  z-index: 1100;
}

.auth-card {
  width: 100%;
  max-width: 430px;
  padding: 22px 24px 24px;
}

.auth-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.auth-brand {
  display: flex;
  align-items: center;
  gap: 10px;
}

.auth-brand-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}

.auth-brand-sub {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}

.auth-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 4px;
  padding: 3px;
  border-radius: 7px;
  background: var(--bg-hover);
  margin-bottom: 18px;
}

.auth-tab {
  height: 32px;
  border: none;
  border-radius: 5px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13.5px;
  font-weight: 500;
  cursor: pointer;
}

.auth-tab.active {
  background: var(--bg-card);
  color: var(--primary);
  box-shadow: 0 1px 2px rgba(29, 33, 41, 0.08);
}

.auth-form {
  display: flex;
  flex-direction: column;
}

.form-row-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.auth-submit {
  width: 100%;
  height: 40px;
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
  padding: 4px 6px;
  border-radius: 4px;
  cursor: pointer;
}

.pwd-toggle:hover {
  color: var(--primary);
  background: var(--bg-subtle);
}

.auth-hint {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
  text-align: center;
  font-size: 12px;
  color: var(--text-muted);
}

.auth-hint code {
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--bg-subtle);
  color: var(--text-secondary);
}

@media (max-width: 480px) {
  .form-row-2 {
    grid-template-columns: 1fr;
  }
}
</style>
