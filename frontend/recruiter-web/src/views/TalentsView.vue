<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseJsonObject } from '../api'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { MatchDetail } from '../types'
import { formatScore, getApplicationStatusMeta, sanitizeAiSummary } from '../utils/format'

const store = useRecruiterStore()
const tab = ref<'recommend' | 'saved'>('recommend')
const keyword = ref('')
const minScore = ref(0)
const includeHired = ref(false)

const recommendCount = computed(
  () => store.applications.value.filter((a) => includeHired.value || a.status !== 'HIRED').length
)

const talentRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.applications.value
    .map((app) => ({
      app,
      match: parseJsonObject<MatchDetail>(app.matchDetailJson),
      saved: store.savedTalentAppIds.value.includes(app.id)
    }))
    .filter((row) => {
      if (tab.value === 'saved' && !row.saved) return false
      if (tab.value === 'recommend' && !includeHired.value && row.app.status === 'HIRED') return false
      if (minScore.value > 0 && (row.app.matchScore ?? 0) < minScore.value) return false
      if (kw) {
        const hay = `${row.app.candidateName} ${row.app.jobTitle} ${(row.match?.matchedSkills || []).join(' ')}`.toLowerCase()
        if (!hay.includes(kw)) return false
      }
      return true
    })
    .sort((a, b) => (b.app.matchScore ?? 0) - (a.app.matchScore ?? 0))
})
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">人才推荐与人才库</h1>
        <p class="page-subtitle">按 AI 人岗匹配分聚合高潜候选人，支持按技能检索、收藏沉淀与一键沟通。</p>
      </div>
    </div>

    <div class="card">
      <div class="filter-bar">
        <div class="input-with-icon filter-field-search">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input v-model="keyword" class="input" type="text" placeholder="搜索候选人姓名、技能或岗位" />
        </div>
        <select v-model.number="minScore" class="select" style="width: 155px;">
          <option :value="0">全部匹配度</option>
          <option :value="75">75 分及以上</option>
          <option :value="85">85 分及以上</option>
        </select>
        <label class="check-opt">
          <input v-model="includeHired" type="checkbox" />
          <span>包含已录用候选人</span>
        </label>
      </div>

      <div class="status-tabs">
        <button type="button" class="status-tab" :class="{ active: tab === 'recommend' }" @click="tab = 'recommend'">
          推荐高匹配人才 ({{ recommendCount }})
        </button>
        <button type="button" class="status-tab" :class="{ active: tab === 'saved' }" @click="tab = 'saved'">
          企业收藏人才库 ({{ store.savedTalentAppIds.value.length }})
        </button>
      </div>

      <div v-if="!talentRows.length" class="empty-state">
        <Icon name="star" :size="32" />
        <div class="empty-state-title">{{ tab === 'saved' ? '暂未收藏候选人' : '暂无匹配人才记录' }}</div>
        <p class="empty-state-desc">在简历筛选或推荐列表中点击「加入人才库」即可沉淀企业高潜候选人。</p>
      </div>

      <div v-else class="talent-grid">
        <article v-for="row in talentRows" :key="row.app.id" class="t-card">
          <div class="flex-between">
            <div class="flex-center">
              <span class="t-avatar">{{ row.app.candidateName.slice(0, 1) }}</span>
              <div>
                <div style="font-weight: 600;">{{ row.app.candidateName }}</div>
                <div class="text-xs text-muted">应聘：{{ row.app.jobTitle }}</div>
              </div>
            </div>
            <strong class="td-num" style="font-size: 16px; color: var(--primary);">
              {{ row.app.matchScore != null ? `${formatScore(row.app.matchScore)}分` : '-' }}
            </strong>
          </div>

          <div class="t-skills">
            <span v-for="sk in (row.match?.matchedSkills || []).slice(0, 5)" :key="sk" class="tag tag-primary">{{ sk }}</span>
            <span v-if="!row.match?.matchedSkills?.length" class="tag">核心背景高度契合</span>
          </div>

          <p class="text-xs text-secondary t-summary">
            {{ sanitizeAiSummary(row.match?.summary) || '具备岗位核心背景，建议前往简历筛选台查看完整项目经历。' }}
          </p>

          <div class="t-foot">
            <span class="status-pill" :class="getApplicationStatusMeta(row.app.status).tone" style="font-size: 11.5px;">
              {{ getApplicationStatusMeta(row.app.status).label }}
            </span>
            <div class="flex-center" style="gap: 4px;">
              <button type="button" class="link-btn secondary" @click="store.toggleTalentPool(row.app.id)">
                {{ row.saved ? '★ 已收藏' : '☆ 收藏' }}
              </button>
              <button type="button" class="link-btn" @click="store.openChatForApplication(row.app)">立即沟通</button>
              <button type="button" class="link-btn" @click="store.openResumeScreenForApp(row.app.id)">看简历</button>
            </div>
          </div>
        </article>
      </div>
    </div>
  </div>
</template>

<style scoped>
.talent-grid {
  padding: 16px 20px;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 14px;
}
.t-card {
  padding: 16px; border: 1px solid var(--border); border-radius: 8px; background: #FFFFFF;
  display: flex; flex-direction: column;
}
.t-avatar {
  width: 36px; height: 36px; border-radius: 50%; background: var(--primary-soft); color: var(--primary);
  font-size: 14px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center;
}
.check-opt {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: var(--text-secondary);
  cursor: pointer;
}
.t-skills {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 10px;
  min-height: 24px;
}
.t-summary {
  margin: 10px 0 0;
  line-height: 1.55;
  flex: 1;
}
.t-foot {
  margin-top: 14px; padding-top: 10px; border-top: 1px solid var(--border-light);
  display: flex; align-items: center; justify-content: space-between; gap: 8px;
}
</style>
