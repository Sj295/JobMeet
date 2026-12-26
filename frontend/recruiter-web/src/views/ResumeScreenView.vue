<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { parseJsonArray, parseJsonObject } from '../api'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { CandidateResume, JobApplication, MatchDetail } from '../types'
import { formatDateTime, formatScore, getApplicationStatusMeta, getRecommendationMeta, sanitizeAiSummary } from '../utils/format'

const store = useRecruiterStore()

const keyword = ref('')
const stageFilter = ref<'PENDING' | 'ALL'>('PENDING')
const selectedAppId = ref<number | null>(null)
const currentResume = ref<CandidateResume | null>(null)
const loadingResume = ref(false)
const noteInput = ref('')
const busy = ref(false)
const rejectConfirm = ref(false)

watch(
  () => store.selectedScreenAppId.value,
  (targetId) => {
    if (!targetId) return
    const targetApp = store.applications.value.find((a) => a.id === targetId)
    if (targetApp && !['SUBMITTED', 'MATCHING', 'SCREENED'].includes(targetApp.status)) {
      stageFilter.value = 'ALL'
    }
    selectedAppId.value = targetId
    store.selectedScreenAppId.value = null
  },
  { immediate: true }
)

const candidateList = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.applications.value.filter((a) => {
    if (stageFilter.value === 'PENDING' && !['SUBMITTED', 'MATCHING', 'SCREENED'].includes(a.status)) return false
    if (kw && !`${a.candidateName} ${a.jobTitle}`.toLowerCase().includes(kw)) return false
    return true
  })
})

const currentIndex = computed(() => candidateList.value.findIndex((a) => a.id === selectedAppId.value))
const currentApp = computed<JobApplication | null>(() => {
  if (!candidateList.value.length) return null
  return candidateList.value.find((a) => a.id === selectedAppId.value) || candidateList.value[0]
})

const currentMatch = computed<MatchDetail | null>(() =>
  currentApp.value ? parseJsonObject<MatchDetail>(currentApp.value.matchDetailJson) : null
)

const suggestedQuestions = computed(() => {
  const qs: string[] = []
  const missing = currentMatch.value?.missingSkills || []
  const matched = currentMatch.value?.matchedSkills || []
  if (matched.length) {
    qs.push(`请结合项目经历，深入讲一下你在 ${matched.slice(0, 2).join('、')} 方面遇到的性能或稳定性挑战？`)
  }
  if (missing.length) {
    qs.push(`岗位涉及 ${missing.slice(0, 2).join('、')}，目前简历中较少提及，请介绍相关实践或替代经验？`)
  }
  qs.push('如果线上 AI 或核心依赖接口出现超时与高并发洪峰，你会如何设计降级与幂等方案？')
  return qs
})

watch(
  () => currentApp.value?.id,
  async (id) => {
    if (!id || !currentApp.value) {
      currentResume.value = null
      return
    }
    selectedAppId.value = id
    noteInput.value = store.hrNotesMap.value[id] || currentApp.value.hrRemark || ''
    loadingResume.value = true
    try {
      const res = await store.fetchCandidateResume(currentApp.value.resumeId)
      if (currentApp.value?.id === id) currentResume.value = res
    } catch {
      if (currentApp.value?.id === id) currentResume.value = null
    } finally {
      if (currentApp.value?.id === id) loadingResume.value = false
    }
  },
  { immediate: true }
)

function goPrev() {
  if (currentIndex.value > 0) {
    selectedAppId.value = candidateList.value[currentIndex.value - 1].id
  }
}

function goNext() {
  if (currentIndex.value >= 0 && currentIndex.value < candidateList.value.length - 1) {
    selectedAppId.value = candidateList.value[currentIndex.value + 1].id
  }
}

async function handlePassScreen() {
  if (!currentApp.value) return
  busy.value = true
  try {
    await store.transitionApplication(currentApp.value, 'SCREENED', noteInput.value || 'HR 简历筛选通过')
    store.showToast(`${currentApp.value.candidateName} 已通过初筛`, 'success')
  } catch (e: any) {
    store.showToast(`操作失败：${e.message}`, 'error')
  } finally {
    busy.value = false
  }
}

async function handleInvite() {
  if (!currentApp.value) return
  busy.value = true
  try {
    await store.inviteAiInterview(currentApp.value)
  } catch (e: any) {
    store.showToast(`邀请面试失败：${e.message}`, 'error')
  } finally {
    busy.value = false
  }
}

async function handleReject() {
  if (!currentApp.value) return
  const target = currentApp.value
  const listSnapshot = candidateList.value
  const idx = listSnapshot.findIndex((a) => a.id === target.id)
  const nextCandidate = listSnapshot[idx + 1] || listSnapshot[idx - 1] || null
  busy.value = true
  try {
    await store.transitionApplication(target, 'REJECTED', noteInput.value || 'HR 筛选暂不合适')
    store.showToast(`已将 ${target.candidateName} 标记为暂不合适`, 'info')
    rejectConfirm.value = false
    if (nextCandidate) selectedAppId.value = nextCandidate.id
  } catch (e: any) {
    store.showToast(`操作失败：${e.message}`, 'error')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="screen-page">
    <div class="page-header" style="margin-bottom: 14px;">
      <div>
        <h1 class="page-title">AI 简历筛选工作台</h1>
        <p class="page-subtitle">三栏沉浸式连续筛简历，左侧切人、中间看简历原文、右侧查 AI 匹配依据与建议面试问题。</p>
      </div>
      <div class="page-actions">
        <div class="seg">
          <button type="button" class="seg-btn" :class="{ active: stageFilter === 'PENDING' }" @click="stageFilter = 'PENDING'">
            待处理 ({{ store.pendingScreenCount.value }})
          </button>
          <button type="button" class="seg-btn" :class="{ active: stageFilter === 'ALL' }" @click="stageFilter = 'ALL'">
            全部候选人 ({{ store.applications.value.length }})
          </button>
        </div>
      </div>
    </div>

    <!-- 3-Column Screening Workbench (260px | 1fr | 320px) -->
    <div class="screen-grid">
      <!-- Left 260px: Candidate Queue -->
      <aside class="card col-queue">
        <div class="q-search">
          <div class="input-with-icon" style="width: 100%;">
            <span class="input-icon"><Icon name="search" :size="14" /></span>
            <input v-model="keyword" class="input" type="text" placeholder="搜索候选人 / 职位" style="height: 32px;" />
          </div>
        </div>

        <div class="q-list">
          <div v-if="!candidateList.length" class="empty-state" style="padding: 36px 12px;">
            <div class="empty-state-title">当前队列已清空</div>
            <p class="empty-state-desc">切换「全部候选人」可复查已处理简历。</p>
          </div>
          <button
            v-for="app in candidateList"
            :key="app.id"
            type="button"
            class="q-item"
            :class="{ active: currentApp?.id === app.id }"
            @click="selectedAppId = app.id"
          >
            <div class="flex-between">
              <strong class="q-name">{{ app.candidateName }}</strong>
              <span v-if="app.matchScore != null" class="tag tag-primary td-num">{{ formatScore(app.matchScore) }}分</span>
            </div>
            <div class="q-job">{{ app.jobTitle }}</div>
            <div class="flex-between" style="margin-top: 4px;">
              <span class="status-pill" :class="getApplicationStatusMeta(app.status).tone" style="padding: 1px 7px; font-size: 11px;">
                {{ getApplicationStatusMeta(app.status).label }}
              </span>
              <span class="text-xs text-muted td-num">{{ formatDateTime(app.createdAt, true) }}</span>
            </div>
          </button>
        </div>
      </aside>

      <!-- Center Flexible: Structured Resume Viewer -->
      <section class="card col-resume">
        <div v-if="!currentApp" class="empty-state" style="margin: auto;">
          <Icon name="file-text" :size="34" />
          <div class="empty-state-title">从左侧选择一位候选人开始筛选</div>
        </div>

        <template v-else>
          <div class="r-head">
            <div>
              <div class="flex-center">
                <h2 class="r-name">{{ currentResume?.fullName || currentApp.candidateName }}</h2>
                <span class="status-pill" :class="getApplicationStatusMeta(currentApp.status).tone">
                  <span class="status-dot" />
                  <span>{{ getApplicationStatusMeta(currentApp.status).label }}</span>
                </span>
              </div>
              <div class="text-xs text-muted r-meta-line" style="margin-top: 4px;">
                <span>应聘职位：{{ currentApp.jobTitle }}</span>
                <template v-if="currentResume">
                  <span>· {{ currentResume.city }} · {{ currentResume.education }} · {{ currentResume.experienceYears }} 年经验</span>
                  <span style="white-space: nowrap;">· 期望 {{ currentResume.expectedSalaryMin ?? 15 }}-{{ currentResume.expectedSalaryMax ?? 25 }}K</span>
                </template>
              </div>
            </div>
            <button type="button" class="btn btn-sm" @click="store.openChatForApplication(currentApp)">
              <Icon name="message-circle" :size="14" />
              <span>在线沟通</span>
            </button>
          </div>

          <div class="r-body">
            <div v-if="loadingResume" class="text-sm text-muted">正在加载简历正文...</div>
            <template v-else-if="currentResume">
              <div class="r-sec">
                <div class="r-sec-title">专业技能</div>
                <div style="display: flex; flex-wrap: wrap; gap: 6px;">
                  <span v-for="sk in parseJsonArray(currentResume.skillsJson)" :key="sk" class="tag tag-primary">{{ sk }}</span>
                  <span v-if="!parseJsonArray(currentResume.skillsJson).length" class="text-xs text-muted">未标注技能标签</span>
                </div>
              </div>

              <div class="r-sec">
                <div class="r-sec-title">简历正文与项目经历</div>
                <div class="r-prose">{{ currentResume.rawText || currentResume.summary || '候选人未填写详细简历正文' }}</div>
              </div>

              <div class="r-sec">
                <div class="r-sec-title">基本信息核对</div>
                <div class="kv-grid">
                  <div><div class="kv-label">求职意向</div><div class="kv-value">{{ currentResume.targetRole }}</div></div>
                  <div><div class="kv-label">所在城市</div><div class="kv-value">{{ currentResume.city }}</div></div>
                  <div><div class="kv-label">最高学历</div><div class="kv-value">{{ currentResume.education }}</div></div>
                  <div><div class="kv-label">AI 简历质量分</div><div class="kv-value td-num">{{ currentResume.aiDiagnosisScore ?? '-' }} / 100</div></div>
                </div>
              </div>
            </template>
            <div v-else class="text-sm text-muted">未找到该候选人的详细在线简历记录（Resume #{{ currentApp.resumeId }}）。</div>
          </div>

          <!-- Bottom Fixed Action Bar -->
          <div class="r-footer">
            <div class="flex-center" style="gap: 6px;">
              <button type="button" class="btn-icon" title="上一份" aria-label="上一份" :disabled="currentIndex <= 0" @click="goPrev">
                <Icon name="chevron-left" :size="16" />
              </button>
              <span class="text-xs text-muted td-num">{{ currentIndex + 1 }} / {{ candidateList.length }}</span>
              <button
                type="button"
                class="btn-icon"
                title="下一份"
                aria-label="下一份"
                :disabled="currentIndex < 0 || currentIndex >= candidateList.length - 1"
                @click="goNext"
              >
                <Icon name="chevron-right" :size="16" />
              </button>
            </div>

            <div class="flex-center" style="gap: 6px;">
              <button
                type="button"
                class="btn btn-sm"
                @click="store.toggleTalentPool(currentApp.id)"
              >
                <Icon :name="store.savedTalentAppIds.value.includes(currentApp.id) ? 'star-filled' : 'star'" :size="13" />
                <span>{{ store.savedTalentAppIds.value.includes(currentApp.id) ? '已在库' : '入人才库' }}</span>
              </button>
              <button
                v-if="currentApp.status !== 'HIRED' && currentApp.status !== 'REJECTED'"
                type="button"
                class="btn btn-sm btn-danger-outline"
                :disabled="busy"
                @click="rejectConfirm = true"
              >
                暂不合适
              </button>
              <button
                v-if="currentApp.status === 'SUBMITTED' || currentApp.status === 'MATCHING'"
                type="button"
                class="btn btn-sm"
                :disabled="busy"
                @click="handlePassScreen"
              >
                通过初筛
              </button>
              <button
                v-if="['SUBMITTED', 'MATCHING', 'SCREENED'].includes(currentApp.status)"
                type="button"
                class="btn btn-sm btn-primary"
                :disabled="busy"
                @click="handleInvite"
              >
                邀 AI 面试
              </button>
            </div>
          </div>
        </template>
      </section>

      <!-- Right 320px: AI Resume Analysis & HR Notes -->
      <aside class="card col-ai">
        <div class="ai-head">
          <span class="section-title" style="font-size: 14.5px;">
            {{ currentApp?.matchEngine === 'llm' ? '大模型匹配分析' : currentApp?.matchEngine?.includes('fallback') ? '规则匹配分析' : '简历分析' }}
          </span>
          <span v-if="currentApp?.matchScore != null" class="tag tag-primary td-num">
            匹配度 {{ formatScore(currentApp.matchScore) }} 分
          </span>
        </div>

        <div v-if="!currentApp" class="text-xs text-muted" style="padding: 18px;">选择候选人后自动展示 AI 匹配分析。</div>
        <div v-else class="ai-body">
          <!-- Match Evaluation -->
          <div class="ai-sec">
            <div class="flex-between" style="margin-bottom: 6px;">
              <span class="ai-sec-title">岗位要求匹配</span>
              <span v-if="currentMatch?.recommendation" class="status-pill" :class="getRecommendationMeta(currentMatch.recommendation).tone" style="font-size: 11px;">
                {{ getRecommendationMeta(currentMatch.recommendation).label }}
              </span>
            </div>
            <p class="text-xs text-secondary" style="margin: 0; line-height: 1.6;">
              {{ sanitizeAiSummary(currentMatch?.summary) || '系统已完成技能与岗位画像对比，供招聘人员参考决策。' }}
            </p>
            <div v-if="currentMatch?.matchedSkills?.length" class="ai-tag-group">
              <div class="text-xs text-muted" style="margin-bottom: 4px;">命中技能</div>
              <div style="display: flex; flex-wrap: wrap; gap: 4px;">
                <span v-for="s in currentMatch.matchedSkills" :key="s" class="tag tag-success">{{ s }}</span>
              </div>
            </div>
            <div v-if="currentMatch?.missingSkills?.length" class="ai-tag-group">
              <div class="text-xs text-muted" style="margin-bottom: 4px;">待核实 / 欠缺技能</div>
              <div style="display: flex; flex-wrap: wrap; gap: 4px;">
                <span v-for="s in currentMatch.missingSkills" :key="s" class="tag tag-warning">{{ s }}</span>
              </div>
            </div>
          </div>

          <!-- Strengths & Verification Points -->
          <div v-if="currentMatch?.strengths?.length || currentMatch?.gaps?.length" class="ai-sec">
            <div class="ai-sec-title">相关经验与待核实信息</div>
            <ul class="ai-bullets">
              <li v-for="(s, i) in (currentMatch?.strengths || [])" :key="'st-' + i" style="color: #15803D;">{{ s }}</li>
              <li v-for="(g, i) in (currentMatch?.gaps || [])" :key="'gp-' + i" style="color: #B45309;">{{ g }}</li>
            </ul>
          </div>

          <!-- Suggested Interview Questions -->
          <div class="ai-sec">
            <div class="ai-sec-title">建议面试问题</div>
            <ol class="ai-bullets" style="padding-left: 16px;">
              <li v-for="(q, idx) in suggestedQuestions" :key="idx">{{ q }}</li>
            </ol>
          </div>

          <!-- HR Evaluation Note -->
          <div class="ai-sec" style="border-bottom: none;">
            <div class="ai-sec-title">招聘人员评价</div>
            <textarea
              v-model="noteInput"
              class="textarea"
              rows="3"
              placeholder="记录简历筛选意见、待确认薪资或面试重点..."
              style="min-height: 76px; font-size: 13px;"
            />
            <button
              type="button"
              class="btn btn-sm"
              style="width: 100%; margin-top: 8px;"
              @click="store.saveHrNote(currentApp.id, noteInput)"
            >
              保存评价备注
            </button>
          </div>
        </div>
      </aside>
    </div>

    <ConfirmDialog
      :open="rejectConfirm"
      title="确认标记为暂不合适？"
      :message="currentApp ? `将「${currentApp.candidateName}」标记为已淘汰后不可撤销，并会自动切至下一份待筛简历。` : ''"
      confirm-text="确认淘汰"
      danger
      :loading="busy"
      @cancel="rejectConfirm = false"
      @confirm="handleReject"
    />
  </div>
</template>

<style scoped>
.seg { display: inline-flex; padding: 3px; border-radius: 7px; background: var(--bg-hover); gap: 2px; }
.seg-btn { height: 28px; padding: 0 12px; border: none; border-radius: 5px; background: transparent; color: var(--text-secondary); font-size: 12.5px; cursor: pointer; }
.seg-btn.active { background: #FFFFFF; color: var(--primary); font-weight: 500; box-shadow: 0 1px 2px rgba(0, 0, 0, 0.08); }

.screen-grid {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr) 320px;
  gap: 14px;
  height: calc(100vh - var(--topbar-height) - 135px);
  min-height: 540px;
}

.col-queue, .col-resume, .col-ai {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-height: 0;
}

.q-search { padding: 10px; border-bottom: 1px solid var(--border-light); }
.q-list { flex: 1; overflow-y: auto; padding: 6px; display: flex; flex-direction: column; gap: 4px; }
.q-item {
  width: 100%; padding: 10px; border: 1px solid transparent; border-radius: 7px;
  background: transparent; text-align: left; cursor: pointer;
}
.q-item:hover { background: var(--bg-subtle); }
.q-item.active { background: var(--primary-soft); border-color: var(--primary-border); }
.q-name { font-size: 13.5px; color: var(--text-primary); }
.q-job { font-size: 12px; color: var(--text-muted); margin-top: 2px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.r-head {
  padding: 12px 18px; border-bottom: 1px solid var(--border-light);
  display: flex; align-items: flex-start; justify-content: space-between; gap: 12px;
}
.r-meta-line { display: flex; flex-wrap: wrap; gap: 4px; }
.r-name { margin: 0; font-size: 17px; font-weight: 600; }
.r-body { flex: 1; overflow-y: auto; padding: 14px 18px; }
.r-sec { margin-bottom: 16px; }
.r-sec:last-child { margin-bottom: 0; }
.r-sec-title { font-size: 13.5px; font-weight: 600; color: var(--text-primary); margin-bottom: 8px; }
.r-prose {
  padding: 12px 14px; border-radius: 8px; background: var(--bg-subtle);
  border: 1px solid var(--border-light); font-size: 13.5px; line-height: 1.7;
  color: var(--text-secondary); white-space: pre-line;
}
.r-footer {
  padding: 10px 14px; border-top: 1px solid var(--border); background: #FFFFFF;
  display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: nowrap;
}

.ai-head {
  padding: 13px 16px; border-bottom: 1px solid var(--border-light);
  display: flex; align-items: center; justify-content: space-between;
}
.ai-body { flex: 1; overflow-y: auto; padding: 14px 16px; }
.ai-sec { margin-bottom: 16px; padding-bottom: 14px; border-bottom: 1px solid var(--border-light); }
.ai-sec-title { font-size: 13px; font-weight: 600; color: var(--text-primary); margin-bottom: 6px; }
.ai-tag-group { margin-top: 8px; }
.ai-bullets { margin: 4px 0 0; padding-left: 16px; font-size: 12.5px; color: var(--text-secondary); line-height: 1.6; }

@media (max-width: 1180px) {
  .screen-grid { grid-template-columns: 240px minmax(0, 1fr); height: auto; }
  .col-ai { grid-column: 1 / -1; }
}
@media (max-width: 768px) {
  .screen-grid { grid-template-columns: 1fr; }
}
</style>
