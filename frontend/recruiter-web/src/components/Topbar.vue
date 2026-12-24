<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import { formatDateTime, getNotificationCategoryLabel } from '../utils/format'
import Icon from './Icon.vue'

const store = useRecruiterStore()
const notifOpen = ref(false)
const userMenuOpen = ref(false)
const topbarRef = ref<HTMLElement | null>(null)

const displayName = computed(
  () => store.currentUser.value?.realName || store.currentUser.value?.username || '企业 HR'
)
const avatarChar = computed(() => displayName.value.trim().slice(0, 1).toUpperCase())

function handleOutside(e: MouseEvent) {
  if (!topbarRef.value?.contains(e.target as Node)) {
    notifOpen.value = false
    userMenuOpen.value = false
  }
}

async function handleRefresh() {
  const ok = await store.loadDashboard()
  if (ok) store.showToast('工作台数据已同步', 'success')
}

onMounted(() => document.addEventListener('click', handleOutside))
onBeforeUnmount(() => document.removeEventListener('click', handleOutside))
</script>

<template>
  <header ref="topbarRef" class="topbar">
    <div class="topbar-left">
      <button
        type="button"
        class="btn-icon mobile-menu-btn"
        aria-label="展开菜单"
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

      <nav class="breadcrumb" aria-label="面包屑">
        <span class="crumb-parent">{{ store.currentMenuDef.value.group }}</span>
        <span class="crumb-sep">/</span>
        <span class="crumb-current">{{ store.currentMenuDef.value.label }}</span>
      </nav>
    </div>

    <div class="topbar-right">
      <button
        v-if="!['job-publish', 'dashboard', 'jobs'].includes(store.activeMenu.value)"
        type="button"
        class="btn btn-sm btn-primary quick-pub"
        @click="store.editingJob.value = null; store.editingDraft.value = null; store.setMenu('job-publish')"
      >
        <Icon name="plus" :size="14" />
        <span>发布职位</span>
      </button>

      <span v-if="store.lastRefreshedAt.value" class="refresh-time">更新于 {{ store.lastRefreshedAt.value }}</span>

      <button type="button" class="btn-icon" title="刷新数据" aria-label="刷新数据" :disabled="store.refreshing.value" @click="handleRefresh">
        <Icon name="refresh" :size="16" :class="{ spin: store.refreshing.value }" />
      </button>

      <!-- Notifications -->
      <div class="dropdown-wrap">
        <button type="button" class="btn-icon" title="站内通知" aria-label="站内通知" @click.stop="notifOpen = !notifOpen; userMenuOpen = false">
          <Icon name="bell" :size="17" />
          <span v-if="store.unreadNotifCount.value > 0" class="notif-badge td-num">
            {{ store.unreadNotifCount.value > 9 ? '9+' : store.unreadNotifCount.value }}
          </span>
        </button>

        <div v-if="notifOpen" class="notif-popover">
          <div class="notif-head">
            <span class="notif-title">站内消息通知</span>
            <button v-if="store.unreadNotifCount.value > 0" type="button" class="link-btn" @click="store.markAllNotificationsRead()">
              全部已读
            </button>
          </div>
          <div class="notif-body">
            <div v-if="!store.notifications.value.length" class="notif-empty">暂无站内通知</div>
            <button
              v-for="n in store.notifications.value.slice(0, 8)"
              :key="n.id"
              type="button"
              class="notif-item"
              :class="{ unread: !n.isRead }"
              @click="store.markNotificationRead(n)"
            >
              <div class="flex-between" style="margin-bottom: 4px;">
                <span class="tag tag-primary">{{ getNotificationCategoryLabel(n.category) }}</span>
                <span class="text-xs text-muted">{{ formatDateTime(n.createdAt, true) }}</span>
              </div>
              <div class="notif-item-title">{{ n.title }}</div>
              <div class="notif-item-desc">{{ n.content }}</div>
            </button>
          </div>
        </div>
      </div>

      <div class="topbar-divider" />

      <!-- HR User Menu -->
      <div class="dropdown-wrap">
        <button type="button" class="user-trigger" @click.stop="userMenuOpen = !userMenuOpen; notifOpen = false">
          <span class="user-avatar" aria-hidden="true">{{ avatarChar }}</span>
          <span class="user-name">{{ displayName }}</span>
          <Icon name="chevron-down" :size="14" class="text-muted" />
        </button>

        <div v-if="userMenuOpen" class="dropdown-menu">
          <div style="padding: 8px 10px;">
            <div style="font-size: 13px; font-weight: 600;">{{ displayName }}</div>
            <div class="text-xs text-muted">{{ store.companyName.value }}</div>
          </div>
          <div class="dropdown-divider" />
          <button type="button" class="dropdown-item" @click="userMenuOpen = false; store.setMenu('company')">
            <Icon name="building" :size="14" />
            <span>企业资料与认证</span>
          </button>
          <div class="dropdown-divider" />
          <button type="button" class="dropdown-item danger" @click="userMenuOpen = false; store.logout()">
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
  gap: 14px;
  z-index: 200;
}
.topbar-left { display: flex; align-items: center; gap: 10px; min-width: 0; }
.mobile-menu-btn { display: none; }
.desktop-collapse-btn { display: inline-flex; }
.breadcrumb { display: flex; align-items: center; gap: 8px; font-size: 14px; white-space: nowrap; }
.crumb-parent { color: var(--text-muted); }
.crumb-sep { color: #C9CDD4; }
.crumb-current { color: var(--text-primary); font-weight: 500; }

.topbar-right { display: flex; align-items: center; gap: 8px; }
.refresh-time { font-size: 12px; color: var(--text-muted); font-variant-numeric: tabular-nums; }
.notif-badge {
  position: absolute; top: 2px; right: 2px; min-width: 16px; height: 16px; padding: 0 4px;
  border-radius: 999px; background: var(--danger); color: #FFFFFF; font-size: 10px;
  font-weight: 600; display: inline-flex; align-items: center; justify-content: center;
  border: 1.5px solid #FFFFFF;
}
.topbar-divider { width: 1px; height: 20px; background: var(--border); margin: 0 4px; }
.user-trigger {
  height: 34px; padding: 0 8px 0 4px; border: none; border-radius: 6px;
  background: transparent; display: inline-flex; align-items: center; gap: 8px; cursor: pointer;
}
.user-trigger:hover { background: var(--bg-subtle); }
.user-avatar {
  width: 28px; height: 28px; border-radius: 50%; background: var(--primary-soft);
  color: var(--primary); font-size: 12.5px; font-weight: 600;
  display: inline-flex; align-items: center; justify-content: center;
}
.user-name { font-size: 13px; font-weight: 500; max-width: 110px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.notif-popover {
  position: absolute; right: 0; top: calc(100% + 6px); width: 340px;
  background: var(--bg-card); border: 1px solid var(--border); border-radius: 8px;
  box-shadow: var(--shadow-popover); z-index: 500; overflow: hidden;
}
.notif-head { padding: 11px 14px; border-bottom: 1px solid var(--border-light); display: flex; align-items: center; justify-content: space-between; }
.notif-title { font-size: 13.5px; font-weight: 600; }
.notif-body { max-height: 320px; overflow-y: auto; }
.notif-empty { padding: 28px 14px; text-align: center; font-size: 13px; color: var(--text-muted); }
.notif-item { width: 100%; border: none; border-bottom: 1px solid var(--border-light); background: transparent; padding: 10px 14px; text-align: left; cursor: pointer; }
.notif-item.unread { background: #F8FBFF; }
.notif-item:hover { background: var(--bg-subtle); }
.notif-item-title { font-size: 13px; font-weight: 500; color: var(--text-primary); }
.notif-item-desc { font-size: 12px; color: var(--text-secondary); margin-top: 3px; line-height: 1.45; }

@media (max-width: 860px) {
  .topbar { padding: 0 14px; }
  .mobile-menu-btn { display: inline-flex; }
  .desktop-collapse-btn { display: none; }
  .refresh-time, .user-name, .quick-pub { display: none; }
}
</style>
