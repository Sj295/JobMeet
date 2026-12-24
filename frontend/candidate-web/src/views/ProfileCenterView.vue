<script setup lang="ts">
import { computed } from 'vue'
import Icon from '../components/Icon.vue'
import JobCard from '../components/JobCard.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { ProfileSection } from '../types'
import ApplicationsOffersView from './ApplicationsOffersView.vue'
import InterviewRoomView from './InterviewRoomView.vue'
import ResumeView from './ResumeView.vue'

const store = useCandidateStore()

const SECTIONS: { key: ProfileSection; label: string; icon: string }[] = [
  { key: 'applications', label: '投递记录与 Offer', icon: 'briefcase' },
  { key: 'resume', label: '我的在线简历与诊断', icon: 'file-text' },
  { key: 'interviews', label: '面试日程与 AI 面试室', icon: 'mic' },
  { key: 'favorites', label: '收藏职位', icon: 'star' }
]

const topStats = computed(() => [
  {
    label: '已投递',
    value: store.applications.value.length,
    section: 'applications' as ProfileSection,
    color: 'var(--primary)'
  },
  {
    label: '已沟通',
    value: store.chatThreads.value.length,
    route: 'messages' as const,
    color: 'var(--text-primary)'
  },
  {
    label: '面试邀请',
    value: store.interviews.value.length,
    section: 'interviews' as ProfileSection,
    color: 'var(--warning)'
  },
  {
    label: '收到 Offer',
    value: store.offers.value.length,
    section: 'applications' as ProfileSection,
    color: 'var(--success)'
  }
])

const activeKey = computed<ProfileSection>({
  get: () => {
    const s = store.profileSection.value
    if (s === 'diagnosis') return 'resume'
    if (s === 'offers') return 'applications'
    return s
  },
  set: (v) => {
    store.profileSection.value = v
  }
})
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">个人求职中心</h1>
        <p class="page-subtitle">集中管理你的在线简历、收藏职位、投递状态时间轴、面试日程与 Offer。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-sm btn-soft" @click="store.navigate('ai-assistant')">
          <Icon name="sparkles" :size="14" />
          <span>打开 AI 求职助手</span>
        </button>
      </div>
    </div>

    <div v-if="!store.loggedIn.value" class="card empty-state">
      <Icon name="user" :size="36" />
      <div class="empty-state-title">登录后查看你的个人求职工作台</div>
      <p class="empty-state-desc">随时掌握投递进展、AI 简历诊断、面试日程与正式录用 Offer。</p>
      <button type="button" class="btn btn-primary" style="margin-top: 14px;" @click="store.openAuthModal('login')">
        立即登录 / 注册
      </button>
    </div>

    <template v-else>
      <!-- Top 4 Personal Career Stats -->
      <div class="stats-row">
        <button
          v-for="item in topStats"
          :key="item.label"
          type="button"
          class="card stat-card"
          @click="item.route ? store.navigate(item.route) : (activeKey = item.section!)"
        >
          <span class="text-sm text-muted">{{ item.label }}</span>
          <strong class="stat-val td-num" :style="{ color: item.color }">{{ item.value }}</strong>
        </button>
      </div>

      <!-- Sub-navigation Tabs -->
      <div class="card subnav-bar">
        <div class="status-tabs" style="border-bottom: none; padding: 0 12px;">
          <button
            v-for="sec in SECTIONS"
            :key="sec.key"
            type="button"
            class="status-tab"
            :class="{ active: activeKey === sec.key }"
            @click="activeKey = sec.key"
          >
            <Icon :name="sec.icon" :size="15" />
            <span>{{ sec.label }}</span>
            <span v-if="sec.key === 'favorites' && store.favoriteJobIds.value.length" class="text-xs text-muted">
              ({{ store.favoriteJobIds.value.length }})
            </span>
          </button>
        </div>
      </div>

      <!-- Content Section -->
      <div class="section-stage">
        <ApplicationsOffersView v-if="activeKey === 'applications'" embedded />
        <ResumeView v-else-if="activeKey === 'resume'" embedded />
        <InterviewRoomView v-else-if="activeKey === 'interviews'" embedded />
        <div v-else-if="activeKey === 'favorites'">
          <div v-if="!store.favoriteJobs.value.length" class="card empty-state">
            <Icon name="star" :size="32" />
            <div class="empty-state-title">还没有收藏任何职位</div>
            <p class="empty-state-desc">逛职位时点击「收藏」，方便集中对比薪资与 AI 匹配度。</p>
            <button type="button" class="btn btn-sm btn-primary" style="margin-top: 12px;" @click="store.navigate('jobs')">
              去发现职位
            </button>
          </div>
          <div v-else class="fav-list">
            <JobCard v-for="j in store.favoriteJobs.value" :key="j.id" :job="j" />
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.stats-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 18px;
}

.stat-card {
  padding: 18px 20px;
  text-align: left;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: border-color 0.14s ease, box-shadow 0.14s ease;
}

.stat-card:hover {
  border-color: #93C5FD;
  box-shadow: var(--shadow-card-hover);
}

.stat-val {
  font-size: 28px;
  font-weight: 700;
  line-height: 1.1;
}

.subnav-bar {
  margin-bottom: 18px;
}

.fav-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

@media (max-width: 768px) {
  .stats-row {
    grid-template-columns: repeat(2, 1fr);
  }
  .subnav-bar .status-tabs {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    padding: 6px !important;
    gap: 4px;
    mask-image: none;
    -webkit-mask-image: none;
  }
  .subnav-bar .status-tab {
    justify-content: center;
    padding: 9px 6px;
    font-size: 13px;
    border-radius: 6px;
  }
  .subnav-bar .status-tab.active {
    background: var(--primary-soft);
  }
  .subnav-bar .status-tab.active::after {
    display: none;
  }
}
</style>
