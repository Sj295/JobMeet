<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'

const store = useRecruiterStore()
const mode = ref<'login' | 'register'>('login')
const submitting = ref(false)
const showLoginPwd = ref(false)
const showRegPwd = ref(false)

const loginForm = reactive({
  username: 'hr_demo',
  password: '123456'
})

const registerForm = reactive({
  username: '',
  password: '',
  realName: '',
  email: '',
  phone: ''
})

async function handleLogin() {
  if (!loginForm.username.trim() || !loginForm.password) {
    store.showToast('请输入 HR 账号和密码', 'warning')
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
  <div class="login-page">
    <div class="login-card card">
      <div class="login-brand">
        <img src="/jobmeet.svg" width="28" height="28" alt="" />
        <div>
          <div class="login-brand-name">职遇 JobMeet · 企业招聘工作台</div>
          <div class="login-brand-sub">写好一份职位介绍，认识下一位同事。</div>
        </div>
      </div>

      <div class="mode-tabs">
        <button type="button" class="m-tab" :class="{ active: mode === 'login' }" @click="mode = 'login'">HR 登录</button>
        <button type="button" class="m-tab" :class="{ active: mode === 'register' }" @click="mode = 'register'">注册企业招聘账号</button>
      </div>

      <form v-if="mode === 'login'" class="login-form" @submit.prevent="handleLogin">
        <div class="form-group">
          <label class="form-label" for="hr-username">企业 HR 账号</label>
          <input id="hr-username" v-model="loginForm.username" class="input" type="text" autocomplete="username" placeholder="请输入 HR 账号" />
        </div>
        <div class="form-group">
          <label class="form-label" for="hr-password">登录密码</label>
          <div class="pwd-wrap">
            <input
              id="hr-password"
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
        <button type="submit" class="btn btn-primary login-btn" :disabled="submitting">
          {{ submitting ? '正在验证身份...' : '进入招聘工作台' }}
        </button>
        <div class="login-hint">
          <div>演示账号（密码均为 <code>123456</code>）：</div>
          <div style="margin-top: 4px;">
            <code>hr_demo</code>（星云智创） · <code>hr_cloud</code>（云脉数科）
          </div>
        </div>
      </form>

      <form v-else class="login-form" @submit.prevent="handleRegister">
        <div class="form-row-2">
          <div class="form-group">
            <label class="form-label" for="hr-reg-username">登录账号 <span class="form-required">*</span></label>
            <input id="hr-reg-username" v-model="registerForm.username" class="input" type="text" required placeholder="英文字母/数字" />
          </div>
          <div class="form-group">
            <label class="form-label" for="hr-reg-name">HR 姓名 <span class="form-required">*</span></label>
            <input id="hr-reg-name" v-model="registerForm.realName" class="input" type="text" required placeholder="真实姓名" />
          </div>
        </div>
        <div class="form-group">
          <label class="form-label" for="hr-reg-pwd">设置密码 <span class="form-required">*</span></label>
          <div class="pwd-wrap">
            <input
              id="hr-reg-pwd"
              v-model="registerForm.password"
              class="input pwd-input"
              :type="showRegPwd ? 'text' : 'password'"
              required
              minlength="6"
              placeholder="至少 6 位"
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
            <label class="form-label" for="hr-reg-email">企业邮箱</label>
            <input id="hr-reg-email" v-model="registerForm.email" class="input" type="email" placeholder="选填" />
          </div>
          <div class="form-group">
            <label class="form-label" for="hr-reg-phone">联系电话</label>
            <input id="hr-reg-phone" v-model="registerForm.phone" class="input" type="tel" placeholder="选填" />
          </div>
        </div>
        <button type="submit" class="btn btn-primary login-btn" :disabled="submitting">
          {{ submitting ? '正在创建...' : '注册账号并进入企业入驻' }}
        </button>
      </form>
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
.login-card { width: 100%; max-width: 420px; padding: 30px 28px; }
.login-brand { display: flex; align-items: center; gap: 12px; margin-bottom: 20px; }
.login-brand-name { font-size: 17px; font-weight: 600; color: var(--text-primary); }
.login-brand-sub { font-size: 12px; color: var(--text-muted); margin-top: 2px; }
.mode-tabs {
  display: grid; grid-template-columns: 1fr 1fr; gap: 4px;
  padding: 3px; border-radius: 7px; background: var(--bg-hover); margin-bottom: 18px;
}
.m-tab {
  height: 30px; border: none; border-radius: 5px; background: transparent;
  color: var(--text-secondary); font-size: 13px; font-weight: 500; cursor: pointer;
}
.m-tab.active { background: #FFFFFF; color: var(--primary); box-shadow: 0 1px 2px rgba(29, 33, 41, 0.08); }
.login-form { display: flex; flex-direction: column; }
.login-btn { width: 100%; height: 38px; margin-top: 6px; }
.pwd-wrap { position: relative; display: flex; align-items: center; }
.pwd-input { padding-right: 54px; }
.pwd-toggle {
  position: absolute; right: 8px; border: none; background: transparent;
  color: var(--text-muted); font-size: 12px; padding: 3px 6px; border-radius: 4px; cursor: pointer;
}
.pwd-toggle:hover { color: var(--primary); background: var(--bg-subtle); }
.login-hint {
  margin-top: 16px; padding-top: 14px; border-top: 1px solid var(--border-light);
  font-size: 12px; color: var(--text-muted); text-align: center; line-height: 1.6;
}
.login-hint code { padding: 1px 5px; border-radius: 4px; background: var(--bg-subtle); color: var(--text-secondary); }
</style>
