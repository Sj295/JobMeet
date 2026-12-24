<script setup lang="ts">
import { computed, onMounted } from 'vue'
import LoginView from './components/LoginView.vue'
import Sidebar from './components/Sidebar.vue'
import Topbar from './components/Topbar.vue'
import { useAdminStore } from './composables/useAdminStore'
import AiMonitorView from './views/AiMonitorView.vue'
import CompaniesView from './views/CompaniesView.vue'
import DashboardOverviewView from './views/DashboardOverviewView.vue'
import DegradationView from './views/DegradationView.vue'
import DictView from './views/DictView.vue'
import JobFairsView from './views/JobFairsView.vue'
import JobsView from './views/JobsView.vue'
import OperationLogsView from './views/OperationLogsView.vue'
import SystemSettingsView from './views/SystemSettingsView.vue'
import TodosView from './views/TodosView.vue'
import UsersView from './views/UsersView.vue'

const store = useAdminStore()

const activeComponent = computed(() => {
  switch (store.activeMenu.value) {
    case 'dashboard-overview':
      return DashboardOverviewView
    case 'dashboard-todos':
      return TodosView
    case 'business-companies':
      return CompaniesView
    case 'business-jobs':
      return JobsView
    case 'business-jobfairs':
      return JobFairsView
    case 'ai-dict':
      return DictView
    case 'ai-monitor':
      return AiMonitorView
    case 'ai-degradation':
      return DegradationView
    case 'system-users':
      return UsersView
    case 'system-logs':
      return OperationLogsView
    case 'system-settings':
      return SystemSettingsView
    default:
      return DashboardOverviewView
  }
})

onMounted(async () => {
  if (store.loggedIn.value) {
    await store.hydrateUser()
    if (store.loggedIn.value) {
      await store.refreshAll(true)
    }
  }
})
</script>

<template>
  <LoginView v-if="!store.loggedIn.value" />

  <div v-else class="admin-shell" :class="{ 'sidebar-collapsed': store.sidebarCollapsed.value }">
    <Sidebar />
    <div class="admin-main">
      <Topbar />
      <main class="admin-content">
        <component :is="activeComponent" />
      </main>
    </div>
  </div>

  <!-- Global Toast Stack -->
  <div v-if="store.toasts.value.length" class="toast-container" aria-live="polite">
    <div v-for="t in store.toasts.value" :key="t.id" class="toast-item" :class="t.type">
      <span>{{ t.message }}</span>
    </div>
  </div>
</template>
