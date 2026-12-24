<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { formatDateTime, useAdminStore } from '../composables/useAdminStore'
import Icon from './Icon.vue'

const store = useAdminStore()

const isFullscreen = ref(false)
const notifOpen = ref(false)
const userMenuOpen = ref(false)
const topbarRef = ref<HTMLElement | null>(null)

const avatarText = computed(() => {
  const name = store.currentUser.value?.realName || store.currentUser.value?.username || '管'
  return name.trim().slice(0, 1).toUpperCase()
})

const displayName = computed(() => store.currentUser.value?.realName || store.currentUser.value?.username || '平台管理员')

async function handleRefresh() {
  const ok = await store.refreshAll()
  if (ok) store.showToast('平台数据已刷新', 'success')
}

async function toggleFullscreen() {
  try {
    if (!document.fullscreenElement) {
      await document.documentElement.requestFullscreen()
      isFullscreen.value = true
    } else {
      await document.exitFullscreen()
      isFullscreen.value = false
    }
  } catch {
    store.showToast('当前浏览器环境暂不支持全屏切换', 'warning')
  }
}

function onFullscreenChange() {
  isFullscreen.value = Boolean(document.fullscreenElement)
}

function handleDocumentClick(e: MouseEvent) {
  if (!topbarRef.value) return
  if (!topbarRef.value.contains(e.target as Node)) {
    notifOpen.value = false
    userMenuOpen.value = false
  }
}

function toggleNotif() {
  notifOpen.value = !notifOpen.value
  if (notifOpen.value) userMenuOpen.value = false
}

function toggleUserMenu() {
  userMenuOpen.value = !userMenuOpen.value
  if (userMenuOpen.value) notifOpen.value = false
}

onMounted(() => {
  document.addEventListener('fullscreenchange', onFullscreenChange)
  document.addEventListener('click', handleDocumentClick)
})

onBeforeUnmount(() => {
  document.removeEventListener('fullscreenchange', onFullscreenChange)
  document.removeEventListener('click', handleDocumentClick)
})
</script>

<template>
  <header ref="topbarRef" class="topbar">
    <div class="topbar-left">
      <button
        type="button"
        class="btn-icon mobile-menu-btn"
        aria-label="展开导航菜单"
        @click="store.mobileSidebarOpen.value = !store.mobileSidebarOpen.value"
      >
        <Icon name="menu" :size="18" />
      </button>

      <button
        type="button"
        class="btn-icon desktop-collapse-btn"
        :title="store.sidebarCollapsed.value ? '展开左侧导航' : '收起左侧导航'"
        :aria-label="store.sidebarCollapsed.value ? '展开左侧导航' : '收起左侧导航'"
        @click="store.sidebarCollapsed.value = !store.sidebarCollapsed.value"
      >
        <Icon :name="store.sidebarCollapsed.value ? 'chevron-right' : 'chevron-left'" :size="16" />
      </button>

      <nav class="breadcrumb" aria-label="面包屑导航">
        <span class="crumb-parent">{{ store.currentMenuDef.value.group }}</span>
        <span class="crumb-sep">/</span>
        <span class="crumb-current">{{ store.currentMenuDef.value.label }}</span>
      </nav>
    </div>

    <div class="topbar-right">
      <span v-if="store.lastRefreshedAt.value" class="refresh-time" title="最近数据同步时间">
        更新于 {{ store.lastRefreshedAt.value }}
      </span>

      <button
        type="button"
        class="btn-icon"
        title="刷新数据"
        :disabled="store.refreshing.value"
        @click="handleRefresh"
      >
        <Icon name="refresh" :size="17" :class="{ spin: store.refreshing.value }" />
      </button>

      <!-- Notification Center -->
      <div class="dropdown-wrap">
        <button type="button" class="btn-icon" title="消息通知" aria-label="消息通知" @click.stop="toggleNotif">
          <Icon name="bell" :size="17" />
          <span v-if="store.unreadNotificationCount.value > 0" class="notif-badge td-num">
            {{ store.unreadNotificationCount.value > 9 ? '9+' : store.unreadNotificationCount.value }}
          </span>
        </button>

        <div v-if="notifOpen" class="notif-popover">
          <div class="notif-header">
            <span class="notif-title">消息通知</span>
            <div class="flex-center">
              <button
                v-if="store.notifications.value.some((n) => n.isRead === 0)"
                type="button"
                class="link-btn"
                style="padding: 2px 4px; font-size: 12px;"
                @click="store.markAllNotificationsRead()"
              >
                全部已读
              </button>
              <span class="text-xs text-muted">{{ store.unreadNotificationCount.value }} 条待关注</span>
            </div>
          </div>

          <div class="notif-body">
            <button
              v-if="store.pendingCompaniesCount.value > 0"
              type="button"
              class="notif-item unread"
              @click="notifOpen = false; store.setMenu('business-companies')"
            >
              <div class="notif-item-title">
                <span class="status-dot" style="background: var(--warning);" />
                待审核企业资质 ({{ store.pendingCompaniesCount.value }})
              </div>
              <div class="notif-item-desc">有新提交的企业入驻资料等待风控核验，点击前往审核。</div>
            </button>

            <button
              v-if="store.degradationAlertCount.value > 0"
              type="button"
              class="notif-item unread"
              @click="notifOpen = false; store.setMenu('ai-degradation')"
            >
              <div class="notif-item-title">
                <span class="status-dot" style="background: var(--danger);" />
                智能服务降级提醒
              </div>
              <div class="notif-item-desc">检测到智能体调用存在降级或异常记录，建议排查服务状态。</div>
            </button>

            <div
              v-for="item in store.notifications.value.slice(0, 6)"
              :key="item.id"
              class="notif-item"
              :class="{ unread: item.isRead === 0 }"
              @click="store.markNotificationRead(item)"
            >
              <div class="notif-item-title">
                <span v-if="item.isRead === 0" class="status-dot" style="background: var(--primary);" />
                {{ item.title }}
              </div>
              <div class="notif-item-desc">{{ item.content }}</div>
              <div class="notif-item-time">{{ formatDateTime(item.createdAt, true) }}</div>
            </div>

            <div
              v-if="!store.notifications.value.length && store.pendingCompaniesCount.value === 0 && store.degradationAlertCount.value === 0"
              class="notif-empty"
            >
              暂无新的系统通知
            </div>
          </div>

          <div class="notif-footer">
            <button type="button" class="link-btn" @click="notifOpen = false; store.setMenu('dashboard-todos')">
              查看全部待办事项
            </button>
          </div>
        </div>
      </div>

      <button
        type="button"
        class="btn-icon"
        :title="isFullscreen ? '退出全屏' : '全屏显示'"
        @click="toggleFullscreen"
      >
        <Icon :name="isFullscreen ? 'minimize' : 'maximize'" :size="17" />
      </button>

      <div class="topbar-divider" />

      <!-- Admin Avatar & Dropdown -->
      <div class="dropdown-wrap">
        <button type="button" class="user-trigger" @click.stop="toggleUserMenu">
          <span class="user-avatar" aria-hidden="true">{{ avatarText }}</span>
          <span class="user-name">{{ displayName }}</span>
          <Icon name="chevron-down" :size="14" class="text-muted" />
        </button>

        <div v-if="userMenuOpen" class="dropdown-menu user-dropdown">
          <div class="user-dropdown-head">
            <div class="user-dropdown-name">{{ displayName }}</div>
            <div class="user-dropdown-meta">{{ store.currentUser.value?.username || 'admin' }} · 平台管理员</div>
          </div>
          <div class="dropdown-divider" />
          <button
            type="button"
            class="dropdown-item"
            @click="userMenuOpen = false; store.setMenu('system-settings')"
          >
            <Icon name="settings" :size="14" />
            <span>系统设置</span>
          </button>
          <button
            type="button"
            class="dropdown-item"
            @click="userMenuOpen = false; store.setMenu('system-logs')"
          >
            <Icon name="file-text" :size="14" />
            <span>操作日志</span>
          </button>
          <div class="dropdown-divider" />
          <button
            type="button"
            class="dropdown-item danger"
            @click="userMenuOpen = false; store.logout()"
          >
            <Icon name="logout" :size="14" />
            <span>退出登录</span>
          </button>
        </div>
      </div>
    </div>
  </header>
</template>

<style scoped>
.topbar {
  position: sticky;
  top: 0;
  height: var(--topbar-height);
  background: var(--bg-card);
  border-bottom: 1px solid var(--border);
  padding: 0 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  z-index: 200;
}

.topbar-left {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.mobile-menu-btn {
  display: none;
}

.desktop-collapse-btn {
  display: inline-flex;
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  white-space: nowrap;
}

.crumb-parent {
  color: var(--text-muted);
}

.crumb-sep {
  color: #C9CDD4;
}

.crumb-current {
  color: var(--text-primary);
  font-weight: 500;
}

.topbar-right {
  display: flex;
  align-items: center;
  gap: 6px;
}

.refresh-time {
  font-size: 12px;
  color: var(--text-muted);
  margin-right: 4px;
  font-variant-numeric: tabular-nums;
}

.notif-badge {
  position: absolute;
  top: 2px;
  right: 2px;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 999px;
  background: var(--danger);
  color: #FFFFFF;
  font-size: 10px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border: 1.5px solid #FFFFFF;
}

.topbar-divider {
  width: 1px;
  height: 20px;
  background: var(--border);
  margin: 0 6px;
}

.user-trigger {
  height: 36px;
  padding: 0 8px 0 4px;
  border: 1px solid transparent;
  border-radius: 6px;
  background: transparent;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  transition: background-color 0.14s ease;
}

.user-trigger:hover {
  background: var(--bg-subtle);
}

.user-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--primary-soft);
  color: var(--primary);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.user-name {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
  max-width: 130px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-dropdown {
  min-width: 190px;
}

.user-dropdown-head {
  padding: 8px 10px;
}

.user-dropdown-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
}

.user-dropdown-meta {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}

.notif-popover {
  position: absolute;
  right: 0;
  top: calc(100% + 6px);
  width: 340px;
  background: var(--bg-card);
  border: 1px solid var(--border);
  border-radius: 10px;
  box-shadow: var(--shadow-popover);
  z-index: 500;
  overflow: hidden;
}

.notif-header {
  padding: 12px 16px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.notif-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}

.notif-body {
  max-height: 320px;
  overflow-y: auto;
}

.notif-item {
  width: 100%;
  display: block;
  text-align: left;
  background: transparent;
  border: none;
  border-bottom: 1px solid var(--border-light);
  padding: 12px 16px;
  cursor: pointer;
  transition: background-color 0.12s ease;
}

.notif-item:hover {
  background: var(--bg-subtle);
}

.notif-item.unread {
  background: #FAFBFF;
}

.notif-item-title {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
}

.notif-item-desc {
  margin-top: 4px;
  font-size: 12px;
  color: var(--text-secondary);
  line-height: 1.45;
}

.notif-item-time {
  margin-top: 4px;
  font-size: 11px;
  color: var(--text-muted);
}

.notif-empty {
  padding: 32px 16px;
  text-align: center;
  font-size: 13px;
  color: var(--text-muted);
}

.notif-footer {
  padding: 8px 16px;
  border-top: 1px solid var(--border-light);
  text-align: center;
  background: var(--bg-subtle);
}

@media (max-width: 860px) {
  .mobile-menu-btn {
    display: inline-flex;
  }
  .desktop-collapse-btn {
    display: none;
  }
  .refresh-time,
  .user-name {
    display: none;
  }
}
</style>
