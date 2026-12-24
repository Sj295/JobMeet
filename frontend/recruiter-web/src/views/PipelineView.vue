<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { parseJsonArray, parseJsonObject } from '../api'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { ApplicationEventLog, CandidateResume, JobApplication, MatchDetail } from '../types'
import { formatDateTime, formatScore, getApplicationStatusMeta, getOfferStatusMeta, getRecommendationMeta, sanitizeAiSummary } from '../utils/format'

const store = useRecruiterStore()

const viewMode = ref<'kanban' | 'list'>('kanban')
const filter = reactive({
  keyword: '',
  jobId: 'ALL',
  showRejected: false,
  sortBy: 'time' as 'time' | 'score'
})

// Drag & drop state
const draggingAppId = ref<number | null>(null)
const dragOverCol = ref<string | null>(null)
const busyAppId = ref<number | null>(null)

// Confirmation dialog for critical transitions (reject / invite interview / evaluate)
const pendingAction = ref<{
  app: JobApplication
  kind: 'SCREENED' | 'INTERVIEW' | 'EVALUATED' | 'REJECTED'
  title: string
  message: string
  confirmText: string
  danger?: boolean
} | null>(null)

// Offer drawer
const offerDrawerOpen = ref(false)
const offerApp = ref<JobApplication | null>(null)
const offerForm = reactive({ salaryMonthlyK: 32, monthsPerYear: 15 })

// Candidate detail drawer
const detailOpen = ref(false)
const detailApp = ref<JobApplication | null>(null)
const detailResume = ref<CandidateResume | null>(null)
const detailLogs = ref<ApplicationEventLog[]>([])
const loadingDetail = ref(false)

interface KanbanColumn {
  key: 'pending' | 'screened' | 'interview' | 'offer' | 'hired' | 'rejected'
  label: string
  statuses: string[]
  accent: string
}

const BASE_KANBAN_COLS: KanbanColumn[] = [
  { key: 'pending', label: '待筛选', statuses: ['SUBMITTED', 'MATCHING'], accent: '#64748B' },
  { key: 'screened', label: '初筛通过', statuses: ['SCREENED'], accent: '#2563EB' },
  { key: 'interview', label: '面试中', statuses: ['INTERVIEW_INVITED', 'AI_INTERVIEWING'], accent: '#D97706' },
  { key: 'offer', label: '待录用 / Offer', statuses: ['EVALUATED', 'OFFER_SENT'], accent: '#0D9488' },
  { key: 'hired', label: '已录用', statuses: ['HIRED'], accent: '#16A34A' }
]

const KANBAN_COLS = computed<KanbanColumn[]>(() =>
  filter.showRejected
    ? [...BASE_KANBAN_COLS, { key: 'rejected', label: '已淘汰', statuses: ['REJECTED'], accent: '#DC2626' }]
    : BASE_KANBAN_COLS
)

const filteredApps = computed(() => {
  const kw = filter.keyword.trim().toLowerCase()
  const list = store.applications.value.filter((app) => {
    if (!filter.showRejected && app.status === 'REJECTED') return false
    if (filter.jobId !== 'ALL' && String(app.jobId) !== filter.jobId) return false
    if (kw) {
      const hay = `${app.candidateName} ${app.jobTitle} ${app.id}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
  if (filter.sortBy === 'score') {
    return [...list].sort((a, b) => (b.matchScore ?? -1) - (a.matchScore ?? -1))
  }
  return list
})

function appsInCol(col: KanbanColumn) {
  return filteredApps.value.filter((a) => col.statuses.includes(a.status))
}

function parseMatch(app: JobApplication): MatchDetail | null {
  return parseJsonObject<MatchDetail>(app.matchDetailJson)
}

function openCandidateDrawer(app: JobApplication) {
  const targetId = app.id
  detailApp.value = app
  detailResume.value = null
  detailLogs.value = []
  detailOpen.value = true
  loadingDetail.value = true
  Promise.allSettled([
    store.fetchCandidateResume(app.resumeId),
    store.fetchApplicationLogs(app.id)
  ]).then(([rRes, lRes]) => {
    if (detailApp.value?.id !== targetId) return
    if (rRes.status === 'fulfilled') detailResume.value = rRes.value
    if (lRes.status === 'fulfilled') detailLogs.value = lRes.value
    loadingDetail.value = false
  })
}

async function refreshDetailLogs(appId: number) {
  try {
    const logs = await store.fetchApplicationLogs(appId)
    if (detailApp.value?.id === appId) detailLogs.value = logs
  } catch {
    // ignore
  }
}

function openOfferDrawer(app: JobApplication) {
  if (app.status !== 'EVALUATED') {
    store.showToast('候选人需先完成面试评估（待发 Offer 状态）后才可发放 Offer', 'warning')
    return
  }
  const job = store.jobs.value.find((j) => j.id === app.jobId)
  offerForm.salaryMonthlyK = job ? Math.round(((job.salaryMin || 25) + (job.salaryMax || 35)) / 2) : 32
  offerForm.monthsPerYear = 15
  offerApp.value = app
  offerDrawerOpen.value = true
}

function askAction(app: JobApplication, kind: 'SCREENED' | 'INTERVIEW' | 'EVALUATED' | 'REJECTED') {
  if (kind === 'SCREENED') {
    executeAction(app, 'SCREENED')
    return
  }
  if (kind === 'INTERVIEW') {
    pendingAction.value = {
      app,
      kind,
      title: '确认发送 AI 面试邀约？',
      message: `将为候选人「${app.candidateName}」（${app.jobTitle}）创建正式 AI 面试会话并推进状态至「已邀 AI 面试」。`,
      confirmText: '发送面试邀约'
    }
  } else if (kind === 'EVALUATED') {
    pendingAction.value = {
      app,
      kind,
      title: '确认完成面试评估？',
      message: `确认「${app.candidateName}」的面试评估结果后，将进入「待发 Offer」阶段。`,
      confirmText: '确认评估完成'
    }
  } else {
    pendingAction.value = {
      app,
      kind,
      title: '确认淘汰该候选人？',
      message: `将「${app.candidateName}」（${app.jobTitle}）标记为「已淘汰」后状态不可回退。`,
      confirmText: '确认淘汰',
      danger: true
    }
  }
}

async function executeAction(app: JobApplication, kind: 'SCREENED' | 'INTERVIEW' | 'EVALUATED' | 'REJECTED') {
  busyAppId.value = app.id
  try {
    if (kind === 'SCREENED') {
      await store.transitionApplication(app, 'SCREENED', 'HR 人工初筛通过')
      store.showToast(`${app.candidateName} 已通过初筛`, 'success')
    } else if (kind === 'INTERVIEW') {
      await store.inviteAiInterview(app)
    } else if (kind === 'EVALUATED') {
      await store.transitionApplication(app, 'EVALUATED', 'HR 确认 AI 面试评估报告')
      store.showToast(`${app.candidateName} 已进入待发 Offer 阶段`, 'success')
    } else if (kind === 'REJECTED') {
      await store.transitionApplication(app, 'REJECTED', 'HR 标记暂不匹配')
      store.showToast(`已将 ${app.candidateName} 标记为已淘汰`, 'info')
    }
    pendingAction.value = null
    if (detailApp.value?.id === app.id) {
      detailApp.value = store.applications.value.find((a) => a.id === app.id) || detailApp.value
      await refreshDetailLogs(app.id)
    }
  } catch (e: any) {
    store.showToast(`操作失败：${e.message}`, 'error')
  } finally {
    busyAppId.value = null
  }
}

async function confirmSendOffer() {
  if (!offerApp.value) return
  if (offerForm.salaryMonthlyK <= 0 || offerForm.monthsPerYear < 12 || offerForm.monthsPerYear > 24) {
    store.showToast('请输入有效的月薪（正数）与年薪月数（12-24）', 'warning')
    return
  }
  busyAppId.value = offerApp.value.id
  try {
    await store.sendOffer(offerApp.value, offerForm.salaryMonthlyK, offerForm.monthsPerYear)
    offerDrawerOpen.value = false
    if (detailApp.value?.id === offerApp.value.id) {
      detailApp.value = store.applications.value.find((a) => a.id === offerApp.value!.id) || detailApp.value
      await refreshDetailLogs(offerApp.value.id)
    }
  } catch (e: any) {
    store.showToast(`发放 Offer 失败：${e.message}`, 'error')
  } finally {
    busyAppId.value = null
  }
}

// HTML5 Kanban Drag Handlers
function onDragStart(app: JobApplication, e: DragEvent) {
  draggingAppId.value = app.id
  e.dataTransfer?.setData('text/plain', String(app.id))
}

function onDragEnd() {
  draggingAppId.value = null
  dragOverCol.value = null
}

function onDropCol(col: KanbanColumn) {
  const id = draggingAppId.value
  draggingAppId.value = null
  dragOverCol.value = null
  if (!id) return
  const app = store.applications.value.find((a) => a.id === id)
  if (!app || col.statuses.includes(app.status)) return

  if (col.key === 'screened' && (app.status === 'SUBMITTED' || app.status === 'MATCHING')) {
    askAction(app, 'SCREENED')
  } else if (col.key === 'interview' && (app.status === 'SUBMITTED' || app.status === 'MATCHING' || app.status === 'SCREENED')) {
    askAction(app, 'INTERVIEW')
  } else if (col.key === 'offer' && (app.status === 'INTERVIEW_INVITED' || app.status === 'AI_INTERVIEWING')) {
    askAction(app, 'EVALUATED')
  } else if (col.key === 'rejected' && app.status !== 'HIRED' && app.status !== 'REJECTED') {
    askAction(app, 'REJECTED')
  } else {
    store.showToast(
      `状态机规则约束：当前「${getApplicationStatusMeta(app.status).label}」不能直接跳转至「${col.label}」`,
      'warning'
    )
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">候选人看板</h1>
        <p class="page-subtitle">支持看板拖拽流转与表格视图切换，严格遵循招聘状态机校验，点击卡片展开右侧详情抽屉。</p>
      </div>
      <div class="page-actions">
        <div class="view-switch">
          <button type="button" class="vs-btn" :class="{ active: viewMode === 'kanban' }" @click="viewMode = 'kanban'">
            <Icon name="kanban" :size="14" />
            <span>看板视图</span>
          </button>
          <button type="button" class="vs-btn" :class="{ active: viewMode === 'list' }" @click="viewMode = 'list'">
            <Icon name="list" :size="14" />
            <span>列表视图</span>
          </button>
        </div>
      </div>
    </div>

    <!-- Toolbar -->
    <div class="card mb-16">
      <div class="filter-bar">
        <div class="input-with-icon filter-field-search">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input v-model="filter.keyword" class="input" type="text" placeholder="搜索候选人姓名或职位" />
        </div>

        <select v-model="filter.jobId" class="select" style="width: 190px;">
          <option value="ALL">全部招聘职位</option>
          <option v-for="j in store.jobs.value" :key="j.id" :value="String(j.id)">{{ j.title }}</option>
        </select>

        <select v-model="filter.sortBy" class="select" style="width: 150px;">
          <option value="time">按更新时间排序</option>
          <option value="score">按 AI 匹配度降序</option>
        </select>

        <label class="check-opt">
          <input v-model="filter.showRejected" type="checkbox" />
          <span>显示已淘汰 ({{ store.applications.value.filter((a) => a.status === 'REJECTED').length }})</span>
        </label>

        <div v-if="viewMode === 'kanban'" class="filter-actions">
          <span class="text-xs text-muted">拖拽卡片可推进阶段</span>
        </div>
      </div>
    </div>

    <!-- KANBAN VIEW -->
    <div v-if="viewMode === 'kanban'" class="kanban-board">
      <div
        v-for="col in KANBAN_COLS"
        :key="col.key"
        class="kanban-col"
        :class="{ 'drag-over': dragOverCol === col.key }"
        @dragover.prevent="dragOverCol = col.key"
        @dragleave="dragOverCol = null"
        @drop.prevent="onDropCol(col)"
      >
        <div class="col-head">
          <div class="flex-center">
            <span class="col-dot" :style="{ background: col.accent }" />
            <span class="col-name">{{ col.label }}</span>
          </div>
          <span class="col-count td-num">{{ appsInCol(col).length }}</span>
        </div>

        <div class="col-cards">
          <div v-if="!appsInCol(col).length" class="col-empty">暂无候选人</div>

          <article
            v-for="app in appsInCol(col)"
            :key="app.id"
            class="cand-card card"
            draggable="true"
            @dragstart="onDragStart(app, $event)"
            @dragend="onDragEnd"
            @click="openCandidateDrawer(app)"
          >
            <div class="cc-top">
              <div class="flex-center" style="min-width: 0;">
                <span class="cc-avatar">{{ app.candidateName.slice(0, 1) }}</span>
                <div style="min-width: 0;">
                  <div class="cc-name">{{ app.candidateName }}</div>
                  <div class="cc-job" :title="app.jobTitle">{{ app.jobTitle }}</div>
                </div>
              </div>
              <span v-if="app.matchScore != null" class="tag tag-primary td-num">
                {{ formatScore(app.matchScore) }}分
              </span>
            </div>

            <div v-if="parseMatch(app)?.matchedSkills?.length" class="cc-tags">
              <span v-for="sk in (parseMatch(app)?.matchedSkills || []).slice(0, 3)" :key="sk" class="tag">{{ sk }}</span>
            </div>

            <div v-if="parseMatch(app)?.summary" class="cc-ai-note">
              <span class="cc-ai-note-text">{{ sanitizeAiSummary(parseMatch(app)?.summary) }}</span>
            </div>

            <div class="cc-foot" @click.stop>
              <span class="text-xs text-muted td-num">{{ formatDateTime(app.updatedAt || app.createdAt, true) }}</span>
              <div class="cc-mini-actions">
                <button
                  v-if="app.status === 'SUBMITTED' || app.status === 'MATCHING'"
                  type="button"
                  class="link-btn"
                  @click="askAction(app, 'SCREENED')"
                >
                  通过初筛
                </button>
                <button
                  v-else-if="app.status === 'SCREENED'"
                  type="button"
                  class="link-btn"
                  @click="askAction(app, 'INTERVIEW')"
                >
                  邀面试
                </button>
                <button
                  v-else-if="app.status === 'INTERVIEW_INVITED' || app.status === 'AI_INTERVIEWING'"
                  type="button"
                  class="link-btn"
                  @click="askAction(app, 'EVALUATED')"
                >
                  确认评估
                </button>
                <button
                  v-else-if="app.status === 'EVALUATED'"
                  type="button"
                  class="link-btn success"
                  @click="openOfferDrawer(app)"
                >
                  发 Offer
                </button>
              </div>
            </div>
          </article>
        </div>
      </div>
    </div>

    <!-- LIST VIEW -->
    <div v-else class="card">
      <div v-if="!filteredApps.length" class="empty-state">
        <Icon name="users" :size="32" />
        <div class="empty-state-title">暂无符合条件的候选人</div>
      </div>
      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>候选人</th>
              <th>应聘职位</th>
              <th>AI 匹配度</th>
              <th>当前阶段</th>
              <th>更新时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="app in filteredApps" :key="app.id">
              <td>
                <div style="font-weight: 500; cursor: pointer;" @click="openCandidateDrawer(app)">{{ app.candidateName }}</div>
                <div class="text-xs text-muted">#{{ app.id }}</div>
              </td>
              <td>{{ app.jobTitle }}</td>
              <td>
                <strong class="td-num" style="color: var(--primary);">{{ app.matchScore != null ? `${formatScore(app.matchScore)} 分` : '-' }}</strong>
              </td>
              <td>
                <span class="status-pill" :class="getApplicationStatusMeta(app.status).tone">
                  <span class="status-dot" />
                  <span>{{ getApplicationStatusMeta(app.status).label }}</span>
                </span>
              </td>
              <td class="text-xs text-muted td-num">{{ formatDateTime(app.updatedAt || app.createdAt, true) }}</td>
              <td>
                <div class="flex-center" style="gap: 4px; flex-wrap: wrap;">
                  <button type="button" class="link-btn" @click="openCandidateDrawer(app)">详情</button>
                  <button type="button" class="link-btn secondary" @click="store.openChatForApplication(app)">沟通</button>
                  <button v-if="app.status === 'SCREENED'" type="button" class="link-btn" @click="askAction(app, 'INTERVIEW')">邀面试</button>
                  <button v-if="app.status === 'EVALUATED'" type="button" class="link-btn success" @click="openOfferDrawer(app)">发 Offer</button>
                  <button v-if="app.status !== 'HIRED' && app.status !== 'REJECTED'" type="button" class="link-btn danger" @click="askAction(app, 'REJECTED')">淘汰</button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <!-- Candidate Detail Slide-over Drawer -->
    <Drawer
      :open="detailOpen"
      :width="600"
      :title="detailApp ? `${detailApp.candidateName} · ${detailApp.jobTitle}` : '候选人详情'"
      :subtitle="detailApp ? `投递 #${detailApp.id} · ${getApplicationStatusMeta(detailApp.status).label}` : ''"
      @close="detailOpen = false"
    >
      <template v-if="detailApp">
        <div class="flex-between mb-16" style="padding: 12px 14px; background: var(--bg-subtle); border-radius: 8px;">
          <div>
            <span class="status-pill" :class="getApplicationStatusMeta(detailApp.status).tone">
              <span class="status-dot" />
              <span>{{ getApplicationStatusMeta(detailApp.status).label }}</span>
            </span>
            <span v-if="store.offerByAppId.value[detailApp.id]" class="tag tag-success" style="margin-left: 8px;">
              Offer：{{ store.offerByAppId.value[detailApp.id].salaryMonthlyK }}K × {{ store.offerByAppId.value[detailApp.id].monthsPerYear }}薪（{{ getOfferStatusMeta(store.offerByAppId.value[detailApp.id].status).label }}）
            </span>
          </div>
          <button type="button" class="btn btn-sm" @click="detailOpen = false; store.openChatForApplication(detailApp)">
            <Icon name="message-circle" :size="14" />
            <span>在线沟通</span>
          </button>
        </div>

        <!-- AI Match Summary -->
        <div v-if="parseMatch(detailApp)" class="form-section">
          <h3 class="form-section-title">AI 人岗匹配评估（{{ detailApp.matchScore != null ? `${formatScore(detailApp.matchScore)} 分` : '-' }}）</h3>
          <div class="info-box">
            <div class="flex-between" style="margin-bottom: 6px;">
              <strong>综合归因</strong>
              <span v-if="parseMatch(detailApp)?.recommendation" class="status-pill" :class="getRecommendationMeta(parseMatch(detailApp)?.recommendation).tone">
                {{ getRecommendationMeta(parseMatch(detailApp)?.recommendation).label }}
              </span>
            </div>
            <p class="text-sm text-secondary" style="margin: 0;">{{ sanitizeAiSummary(parseMatch(detailApp)?.summary) }}</p>
            <div v-if="parseMatch(detailApp)?.strengths?.length" class="text-xs" style="color: var(--success); margin-top: 8px;">
              优势：{{ parseMatch(detailApp)?.strengths?.join('；') }}
            </div>
            <div v-if="parseMatch(detailApp)?.gaps?.length" class="text-xs" style="color: var(--warning); margin-top: 4px;">
              待核实 / 短板：{{ parseMatch(detailApp)?.gaps?.join('；') }}
            </div>
          </div>
        </div>

        <!-- Candidate Resume Content -->
        <div class="form-section">
          <h3 class="form-section-title">候选人在线简历</h3>
          <div v-if="loadingDetail" class="text-xs text-muted">正在加载候选人简历...</div>
          <div v-else-if="detailResume" class="info-box">
            <div class="kv-grid">
              <div><div class="kv-label">姓名</div><div class="kv-value">{{ detailResume.fullName }}</div></div>
              <div><div class="kv-label">目标岗位</div><div class="kv-value">{{ detailResume.targetRole }}</div></div>
              <div><div class="kv-label">城市 / 学历 / 年限</div><div class="kv-value">{{ detailResume.city }} · {{ detailResume.education }} · {{ detailResume.experienceYears }} 年</div></div>
              <div><div class="kv-label">期望薪资</div><div class="kv-value td-num">{{ detailResume.expectedSalaryMin ?? 15 }}-{{ detailResume.expectedSalaryMax ?? 25 }}K</div></div>
              <div class="kv-item-full">
                <div class="kv-label">技能标签</div>
                <div style="display: flex; flex-wrap: wrap; gap: 5px; margin-top: 4px;">
                  <span v-for="s in parseJsonArray(detailResume.skillsJson)" :key="s" class="tag tag-primary">{{ s }}</span>
                </div>
              </div>
              <div class="kv-item-full">
                <div class="kv-label">简历原文与项目经历</div>
                <div class="resume-raw">{{ detailResume.rawText || detailResume.summary || '暂无正文内容' }}</div>
              </div>
            </div>
          </div>
          <div v-else class="text-xs text-muted">暂未拉取到简历正文</div>
        </div>

        <!-- Event Logs -->
        <div class="form-section">
          <h3 class="form-section-title">状态机流转日志</h3>
          <div v-if="!detailLogs.length" class="text-xs text-muted">暂无事件日志</div>
          <div v-else class="log-list">
            <div v-for="lg in detailLogs" :key="lg.id" class="log-row">
              <span class="tag">{{ getApplicationStatusMeta(lg.toStatus).label }}</span>
              <span class="text-xs text-secondary">{{ lg.remark || '-' }}</span>
              <span class="text-xs text-muted td-num" style="margin-left: auto;">{{ lg.operator }} · {{ formatDateTime(lg.createdAt, true) }}</span>
            </div>
          </div>
        </div>
      </template>

      <template #footer>
        <template v-if="detailApp">
          <button
            v-if="detailApp.status !== 'HIRED' && detailApp.status !== 'REJECTED'"
            type="button"
            class="btn btn-danger-outline"
            :disabled="busyAppId === detailApp.id"
            @click="askAction(detailApp, 'REJECTED')"
          >
            暂不合适
          </button>
          <button
            v-if="detailApp.status === 'SUBMITTED' || detailApp.status === 'MATCHING'"
            type="button"
            class="btn btn-primary"
            @click="askAction(detailApp, 'SCREENED')"
          >
            通过初筛
          </button>
          <button
            v-if="detailApp.status === 'SCREENED'"
            type="button"
            class="btn btn-primary"
            @click="askAction(detailApp, 'INTERVIEW')"
          >
            发起 AI 面试
          </button>
          <button
            v-if="detailApp.status === 'INTERVIEW_INVITED' || detailApp.status === 'AI_INTERVIEWING'"
            type="button"
            class="btn btn-primary"
            @click="askAction(detailApp, 'EVALUATED')"
          >
            确认评估完成
          </button>
          <button
            v-if="detailApp.status === 'EVALUATED'"
            type="button"
            class="btn btn-success"
            @click="openOfferDrawer(detailApp)"
          >
            发放正式 Offer
          </button>
        </template>
      </template>
    </Drawer>

    <!-- Offer Issuance Drawer -->
    <Drawer
      :open="offerDrawerOpen"
      :width="460"
      title="发放正式 Offer"
      :subtitle="offerApp ? `${offerApp.candidateName} · ${offerApp.jobTitle}` : ''"
      @close="offerDrawerOpen = false"
    >
      <div v-if="offerApp" class="form-section">
        <div class="info-box mb-16">
          <div class="kv-grid">
            <div><div class="kv-label">录用企业</div><div class="kv-value">{{ store.companyName.value }}</div></div>
            <div><div class="kv-label">候选人</div><div class="kv-value">{{ offerApp.candidateName }}</div></div>
            <div class="kv-item-full"><div class="kv-label">录用岗位</div><div class="kv-value">{{ offerApp.jobTitle }}</div></div>
          </div>
        </div>
        <div class="form-row-2">
          <div class="form-group">
            <label class="form-label">月薪 (K) <span class="form-required">*</span></label>
            <input v-model.number="offerForm.salaryMonthlyK" class="input" type="number" min="1" max="500" />
          </div>
          <div class="form-group">
            <label class="form-label">年薪月数 <span class="form-required">*</span></label>
            <input v-model.number="offerForm.monthsPerYear" class="input" type="number" min="12" max="24" />
          </div>
        </div>
        <div class="form-hint">
          预计年薪总包：<strong>{{ (offerForm.salaryMonthlyK || 0) * (offerForm.monthsPerYear || 12) }}K / 年</strong>，发放后将自动推送 Offer 通知给候选人。
        </div>
      </div>

      <template #footer>
        <button type="button" class="btn" @click="offerDrawerOpen = false">取消</button>
        <button
          type="button"
          class="btn btn-success"
          :disabled="Boolean(offerApp && busyAppId === offerApp.id)"
          @click="confirmSendOffer"
        >
          确认发放 Offer
        </button>
      </template>
    </Drawer>

    <ConfirmDialog
      :open="Boolean(pendingAction)"
      :title="pendingAction?.title || ''"
      :message="pendingAction?.message || ''"
      :confirm-text="pendingAction?.confirmText || '确认'"
      :danger="pendingAction?.danger"
      :loading="Boolean(pendingAction && busyAppId === pendingAction.app.id)"
      @cancel="pendingAction = null"
      @confirm="pendingAction && executeAction(pendingAction.app, pendingAction.kind)"
    />
  </div>
</template>

<style scoped>
.view-switch {
  display: inline-flex; padding: 3px; border-radius: 7px; background: var(--bg-hover); gap: 2px;
}
.vs-btn {
  display: inline-flex; align-items: center; gap: 5px; height: 30px; padding: 0 12px;
  border: none; border-radius: 5px; background: transparent; color: var(--text-secondary);
  font-size: 13px; cursor: pointer;
}
.vs-btn.active { background: #FFFFFF; color: var(--primary); font-weight: 500; box-shadow: 0 1px 2px rgba(0, 0, 0, 0.08); }
.check-opt { display: inline-flex; align-items: center; gap: 6px; font-size: 13px; color: var(--text-secondary); cursor: pointer; }

.kanban-board {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 10px;
  overflow-x: auto;
  padding-bottom: 12px;
  align-items: start;
}

.kanban-col {
  background: #EDF1F7;
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 10px;
  min-height: 480px;
  transition: border-color 0.14s ease, background-color 0.14s ease;
}

.kanban-col.drag-over {
  background: #E8F0FE;
  border-color: var(--primary);
}

.col-head {
  display: flex; align-items: center; justify-content: space-between;
  padding: 4px 4px 10px; margin-bottom: 6px; border-bottom: 1px solid #DDE3EC;
}
.col-dot { width: 8px; height: 8px; border-radius: 50%; }
.col-name { font-size: 13.5px; font-weight: 600; color: var(--text-primary); }
.col-count { font-size: 12px; padding: 1px 7px; border-radius: 999px; background: #FFFFFF; color: var(--text-secondary); }
.col-cards { display: flex; flex-direction: column; gap: 10px; }
.col-empty { padding: 28px 10px; text-align: center; font-size: 12.5px; color: var(--text-muted); }

.cand-card {
  padding: 12px; cursor: grab; transition: border-color 0.14s ease, box-shadow 0.14s ease;
}
.cand-card:hover { border-color: #93C5FD; box-shadow: 0 4px 12px rgba(37, 99, 235, 0.08); }
.cc-top { display: flex; align-items: flex-start; justify-content: space-between; gap: 8px; }
.cc-avatar {
  width: 30px; height: 30px; border-radius: 50%; background: var(--primary-soft); color: var(--primary);
  font-size: 12.5px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.cc-name { font-size: 13.5px; font-weight: 600; color: var(--text-primary); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.cc-job { font-size: 12px; color: var(--text-muted); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 140px; }
.cc-tags { display: flex; flex-wrap: wrap; gap: 4px; margin-top: 8px; }
.cc-ai-note {
  margin-top: 8px;
  padding: 6px 8px;
  border-radius: 6px;
  background: var(--bg-subtle);
}
.cc-ai-note-text {
  font-size: 12px;
  color: var(--text-secondary);
  line-height: 1.5;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.cc-foot {
  margin-top: 10px; padding-top: 8px; border-top: 1px solid var(--border-light);
  display: flex; align-items: center; justify-content: space-between;
}

.info-box { padding: 14px; border-radius: 8px; background: var(--bg-subtle); border: 1px solid var(--border-light); }
.resume-raw {
  margin-top: 6px; padding: 10px 12px; border-radius: 6px; background: #FFFFFF;
  border: 1px solid var(--border); font-size: 13px; line-height: 1.65; white-space: pre-line;
}
.log-list { display: flex; flex-direction: column; gap: 8px; }
.log-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 8px 10px; border-radius: 6px; background: var(--bg-subtle); }
</style>
