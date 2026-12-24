<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseJsonObject } from '../api'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { InterviewMessage, InterviewReport, InterviewSession, JobOffer } from '../types'
import {
  formatDateTime,
  formatScore,
  getInterviewStageLabel,
  getInterviewStatusMeta,
  getOfferStatusMeta,
  getRecommendationMeta,
  sanitizeAiSummary
} from '../utils/format'

const store = useRecruiterStore()
const activeTab = ref<'interviews' | 'offers'>('interviews')
const drawerOpen = ref(false)
const selectedSession = ref<InterviewSession | null>(null)
const offerDrawerOpen = ref(false)
const selectedOffer = ref<JobOffer | null>(null)

function openOfferDetail(ofItem: JobOffer) {
  selectedOffer.value = ofItem
  offerDrawerOpen.value = true
}

function parseReport(raw?: string | null): InterviewReport | null {
  return parseJsonObject<InterviewReport>(raw)
}

function parseMessages(raw?: string | null): InterviewMessage[] {
  if (!raw) return []
  try {
    const arr = JSON.parse(raw)
    return Array.isArray(arr) ? arr : []
  } catch {
    return []
  }
}

const selectedReport = computed(() => parseReport(selectedSession.value?.evaluationReportJson))
const selectedMessages = computed(() => parseMessages(selectedSession.value?.messagesJson))

function openTranscript(session: InterviewSession) {
  selectedSession.value = session
  drawerOpen.value = true
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">面试与 Offer 管理</h1>
        <p class="page-subtitle">查看 AI 面试评分报告、完整多轮问答实录以及企业已发放的 Offer 确认状态。</p>
      </div>
    </div>

    <div class="card">
      <div class="status-tabs" style="border-top: none;">
        <button type="button" class="status-tab" :class="{ active: activeTab === 'interviews' }" @click="activeTab = 'interviews'">
          AI 面试记录 ({{ store.interviews.value.length }})
        </button>
        <button type="button" class="status-tab" :class="{ active: activeTab === 'offers' }" @click="activeTab = 'offers'">
          已发放 Offer ({{ store.offers.value.length }})
        </button>
      </div>

      <!-- Interviews List -->
      <template v-if="activeTab === 'interviews'">
        <div v-if="!store.interviews.value.length" class="empty-state">
          <Icon name="mic" :size="32" />
          <div class="empty-state-title">暂无 AI 面试记录</div>
          <p class="empty-state-desc">在候选人看板或简历筛选台点击「邀请 AI 面试」即可创建正式面试会话。</p>
        </div>

        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>会话 / 候选人</th>
                <th>应聘职位</th>
                <th>轮次进度</th>
                <th>综合评分</th>
                <th>录用建议</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="iv in store.interviews.value" :key="iv.id">
                <td>
                  <div style="font-weight: 500;">{{ iv.candidateName }}</div>
                  <div class="text-xs text-muted">会话 #{{ iv.id }} · {{ formatDateTime(iv.createdAt, true) }}</div>
                </td>
                <td>{{ iv.jobTitle }}</td>
                <td class="td-num">{{ iv.currentRound }} / {{ iv.maxRounds }} 轮</td>
                <td>
                  <strong class="td-num" style="color: var(--primary);">
                    {{ iv.overallScore != null ? `${formatScore(iv.overallScore)} 分` : '待完成' }}
                  </strong>
                </td>
                <td>
                  <span v-if="iv.recommendation" class="status-pill" :class="getRecommendationMeta(iv.recommendation).tone">
                    {{ getRecommendationMeta(iv.recommendation).label }}
                  </span>
                  <span v-else class="text-xs text-muted">-</span>
                </td>
                <td>
                  <span class="status-pill" :class="getInterviewStatusMeta(iv.status).tone">
                    <span class="status-dot" />
                    <span>{{ getInterviewStatusMeta(iv.status).label }}</span>
                  </span>
                </td>
                <td>
                  <button type="button" class="link-btn" @click="openTranscript(iv)">查看报告与问答实录</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>

      <!-- Offers List -->
      <template v-else>
        <div v-if="!store.offers.value.length" class="empty-state">
          <Icon name="check-circle" :size="32" />
          <div class="empty-state-title">暂未发放正式 Offer</div>
        </div>
        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>候选人</th>
                <th>录用职位</th>
                <th>薪酬方案</th>
                <th>预计入职日期</th>
                <th>发放时间</th>
                <th>候选人响应</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="ofItem in store.offers.value" :key="ofItem.id">
                <td style="font-weight: 500;">{{ ofItem.candidateName }}</td>
                <td>{{ ofItem.jobTitle }}</td>
                <td class="td-num" style="font-weight: 600; color: var(--primary);">
                  {{ ofItem.salaryMonthlyK }}K × {{ ofItem.monthsPerYear }} 薪
                </td>
                <td class="td-num text-sm">{{ ofItem.onboardDate }}</td>
                <td class="td-num text-xs text-muted">{{ formatDateTime(ofItem.createdAt, true) }}</td>
                <td>
                  <span class="status-pill" :class="getOfferStatusMeta(ofItem.status).tone">
                    <span class="status-dot" />
                    <span>{{ getOfferStatusMeta(ofItem.status).label }}</span>
                  </span>
                </td>
                <td>
                  <button type="button" class="link-btn" @click="openOfferDetail(ofItem)">查看详情</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </div>

    <!-- Interview Evaluation + Full Q&A Transcript Drawer -->
    <Drawer
      :open="drawerOpen"
      :width="620"
      :title="selectedSession ? `${selectedSession.candidateName} · AI 面试评估与问答实录` : '面试实录'"
      :subtitle="selectedSession ? `${selectedSession.jobTitle} · 会话 #${selectedSession.id}` : ''"
      @close="drawerOpen = false"
    >
      <template v-if="selectedSession">
        <div v-if="selectedReport" class="form-section">
          <h3 class="form-section-title">四维能力评估报告</h3>
          <div class="rep-card">
            <div class="flex-between" style="margin-bottom: 12px;">
              <div>
                <span class="text-xs text-muted">综合得分</span>
                <div class="td-num" style="font-size: 26px; font-weight: 700; color: var(--primary);">
                  {{ formatScore(selectedReport.overallScore) }} / 100
                </div>
              </div>
              <span class="status-pill" :class="getRecommendationMeta(selectedReport.recommendation).tone">
                {{ getRecommendationMeta(selectedReport.recommendation).label }}
              </span>
            </div>

            <div class="dim-grid">
              <div
                v-for="d in [
                  { label: '技术深度', v: selectedReport.technicalDepth },
                  { label: '架构设计', v: selectedReport.architectureDesign },
                  { label: '沟通表达', v: selectedReport.communication },
                  { label: '问题解决', v: selectedReport.problemSolving }
                ]"
                :key="d.label"
              >
                <div class="flex-between text-xs">
                  <span>{{ d.label }}</span>
                  <strong class="td-num">{{ Math.round(d.v || 0) }}</strong>
                </div>
                <div class="dim-track"><div class="dim-fill" :style="{ width: `${Math.min(100, d.v || 0)}%` }" /></div>
              </div>
            </div>

            <p class="text-sm text-secondary" style="margin: 12px 0 0; line-height: 1.6;">
              {{ sanitizeAiSummary(selectedReport.summary) }}
            </p>
          </div>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">完整面试问答对话实录 ({{ selectedMessages.length }} 条)</h3>
          <div v-if="!selectedMessages.length" class="text-sm text-muted">候选人尚未进入面试作答，暂无对话记录。</div>
          <div v-else class="transcript-list">
            <div
              v-for="(m, idx) in selectedMessages"
              :key="idx"
              class="tr-item"
              :class="m.role === 'interviewer' ? 'ai' : 'cand'"
            >
              <div class="flex-between text-xs" style="margin-bottom: 4px;">
                <strong>{{ m.role === 'interviewer' ? 'AI 面试官' : selectedSession.candidateName }} · {{ getInterviewStageLabel(m.stage) }}</strong>
                <span v-if="m.score != null" class="tag tag-primary td-num">单轮 {{ formatScore(m.score) }} 分</span>
              </div>
              <div class="text-sm" style="white-space: pre-wrap; line-height: 1.6;">{{ m.content }}</div>
            </div>
          </div>
        </div>
      </template>

      <template #footer>
        <button type="button" class="btn btn-primary" @click="drawerOpen = false">关闭</button>
      </template>
    </Drawer>

    <!-- Offer Detail Drawer -->
    <Drawer
      :open="offerDrawerOpen"
      :width="520"
      :title="selectedOffer ? `${selectedOffer.candidateName} · 正式录用 Offer 详情` : 'Offer 详情'"
      :subtitle="selectedOffer ? `${selectedOffer.jobTitle} · Offer #${selectedOffer.id}` : ''"
      @close="offerDrawerOpen = false"
    >
      <template v-if="selectedOffer">
        <div class="form-section">
          <h3 class="form-section-title">薪酬与入职信息</h3>
          <div class="kv-grid">
            <div><div class="kv-label">候选人</div><div class="kv-value">{{ selectedOffer.candidateName }}</div></div>
            <div>
              <div class="kv-label">响应状态</div>
              <div class="kv-value">
                <span class="status-pill" :class="getOfferStatusMeta(selectedOffer.status).tone">
                  <span class="status-dot" />
                  <span>{{ getOfferStatusMeta(selectedOffer.status).label }}</span>
                </span>
              </div>
            </div>
            <div><div class="kv-label">薪酬方案</div><div class="kv-value td-num" style="color: var(--primary); font-weight: 600;">{{ selectedOffer.salaryMonthlyK }}K × {{ selectedOffer.monthsPerYear }} 薪</div></div>
            <div><div class="kv-label">预计入职日期</div><div class="kv-value td-num">{{ selectedOffer.onboardDate }}</div></div>
            <div class="kv-item-full"><div class="kv-label">发放时间</div><div class="kv-value td-num">{{ formatDateTime(selectedOffer.createdAt) }}</div></div>
          </div>
        </div>
        <div v-if="selectedOffer.offerLetter" class="form-section">
          <h3 class="form-section-title">录用通知函正文</h3>
          <div class="rep-card text-sm text-secondary" style="line-height: 1.7; white-space: pre-line;">
            {{ selectedOffer.offerLetter }}
          </div>
        </div>
      </template>
      <template #footer>
        <button type="button" class="btn btn-primary" @click="offerDrawerOpen = false">关闭</button>
      </template>
    </Drawer>
  </div>
</template>

<style scoped>
.rep-card { padding: 16px; border-radius: 8px; background: var(--bg-subtle); border: 1px solid var(--border-light); }
.dim-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 16px; }
.dim-track { height: 7px; border-radius: 4px; background: #E2E8F0; overflow: hidden; margin-top: 4px; }
.dim-fill { height: 100%; background: var(--primary); }
.transcript-list { display: flex; flex-direction: column; gap: 10px; }
.tr-item { padding: 12px 14px; border-radius: 8px; border: 1px solid var(--border-light); }
.tr-item.ai { background: var(--bg-subtle); }
.tr-item.cand { background: #F8FBFF; border-color: #DBEAFE; }
</style>
