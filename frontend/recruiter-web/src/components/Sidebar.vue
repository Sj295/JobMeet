<script setup lang="ts">
import { MENU_GROUPS, useRecruiterStore } from '../composables/useRecruiterStore'
import type { RecruiterMenuKey } from '../types'
import { getCompanyAuditMeta } from '../utils/format'
import Icon from './Icon.vue'

const store = useRecruiterStore()

function badgeFor(key: RecruiterMenuKey): number {
  if (key === 'resume-screen') return store.pendingScreenCount.value
  if (key === 'pipeline') return store.pendingOfferCount.value
  if (key === 'messages') return store.unreadChatCount.value
  return 0
}
</script>

<template>
  <div v-if="store.mobileSidebarOpen.value" class="sidebar-backdrop" @click="store.mobileSidebarOpen.value = false" />
  <aside
    class="sidebar"
    :class="{ 'mobile-open': store.mobileSidebarOpen.value, collapsed: store.sidebarCollapsed.value }"
  >
    <div class="sidebar-brand" @click="store.setMenu('dashboard')">
      <img src="/jobmeet.svg" width="24" height="24" alt="" />
      <div v-if="!store.sidebarCollapsed.value" style="min-width: 0;">
        <div class="brand-name">职遇 JobMeet</div>
        <div class="brand-sub">企业招聘端</div>
      </div>
    </div>

    <nav class="sidebar-nav" aria-label="招聘端导航">
      <div v-for="group in MENU_GROUPS" :key="group.group" class="nav-group">
        <div v-if="!store.sidebarCollapsed.value" class="nav-group-title">{{ group.group }}</div>
        <button
          v-for="item in group.items"
          :key="item.key"
          type="button"
          class="nav-item"
          :class="{ active: store.activeMenu.value === item.key }"
          :title="store.sidebarCollapsed.value ? item.label : undefined"
          @click="item.key === 'job-publish' && ((store.editingJob.value = null), (store.editingDraft.value = null)); store.setMenu(item.key)"
        >
          <span class="nav-item-left">
            <Icon :name="item.icon" :size="16" class="nav-icon" />
            <span v-if="!store.sidebarCollapsed.value" class="nav-label">{{ item.label }}</span>
          </span>
          <span v-if="!store.sidebarCollapsed.value && badgeFor(item.key) > 0" class="nav-badge">{{ badgeFor(item.key) }}</span>
          <span v-else-if="store.sidebarCollapsed.value && badgeFor(item.key) > 0" class="nav-dot" />
        </button>
      </div>
    </nav>

    <div class="sidebar-footer">
      <div class="co-mini" :title="store.companyName.value" @click="store.setMenu('company')">
        <template v-if="!store.sidebarCollapsed.value">
          <div class="co-mini-name">{{ store.companyName.value }}</div>
          <span
            class="status-pill"
            :class="getCompanyAuditMeta(store.companyProfile.value?.auditStatus || (store.needsOnboarding.value ? 'UNSUBMITTED' : 'APPROVED')).tone"
            style="font-size: 11px; padding: 1px 7px; margin-top: 3px;"
          >
            <span class="status-dot" />
            <span>{{ store.companyProfile.value?.auditStatus ? getCompanyAuditMeta(store.companyProfile.value.auditStatus).label : (store.needsOnboarding.value ? '待提交入驻' : '已认证') }}</span>
          </span>
        </template>
        <div v-else class="co-mini-icon">
          <Icon name="building" :size="16" />
        </div>
      </div>
    </div>
  </aside>
</template>

<style scoped>
.sidebar {
  position: fixed;
  top: 0;
  left: 0;
  bottom: 0;
  width: var(--sidebar-width);
  background: var(--bg-card);
  border-right: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  z-index: 300;
  transition: width 0.18s ease, transform 0.2s ease;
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

.sidebar-brand {
  height: var(--topbar-height);
  padding: 0 16px;
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid var(--border-light);
  cursor: pointer;
  flex-shrink: 0;
}

.brand-name { font-size: 15.5px; font-weight: 600; color: var(--text-primary); line-height: 1.2; }
.brand-sub { font-size: 11px; color: var(--text-muted); margin-top: 1px; }

.sidebar-nav { flex: 1; overflow-y: auto; padding: 8px 10px 10px; }
.nav-group { margin-bottom: 8px; }
.nav-group:last-child { margin-bottom: 0; }
.nav-group-title { padding: 3px 10px 2px; font-size: 11px; font-weight: 500; color: var(--text-muted); }

.nav-item {
  width: 100%;
  height: 32px;
  padding: 0 10px;
  margin-top: 1px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  cursor: pointer;
  text-align: left;
  transition: background-color 0.14s ease, color 0.14s ease;
}

.nav-item:hover { background: var(--bg-subtle); color: var(--text-primary); }
.nav-item.active { background: var(--nav-active-bg); color: var(--nav-active-text); font-weight: 500; }

.nav-item-left { display: inline-flex; align-items: center; gap: 9px; min-width: 0; }
.nav-icon { flex-shrink: 0; color: var(--text-muted); }
.nav-item.active .nav-icon { color: var(--nav-active-text); }
.nav-label { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.nav-badge {
  min-width: 19px; height: 18px; padding: 0 6px; border-radius: 999px;
  background: #DBEAFE; color: #1D4ED8; font-size: 11px; font-weight: 600;
  display: inline-flex; align-items: center; justify-content: center;
}

.nav-dot {
  position: absolute;
  top: 6px;
  right: 10px;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--primary);
}

.sidebar-footer { padding: 8px 10px; border-top: 1px solid var(--border-light); flex-shrink: 0; }
.co-mini { padding: 7px 9px; border-radius: 7px; background: var(--bg-subtle); cursor: pointer; }
.co-mini:hover { background: var(--bg-hover); }
.co-mini-name { font-size: 12px; font-weight: 600; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.co-mini-icon { display: flex; align-items: center; justify-content: center; color: var(--primary); padding: 2px 0; }
.sidebar-backdrop { display: none; }

@media (max-width: 860px) {
  .sidebar { transform: translateX(-100%); transition: transform 0.2s ease; box-shadow: var(--shadow-popover); }
  .sidebar.mobile-open { transform: translateX(0); }
  .sidebar-backdrop { display: block; position: fixed; inset: 0; background: rgba(29, 33, 41, 0.35); z-index: 290; }
}
</style>
