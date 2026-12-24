<script setup lang="ts">
import { computed, onMounted } from 'vue'
import AuthModal from './components/AuthModal.vue'
import Navbar from './components/Navbar.vue'
import { useCandidateStore } from './composables/useCandidateStore'
import AiAssistantView from './views/AiAssistantView.vue'
import CompaniesView from './views/CompaniesView.vue'
import HomeView from './views/HomeView.vue'
import JobDetailView from './views/JobDetailView.vue'
import JobFairsView from './views/JobFairsView.vue'
import MessagesView from './views/MessagesView.vue'
import ProfileCenterView from './views/ProfileCenterView.vue'

const store = useCandidateStore()

const isHomeLike = computed(
  () =>
    store.activeRoute.value === 'home' ||
    store.activeRoute.value === 'jobs' ||
    store.activeRoute.value === 'campus'
)

const homeMode = computed<'home' | 'jobs' | 'campus'>(() => {
  if (store.activeRoute.value === 'campus') return 'campus'
  if (store.activeRoute.value === 'jobs') return 'jobs'
  return 'home'
})

onMounted(async () => {
  await Promise.all([store.loadPublicJobs(true), store.loadPublicJobFairs()])
  await store.loadPublicCompanies()
  if (store.loggedIn.value) {
    await store.hydrateUser()
    if (store.loggedIn.value) {
      await Promise.all([store.loadWorkspace(true), store.loadMyFairRegistrations()])
    }
  }
})
</script>

<template>
  <div class="cand-shell">
    <Navbar />
    <main class="cand-main" :class="{ 'full-bleed-top': isHomeLike }">
      <HomeView v-if="isHomeLike" :mode="homeMode" />
      <JobDetailView v-else-if="store.activeRoute.value === 'job-detail'" />
      <CompaniesView v-else-if="store.activeRoute.value === 'companies'" />
      <JobFairsView v-else-if="store.activeRoute.value === 'jobfairs'" />
      <AiAssistantView v-else-if="store.activeRoute.value === 'ai-assistant'" />
      <MessagesView v-else-if="store.activeRoute.value === 'messages'" />
      <ProfileCenterView v-else-if="store.activeRoute.value === 'profile'" />
    </main>

    <footer v-if="store.activeRoute.value !== 'ai-assistant' && store.activeRoute.value !== 'messages'" class="cand-footer">
      <div class="cand-footer-inner">
        <div>
          <strong style="color: var(--text-primary);">职遇 JobMeet · 应聘端</strong>
          <span style="margin-left: 8px;">智能语义搜索 · 简历诊断 · AI 模拟面试</span>
        </div>
        <div class="cand-footer-links">
          <button type="button" class="cand-footer-link" @click="store.navigate('jobs')">全部职位</button>
          <button type="button" class="cand-footer-link" @click="store.navigate('companies')">认证企业</button>
          <button type="button" class="cand-footer-link" @click="store.navigate('campus')">校园招聘</button>
          <button type="button" class="cand-footer-link" @click="store.navigate('jobfairs')">专场招聘会</button>
          <button type="button" class="cand-footer-link" @click="store.navigate('ai-assistant')">AI 求职助手</button>
        </div>
      </div>
    </footer>

    <AuthModal />

    <div v-if="store.toasts.value.length" class="toast-container" aria-live="polite">
      <div v-for="t in store.toasts.value" :key="t.id" class="toast-item" :class="t.type">
        <span>{{ t.message }}</span>
      </div>
    </div>
  </div>
</template>
