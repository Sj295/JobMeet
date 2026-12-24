<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { CandidateRoute } from '../types'
import Icon from './Icon.vue'

const store = useCandidateStore()
const userMenuOpen = ref(false)
const mobileChannelsOpen = ref(false)
const headerRef = ref<HTMLElement | null>(null)

const NAV_ITEMS: { key: CandidateRoute; label: string; shortLabel: string; icon: string }[] = [
  { key: 'home', label: '首页', shortLabel: '首页', icon: 'home' },
  { key: 'jobs', label: '找工作', shortLabel: '职位', icon: 'briefcase' },
  { key: 'companies', label: '找公司', shortLabel: '公司', icon: 'building' },
  { key: 'campus', label: '校园招聘', shortLabel: '校招', icon: 'graduation' },
  { key: 'jobfairs', label: '招聘会', shortLabel: '招聘会', icon: 'calendar' },
  { key: 'ai-assistant', label: 'AI 求职助手', shortLabel: 'AI 助手', icon: 'sparkles' }
]

const displayName = computed(
  () => store.user.value?.realName || store.user.value?.username || '求职者'
)
const avatarChar = computed(() => displayName.value.trim().slice(0, 1).toUpperCase())

function isRouteActive(key: CandidateRoute): boolean {
  if (key === 'jobs' && store.activeRoute.value === 'job-detail') return true
  return store.activeRoute.value === key
}

function handleOutsideClick(e: MouseEvent) {
  if (!headerRef.value?.contains(e.target as Node)) {
    userMenuOpen.value = false
    mobileChannelsOpen.value = false
  }
}

onMounted(() => document.addEventListener('click', handleOutsideClick))
onBeforeUnmount(() => document.removeEventListener('click', handleOutsideClick))
</script>

<template>
  <header ref="headerRef" class="top-nav">
    <div class="top-nav-inner">
      <div class="nav-left">
        <button type="button" class="brand-btn" @click="store.navigate('home')">
          <img src="/jobmeet.svg" width="26" height="26" alt="" />
          <span class="brand-name">职遇 JobMeet</span>
        </button>

        <nav class="primary-nav" aria-label="主导航">
          <button
            v-for="item in NAV_ITEMS"
            :key="item.key"
            type="button"
            class="nav-item"
            :class="{ active: isRouteActive(item.key) }"
            @click="store.navigate(item.key)"
          >
            <span>{{ item.label }}</span>
          </button>
        </nav>
      </div>

      <div class="nav-right">
        <div class="mobile-channels-wrap">
          <button
            type="button"
            class="mobile-channel-trigger"
            aria-label="更多频道"
            @click.stop="mobileChannelsOpen = !mobileChannelsOpen; userMenuOpen = false"
          >
            <Icon name="building" :size="15" />
            <span>频道</span>
            <Icon name="chevron-down" :size="12" />
          </button>
          <div v-if="mobileChannelsOpen" class="avatar-menu" style="width: 168px;">
            <button
              type="button"
              class="menu-item"
              @click="mobileChannelsOpen = false; store.navigate('companies')"
            >
              <Icon name="building" :size="14" />
              <span>找公司</span>
            </button>
            <button
              type="button"
              class="menu-item"
              @click="mobileChannelsOpen = false; store.navigate('campus')"
            >
              <Icon name="graduation" :size="14" />
              <span>校园招聘</span>
            </button>
            <button
              type="button"
              class="menu-item"
              @click="mobileChannelsOpen = false; store.navigate('jobfairs')"
            >
              <Icon name="calendar" :size="14" />
              <span>专场招聘会</span>
            </button>
          </div>
        </div>

        <button
          type="button"
          class="msg-entry"
          :class="{ active: store.activeRoute.value === 'messages' }"
          @click="store.navigate('messages')"
        >
          <Icon name="message-circle" :size="16" />
          <span>消息</span>
          <span v-if="store.unreadNotifCount.value > 0" class="msg-badge td-num">
            {{ store.unreadNotifCount.value > 99 ? '99+' : store.unreadNotifCount.value }}
          </span>
        </button>

        <template v-if="!store.loggedIn.value">
          <button type="button" class="btn btn-sm" @click="store.openAuthModal('register')">注册</button>
          <button type="button" class="btn btn-sm btn-primary" @click="store.openAuthModal('login')">登录</button>
        </template>

        <div v-else class="dropdown-wrap">
          <button type="button" class="avatar-trigger" @click.stop="userMenuOpen = !userMenuOpen; mobileChannelsOpen = false">
            <span class="avatar-circle" aria-hidden="true">{{ avatarChar }}</span>
            <span class="avatar-name">{{ displayName }}</span>
            <Icon name="chevron-down" :size="14" class="text-muted" />
          </button>

          <div v-if="userMenuOpen" class="avatar-menu">
            <div class="menu-head">
              <div class="menu-name">{{ displayName }}</div>
              <div class="text-xs text-muted">{{ store.activeResume.value?.targetRole || '求职者账号' }}</div>
            </div>
            <div class="menu-divider" />
            <button type="button" class="menu-item" @click="userMenuOpen = false; store.navigate('profile', 'resume')">
              <Icon name="file-text" :size="14" />
              <span>我的在线简历</span>
            </button>
            <button type="button" class="menu-item" @click="userMenuOpen = false; store.navigate('profile', 'favorites')">
              <Icon name="star" :size="14" />
              <span>收藏职位 ({{ store.favoriteJobIds.value.length }})</span>
            </button>
            <button type="button" class="menu-item" @click="userMenuOpen = false; store.navigate('profile', 'applications')">
              <Icon name="briefcase" :size="14" />
              <span>投递记录 ({{ store.applications.value.length }})</span>
            </button>
            <button type="button" class="menu-item" @click="userMenuOpen = false; store.navigate('profile', 'interviews')">
              <Icon name="mic" :size="14" />
              <span>面试日程与 AI 面试</span>
            </button>
            <div class="menu-divider" />
            <button type="button" class="menu-item danger" @click="userMenuOpen = false; store.logout()">
              <Icon name="logout" :size="14" />
              <span>退出登录</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  </header>

  <!-- Mobile Bottom Bar -->
  <nav class="mobile-bottom-nav" aria-label="移动端导航">
    <button
      v-for="item in [
        { key: 'home', label: '首页', icon: 'home' },
        { key: 'jobs', label: '职位', icon: 'briefcase' },
        { key: 'ai-assistant', label: 'AI助手', icon: 'sparkles' },
        { key: 'messages', label: '消息', icon: 'message-circle' },
        { key: 'profile', label: '我的', icon: 'user' }
      ]"
      :key="item.key"
      type="button"
      class="m-tab"
      :class="{ active: store.activeRoute.value === item.key }"
      @click="store.navigate(item.key as CandidateRoute)"
    >
      <span class="m-icon">
        <Icon :name="item.icon" :size="18" />
        <span v-if="item.key === 'messages' && store.unreadNotifCount.value > 0" class="m-dot" />
      </span>
      <span class="m-label">{{ item.label }}</span>
    </button>
  </nav>
</template>

<style scoped>
.top-nav {
  position: sticky;
  top: 0;
  z-index: 250;
  height: var(--nav-height);
  background: #FFFFFF;
  border-bottom: 1px solid var(--border);
}

.top-nav-inner {
  max-width: var(--container-max);
  height: 100%;
  margin: 0 auto;
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.nav-left {
  display: flex;
  align-items: center;
  gap: 28px;
  min-width: 0;
  height: 100%;
}

.brand-btn {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  border: none;
  background: transparent;
  padding: 0;
  cursor: pointer;
  flex-shrink: 0;
}

.brand-name {
  font-size: 17px;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: -0.01em;
}

.primary-nav {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 100%;
}

.nav-item {
  position: relative;
  height: 100%;
  padding: 0 12px;
  border: none;
  background: transparent;
  color: var(--text-secondary);
  font-size: 14.5px;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  display: inline-flex;
  align-items: center;
  transition: color 0.14s ease;
}

.nav-item:hover {
  color: var(--primary);
}

.nav-item.active {
  color: var(--primary);
  font-weight: 600;
}

.nav-item.active::after {
  content: '';
  position: absolute;
  left: 14px;
  right: 14px;
  bottom: 0;
  height: 2.5px;
  border-radius: 2px 2px 0 0;
  background: var(--primary);
}

.nav-right {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.msg-entry {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 36px;
  padding: 0 10px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
}

.msg-entry:hover,
.msg-entry.active {
  background: var(--primary-soft);
  color: var(--primary);
}

.msg-badge {
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  background: var(--danger);
  color: #FFFFFF;
  font-size: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.dropdown-wrap {
  position: relative;
}

.avatar-trigger {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  height: 38px;
  padding: 0 8px 0 4px;
  border: 1px solid transparent;
  border-radius: 999px;
  background: transparent;
  cursor: pointer;
}

.avatar-trigger:hover {
  background: var(--bg-hover);
}

.avatar-circle {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: var(--primary-soft);
  color: var(--primary);
  border: 1px solid var(--primary-border);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.avatar-name {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-primary);
  max-width: 90px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.avatar-menu {
  position: absolute;
  right: 0;
  top: calc(100% + 8px);
  width: 210px;
  padding: 6px;
  background: #FFFFFF;
  border: 1px solid var(--border);
  border-radius: 10px;
  box-shadow: var(--shadow-popover);
  z-index: 400;
}

.menu-head {
  padding: 8px 10px;
}

.menu-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}

.menu-divider {
  height: 1px;
  background: var(--border-light);
  margin: 4px 0;
}

.menu-item {
  width: 100%;
  padding: 8px 10px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--text-primary);
  font-size: 13.5px;
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  text-align: left;
}

.menu-item:hover {
  background: var(--bg-subtle);
}

.menu-item.danger {
  color: var(--danger);
}

.menu-item.danger:hover {
  background: var(--danger-bg);
}

.mobile-bottom-nav {
  display: none;
}

.mobile-channels-wrap {
  display: none;
  position: relative;
}

.mobile-channel-trigger {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 36px;
  padding: 0 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--bg-subtle);
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}

@media (max-width: 1040px) {
  .nav-left { gap: 14px; }
  .nav-item { padding: 0 8px; font-size: 13.5px; }
}

@media (max-width: 820px) {
  .top-nav-inner { padding: 0 12px; }
  .primary-nav { display: none; }
  .mobile-channels-wrap { display: inline-block; }
  .avatar-name { display: none; }
  .msg-entry span:first-of-type { display: none; }
  .mobile-bottom-nav {
    position: fixed;
    left: 0;
    right: 0;
    bottom: 0;
    height: var(--mobile-tab-height);
    background: #FFFFFF;
    border-top: 1px solid var(--border);
    display: grid;
    grid-template-columns: repeat(5, 1fr);
    z-index: 300;
  }
  .m-tab {
    border: none;
    background: transparent;
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 2px;
    color: var(--text-muted);
    cursor: pointer;
  }
  .m-tab.active {
    color: var(--primary);
    font-weight: 600;
  }
  .m-icon {
    position: relative;
    display: inline-flex;
  }
  .m-dot {
    position: absolute;
    top: -1px;
    right: -4px;
    width: 7px;
    height: 7px;
    border-radius: 50%;
    background: var(--danger);
  }
  .m-label { font-size: 11px; }
}
</style>
