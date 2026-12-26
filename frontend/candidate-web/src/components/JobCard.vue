<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseJsonArray } from '../api'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { JobPosting } from '../types'
import { getApplicationStatusMeta } from '../utils/format'
import Icon from './Icon.vue'

const props = withDefaults(
  defineProps<{
    job: JobPosting
    compact?: boolean
  }>(),
  {
    compact: false
  }
)

const store = useCandidateStore()
const applying = ref(false)

const skills = computed(() => parseJsonArray(props.job.skillsJson).slice(0, 6))
const match = computed(() => store.computeJobMatchPreview(props.job))
const isFav = computed(() => store.favoriteJobIds.value.includes(props.job.id))
const existingApp = computed(() => store.appliedJobMap.value[props.job.id])

const companyMeta = computed(() => store.companies.value.find((c) => c.id === props.job.companyId))
const companyInitials = computed(() => (props.job.companyName || '企').trim().slice(0, 2))
const hrDisplay = computed(() => {
  const surnames = ['李', '张', '王', '陈', '周', '刘']
  return `${surnames[props.job.id % surnames.length]}女士 · 招聘经理`
})

async function handleApply() {
  if (!store.loggedIn.value) {
    store.requireAuth(() => handleApply(), '请先登录求职者账号后投递职位')
    return
  }
  applying.value = true
  try {
    await store.applyJob(props.job)
  } catch (e: any) {
    store.showToast(`投递提示：${e.message}`, 'error')
  } finally {
    applying.value = false
  }
}
</script>

<template>
  <article class="job-card card" :class="{ compact }" @click="store.openJobDetail(job)">
    <!-- Row 1: Title & Warm Orange-Red Salary -->
    <div class="jc-head">
      <div class="jc-title-row">
        <h3 class="jc-title">{{ job.title }}</h3>
        <span v-if="existingApp" class="status-pill" :class="getApplicationStatusMeta(existingApp.status).tone">
          <span class="status-dot" />
          <span>{{ getApplicationStatusMeta(existingApp.status).label }}</span>
        </span>
      </div>
      <div class="jc-salary td-num">{{ job.salaryMin }}-{{ job.salaryMax }}K</div>
    </div>

    <!-- Row 2: City | Education | Experience | Headcount -->
    <div class="jc-conditions">
      <span>{{ job.city }}</span>
      <span class="sep">｜</span>
      <span>{{ job.education }}</span>
      <span class="sep">｜</span>
      <span>{{ job.experienceYears }}</span>
      <span class="sep">｜</span>
      <span>招 {{ job.headcount || 1 }} 人</span>
    </div>

    <!-- Row 3: Light Gray Tech Tags -->
    <div class="jc-tags">
      <span v-for="sk in skills" :key="sk" class="tag">{{ sk }}</span>
      <span v-if="!skills.length && job.category" class="tag">{{ job.category }}</span>
    </div>

    <!-- Row 4: Company Logo + Info -->
    <div class="jc-company">
      <div class="co-logo">
        <img v-if="companyMeta?.logoUrl" :src="companyMeta.logoUrl" :alt="job.companyName" />
        <span v-else>{{ companyInitials }}</span>
      </div>
      <div class="co-info">
        <div class="co-name">{{ job.companyName }}</div>
        <div class="co-meta">
          {{ companyMeta?.industry || job.category || '互联网 / AI' }} · {{ companyMeta?.scale || '500-999人' }} · 企业认证
        </div>
      </div>
    </div>

    <!-- Row 5: Restrained Text-only AI Match Line (No progress bar or rings) -->
    <div class="jc-ai-line">
      <span class="ai-tag">{{ match.basisLabel }}</span>
      <template v-if="match.score > 0">
        <strong class="ai-score td-num">匹配度 {{ match.score }}%</strong>
        <span class="ai-reason">{{ match.reason }}</span>
        <span v-if="match.gap" class="ai-gap">（{{ match.gap }}）</span>
      </template>
      <template v-else>
        <span class="ai-reason">{{ match.reason }}</span>
      </template>
    </div>

    <!-- Row 6: Recruiter + Favorite + Chat / Apply -->
    <div class="jc-foot" @click.stop>
      <div class="hr-info">
        <span class="hr-dot" aria-hidden="true">{{ hrDisplay.slice(0, 1) }}</span>
        <span class="text-sm text-secondary">{{ hrDisplay }}</span>
      </div>
      <div class="jc-actions">
        <button
          type="button"
          class="fav-btn"
          :class="{ active: isFav }"
          @click="store.toggleFavorite(job.id)"
        >
          <Icon :name="isFav ? 'star-filled' : 'star'" :size="14" />
          <span>{{ isFav ? '已收藏' : '收藏' }}</span>
        </button>
        <button type="button" class="btn btn-sm" @click="store.startChatWithJob(job)">
          立即沟通
        </button>
        <button
          v-if="!existingApp"
          type="button"
          class="btn btn-sm btn-primary"
          :disabled="applying"
          @click="handleApply"
        >
          {{ applying ? '投递中...' : '立即投递' }}
        </button>
      </div>
    </div>
  </article>
</template>

<style scoped>
.job-card {
  padding: 18px 20px;
  cursor: pointer;
  transition: border-color 0.16s ease, box-shadow 0.16s ease;
}

.job-card.compact {
  padding: 14px 16px;
}

.job-card:hover {
  border-color: #93C5FD;
  box-shadow: var(--shadow-card-hover);
}

.jc-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.jc-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.jc-title {
  margin: 0;
  font-size: 16.5px;
  font-weight: 600;
  color: var(--text-primary);
  line-height: 24px;
}

.job-card:hover .jc-title {
  color: var(--primary);
}

.jc-salary {
  font-size: 17px;
  font-weight: 700;
  color: var(--salary);
  white-space: nowrap;
  flex-shrink: 0;
}

.jc-conditions {
  margin-top: 6px;
  font-size: 13px;
  color: var(--text-secondary);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 2px;
}

.sep {
  color: #CBD5E1;
  margin: 0 3px;
}

.jc-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.jc-company {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 13px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
}

.co-logo {
  width: 36px;
  height: 36px;
  border-radius: 8px;
  background: var(--primary-soft);
  color: var(--primary);
  border: 1px solid var(--primary-border);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
}

.co-logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.co-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
}

.co-meta {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 1px;
}

.jc-ai-line {
  margin-top: 11px;
  padding: 8px 11px;
  border-radius: 8px;
  background: #F8FAFF;
  border: 1px solid #E5EEFF;
  font-size: 12.5px;
  line-height: 1.5;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
}

.ai-tag {
  font-size: 11.5px;
  font-weight: 600;
  color: var(--primary);
  padding: 1px 6px;
  border-radius: 4px;
  background: #DBEAFE;
  flex-shrink: 0;
}

.ai-score {
  color: var(--primary-hover);
  font-weight: 600;
}

.ai-reason {
  color: var(--text-secondary);
}

.ai-gap {
  color: var(--text-muted);
}

.jc-foot {
  margin-top: 12px;
  padding-top: 11px;
  border-top: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.hr-info {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}

.hr-dot {
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: #E2E8F0;
  color: #334155;
  font-size: 11.5px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.jc-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.fav-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  height: 34px;
  padding: 0 10px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  cursor: pointer;
}

.fav-btn:hover {
  background: var(--bg-hover);
}

.fav-btn.active {
  color: var(--warning);
}

@media (max-width: 640px) {
  .job-card {
    padding: 14px;
  }
  .jc-foot {
    flex-direction: column;
    align-items: stretch;
  }
  .jc-actions {
    width: 100%;
  }
  .jc-actions .btn {
    flex: 1;
  }
}
</style>
