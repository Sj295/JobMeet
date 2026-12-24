<script setup lang="ts">
import { computed } from 'vue'
import { MENU_GROUPS, useAdminStore } from '../composables/useAdminStore'
import type { MenuKey } from '../types'
import Icon from './Icon.vue'

const store = useAdminStore()

const aiStatusMeta = computed(() => {
  if (store.aiHealth.value.status !== 'UP') {
    return { color: '#EF4444', label: '智能服务状态异常' }
  }
  if (store.aiHealth.value.mode === 'llm') {
    return { color: '#22C55E', label: '大模型服务在线运行' }
  }
  return { color: '#F59E0B', label: '规则兜底模式运行中' }
})

function badgeFor(key: MenuKey): { count: number; tone: 'neutral' | 'primary' | 'danger' } | null {
  if (key === 'dashboard-todos' && store.totalTodosCount.value > 0) {
    return { count: store.totalTodosCount.value, tone: 'primary' }
  }
  if (key === 'business-companies' && store.pendingCompaniesCount.value > 0) {
    return { count: store.pendingCompaniesCount.value, tone: 'primary' }
  }
  // Fix: only show badge when there are actual flagged or pending-audit jobs
  if (key === 'business-jobs' && store.flaggedOrPendingJobsCount.value > 0) {
    return { count: store.flaggedOrPendingJobsCount.value, tone: 'danger' }
  }
  if (key === 'ai-degradation' && store.degradationAlertCount.value > 0) {
    return { count: store.degradationAlertCount.value, tone: 'danger' }
  }
  return null
}
</script>

<template>
  <div
    v-if="store.mobileSidebarOpen.value"
    class="sidebar-backdrop"
    @click="store.mobileSidebarOpen.value = false"
  />
  <aside
    class="sidebar"
    :class="{ 'mobile-open': store.mobileSidebarOpen.value, collapsed: store.sidebarCollapsed.value }"
  >
    <div class="sidebar-brand" @click="store.setMenu('dashboard-overview')">
      <span class="brand-logo" aria-hidden="true">
        <img src="/jobmeet.svg" width="24" height="24" alt="" />
      </span>
      <div v-if="!store.sidebarCollapsed.value" style="min-width: 0;">
        <div class="brand-name">职遇 JobMeet</div>
        <div class="brand-sub">平台运营与风控管理后台</div>
      </div>
    </div>

    <nav class="sidebar-nav" aria-label="主导航">
      <div v-for="group in MENU_GROUPS" :key="group.group" class="nav-group">
        <div v-if="!store.sidebarCollapsed.value" class="nav-group-title">{{ group.group }}</div>
        <button
          v-for="item in group.items"
          :key="item.key"
          type="button"
          class="nav-item"
          :class="{ active: store.activeMenu.value === item.key }"
          :title="store.sidebarCollapsed.value ? item.label : undefined"
          @click="store.setMenu(item.key)"
        >
          <span class="nav-item-left">
            <Icon :name="item.icon" :size="15" class="nav-icon" />
            <span v-if="!store.sidebarCollapsed.value" class="nav-label">{{ item.label }}</span>
          </span>
          <span
            v-if="!store.sidebarCollapsed.value && badgeFor(item.key)"
            class="nav-badge"
            :class="badgeFor(item.key)?.tone"
          >
            {{ badgeFor(item.key)?.count }}
          </span>
          <span
            v-else-if="store.sidebarCollapsed.value && badgeFor(item.key)"
            class="nav-dot"
            :class="badgeFor(item.key)?.tone"
          />
        </button>
      </div>
    </nav>

    <div class="sidebar-footer">
      <div class="sidebar-status" :title="aiStatusMeta.label">
        <span class="status-dot" :style="{ background: aiStatusMeta.color }" />
        <span v-if="!store.sidebarCollapsed.value">{{ aiStatusMeta.label }}</span>
      </div>
    </div>
  </aside>
</template>

<style scoped>
/* Professional Dark Admin Sidebar per Unified 3-Portal Spec */
.sidebar {
  position: fixed;
  top: 0;
  left: 0;
  bottom: 0;
  width: var(--sidebar-width);
  background: #0F172A;
  color: #E2E8F0;
  border-right: 1px solid #1E293B;
  display: flex;
  flex-direction: column;
  z-index: 300;
  transition: width 0.18s ease, transform 0.2s ease;
}

.sidebar.collapsed {
  width: 64px;
}

.sidebar.collapsed .sidebar-brand {
  justify-content: center;
  padding: 0 8px;
}

.sidebar.collapsed .nav-item {
  justify-content: center;
  padding: 0;
  position: relative;
}

.sidebar.collapsed .sidebar-status {
  justify-content: center;
}

.nav-dot {
  position: absolute;
  top: 6px;
  right: 10px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #3B82F6;
}

.nav-dot.danger {
  background: #EF4444;
}

.sidebar-brand {
  height: var(--topbar-height);
  padding: 0 16px;
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid #1E293B;
  cursor: pointer;
  flex-shrink: 0;
}

.brand-logo { display: inline-flex; align-items: center; justify-content: center; }
.brand-name { font-size: 15.5px; font-weight: 600; color: #FFFFFF; line-height: 1.2; }
.brand-sub { font-size: 11px; color: #94A3B8; margin-top: 1px; }

.sidebar-nav { flex: 1; overflow-y: auto; padding: 12px 10px 16px; }
.nav-group { margin-bottom: 14px; }
.nav-group:last-child { margin-bottom: 0; }
.nav-group-title {
  padding: 5px 10px 4px;
  font-size: 11.5px;
  font-weight: 500;
  color: #64748B;
  letter-spacing: 0.03em;
}

.nav-item {
  width: 100%;
  height: 36px;
  padding: 0 10px;
  margin-top: 2px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: #CBD5E1;
  font-size: 13.5px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  cursor: pointer;
  text-align: left;
  transition: background-color 0.14s ease, color 0.14s ease;
}

.nav-item:hover {
  background: #1E293B;
  color: #FFFFFF;
}

.nav-item.active {
  background: #2563EB;
  color: #FFFFFF;
  font-weight: 500;
}

.nav-item-left { display: inline-flex; align-items: center; gap: 9px; min-width: 0; }
.nav-icon { flex-shrink: 0; color: #94A3B8; }
.nav-item:hover .nav-icon,
.nav-item.active .nav-icon { color: #FFFFFF; }
.nav-label { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.nav-badge {
  min-width: 19px;
  height: 18px;
  padding: 0 6px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-variant-numeric: tabular-nums;
  flex-shrink: 0;
}

.nav-badge.primary { background: rgba(59, 130, 246, 0.22); color: #93C5FD; }
.nav-item.active .nav-badge.primary { background: rgba(255, 255, 255, 0.22); color: #FFFFFF; }
.nav-badge.danger { background: rgba(239, 68, 68, 0.22); color: #FCA5A5; }
.nav-item.active .nav-badge.danger { background: #DC2626; color: #FFFFFF; }

.sidebar-footer { padding: 12px 16px; border-top: 1px solid #1E293B; }
.sidebar-status { display: flex; align-items: center; gap: 8px; font-size: 12px; color: #94A3B8; }
.sidebar-backdrop { display: none; }

@media (max-width: 860px) {
  .sidebar { transform: translateX(-100%); transition: transform 0.2s ease; box-shadow: var(--shadow-popover); }
  .sidebar.mobile-open { transform: translateX(0); }
  .sidebar-backdrop { display: block; position: fixed; inset: 0; background: rgba(15, 23, 42, 0.45); z-index: 290; }
}
</style>
