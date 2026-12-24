<script setup lang="ts">
import { computed, onMounted } from 'vue'
import LoginView from './components/LoginView.vue'
import Sidebar from './components/Sidebar.vue'
import Topbar from './components/Topbar.vue'
import { useRecruiterStore } from './composables/useRecruiterStore'
import AnalyticsView from './views/AnalyticsView.vue'
import CompanyProfileView from './views/CompanyProfileView.vue'
import CopilotView from './views/CopilotView.vue'
import DashboardView from './views/DashboardView.vue'
import InterviewsView from './views/InterviewsView.vue'
import JobFairsView from './views/JobFairsView.vue'
import JobPublishView from './views/JobPublishView.vue'
import JobsView from './views/JobsView.vue'
import MessagesView from './views/MessagesView.vue'
import PipelineView from './views/PipelineView.vue'
import ResumeScreenView from './views/ResumeScreenView.vue'
import TalentsView from './views/TalentsView.vue'

const store = useRecruiterStore()

const activeComponent = computed(() => {
  switch (store.activeMenu.value) {
    case 'dashboard':
      return DashboardView
    case 'jobs':
      return JobsView
    case 'job-publish':
      return JobPublishView
    case 'talents':
      return TalentsView
    case 'resume-screen':
      return ResumeScreenView
    case 'pipeline':
      return PipelineView
    case 'interviews':
      return InterviewsView
    case 'messages':
      return MessagesView
    case 'jobfairs':
      return JobFairsView
    case 'copilot':
      return CopilotView
    case 'analytics':
      return AnalyticsView
    case 'company':
      return CompanyProfileView
    default:
      return DashboardView
  }
})

onMounted(async () => {
  if (store.loggedIn.value) {
    await store.hydrateUser()
    if (store.loggedIn.value) {
      await store.loadDashboard(true, true)
    }
  }
})
</script>

<template>
  <LoginView v-if="!store.loggedIn.value" />

  <div v-else class="hr-shell" :class="{ 'sidebar-collapsed': store.sidebarCollapsed.value }">
    <Sidebar />
    <div class="hr-main">
      <Topbar />
      <main class="hr-content">
        <component :is="activeComponent" />
      </main>
    </div>
  </div>

  <div v-if="store.toasts.value.length" class="toast-container" aria-live="polite">
    <div v-for="t in store.toasts.value" :key="t.id" class="toast-item" :class="t.type">
      <span>{{ t.message }}</span>
    </div>
  </div>
</template>
