<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { exportCsv, formatDateTime, useAdminStore } from '../composables/useAdminStore'
import type { JobFairDisplayItem } from '../types'

const store = useAdminStore()

// Filter state (staged inputs vs applied query)
const filterDraft = reactive({
  keyword: '',
  status: 'ALL',
  mode: 'ALL',
  dateFrom: '',
  dateTo: ''
})

const appliedFilter = reactive({
  keyword: '',
  status: 'ALL',
  mode: 'ALL',
  dateFrom: '',
  dateTo: ''
})

// Row "more" menu & draft delete confirmation
const openMoreId = ref<string | null>(null)
const pendingDeleteDraft = ref<JobFairDisplayItem | null>(null)

// Create / Edit drawer state
const formDrawerOpen = ref(false)
const submitting = ref(false)
const editingFairId = ref<number | null>(null)
const editingDraftId = ref<string | undefined>(undefined)
const tagInput = ref('')

const PRESET_TAGS = ['Agent', 'RAG', '云原生', 'Java 后端', 'Python', '算法', '前端工程', '大数据']

function defaultDateTimeOffset(days: number, hour = 9, minute = 0): string {
  const d = new Date(Date.now() + days * 86400000)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(hour)}:${pad(minute)}`
}

const fairForm = reactive({
  title: '',
  coverDataUrl: '',
  description: '',
  tags: [] as string[],
  mode: 'HYBRID' as 'ONLINE' | 'OFFLINE' | 'HYBRID',
  city: '北京',
  address: '',
  startTime: defaultDateTimeOffset(3, 9, 30),
  endTime: defaultDateTimeOffset(5, 18, 0),
  registrationDeadline: defaultDateTimeOffset(2, 23, 59),
  companyLimit: 50,
  candidateLimit: 2000,
  needAudit: true
})

// Detail / Data drawer state
const detailDrawerOpen = ref(false)
const detailFair = ref<JobFairDisplayItem | null>(null)
const detailTab = ref<'info' | 'registrations'>('info')

// Status helpers
function statusMeta(status: string) {
  switch (status) {
    case 'LIVE':
      return { label: '进行中', cls: 'live' }
    case 'UPCOMING':
      return { label: '即将开始', cls: 'upcoming' }
    case 'ENDED':
      return { label: '已结束', cls: 'ended' }
    case 'DRAFT':
      return { label: '草稿', cls: 'draft' }
    default:
      return { label: status, cls: 'neutral' }
  }
}

function formatModeCell(fair: JobFairDisplayItem): string {
  const cleanCity = (fair.city || '').replace(/[\/·]\s*(线上同步|线上)/g, '').trim()
  if (fair.mode === 'ONLINE') return '线上专场'
  if (fair.mode === 'HYBRID') {
    return cleanCity && cleanCity !== '线上' && cleanCity !== '线上专场' ? `${cleanCity} · 线上 + 线下` : '线上 + 线下'
  }
  return cleanCity ? `${cleanCity} · 线下专场` : '线下专场'
}

function coverPalette(fair: JobFairDisplayItem) {
  if (fair.mode === 'ONLINE') return { bg: '#EFF6FF', fg: '#2563EB', label: '线上' }
  if (fair.mode === 'HYBRID') return { bg: '#EFF6FF', fg: '#1D4ED8', label: '线上+线下' }
  return { bg: '#F0FDF4', fg: '#16A34A', label: '线下' }
}

function fairRowKey(fair: JobFairDisplayItem): string {
  return fair.isDraft && fair.draftId ? fair.draftId : String(fair.id)
}

// KPI metrics (computed from real backend jobfairs + registrations + saved drafts)
const countsByStatus = computed(() => {
  const list = store.jobfairs.value
  return {
    ALL: list.length,
    UPCOMING: list.filter((f) => f.status === 'UPCOMING').length,
    LIVE: list.filter((f) => f.status === 'LIVE').length,
    ENDED: list.filter((f) => f.status === 'ENDED').length,
    DRAFT: list.filter((f) => f.status === 'DRAFT').length
  }
})

const thisMonthCount = computed(() => {
  const now = new Date()
  const ym = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}`
  return store.jobfairs.value.filter((f) => (f.createdAt || '').startsWith(ym)).length
})

const totalCompaniesCount = computed(() =>
  store.jobfairs.value.reduce((acc, f) => acc + f.companyCount, 0)
)

const totalCandidatesCount = computed(() =>
  store.jobfairs.value.reduce((acc, f) => acc + f.candidateCount, 0)
)

const avgCompanyPerFair = computed(() => {
  const published = store.jobfairs.value.filter((f) => !f.isDraft).length
  if (!published) return '0'
  return (totalCompaniesCount.value / published).toFixed(1)
})

const avgCandidatePerFair = computed(() => {
  const published = store.jobfairs.value.filter((f) => !f.isDraft).length
  if (!published) return '0'
  return (totalCandidatesCount.value / published).toFixed(1)
})

// Filtered table rows (live-reactive with filterDraft, consistent with Companies/Jobs)
const filteredFairs = computed(() => {
  const kw = filterDraft.keyword.trim().toLowerCase()
  return store.jobfairs.value.filter((f) => {
    if (filterDraft.status !== 'ALL' && f.status !== filterDraft.status) return false
    if (filterDraft.mode !== 'ALL' && f.mode !== filterDraft.mode) return false
    if (kw) {
      const hay = `${f.title} ${f.theme} ${f.city} ${f.tags.join(' ')}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    if (filterDraft.dateFrom) {
      if (!f.startTime) return false
      const d = f.startTime.slice(0, 10)
      if (d < filterDraft.dateFrom) return false
    }
    if (filterDraft.dateTo) {
      if (!f.startTime) return false
      const d = f.startTime.slice(0, 10)
      if (d > filterDraft.dateTo) return false
    }
    return true
  })
})

function applySearch() {
  appliedFilter.keyword = filterDraft.keyword
  appliedFilter.status = filterDraft.status
  appliedFilter.mode = filterDraft.mode
  appliedFilter.dateFrom = filterDraft.dateFrom
  appliedFilter.dateTo = filterDraft.dateTo
}

function resetSearch() {
  filterDraft.keyword = ''
  filterDraft.status = 'ALL'
  filterDraft.mode = 'ALL'
  filterDraft.dateFrom = ''
  filterDraft.dateTo = ''
  applySearch()
}

function selectStatusTab(status: string) {
  filterDraft.status = status
  appliedFilter.status = status
}

// Drawer helpers
function openCreateDrawer() {
  editingFairId.value = null
  editingDraftId.value = undefined
  fairForm.title = ''
  fairForm.coverDataUrl = ''
  fairForm.description = ''
  fairForm.tags = ['Agent', 'RAG']
  fairForm.mode = 'HYBRID'
  fairForm.city = '北京'
  fairForm.address = ''
  fairForm.startTime = defaultDateTimeOffset(3, 9, 30)
  fairForm.endTime = defaultDateTimeOffset(5, 18, 0)
  fairForm.registrationDeadline = defaultDateTimeOffset(2, 23, 59)
  fairForm.companyLimit = 50
  fairForm.candidateLimit = 2000
  fairForm.needAudit = true
  tagInput.value = ''
  formDrawerOpen.value = true
}

function toInputDateTime(raw?: string | null): string {
  if (!raw) return ''
  return raw.replace(' ', 'T').slice(0, 16)
}

function openEditDrawer(fair: JobFairDisplayItem) {
  openMoreId.value = null
  editingFairId.value = fair.isDraft ? null : fair.id
  editingDraftId.value = fair.isDraft ? fair.draftId : undefined
  fairForm.title = fair.title
  fairForm.coverDataUrl = fair.coverDataUrl || ''
  fairForm.description = fair.description || ''
  fairForm.tags = [...fair.tags]
  fairForm.mode = (['ONLINE', 'OFFLINE', 'HYBRID'].includes(fair.mode) ? fair.mode : 'HYBRID') as
    | 'ONLINE'
    | 'OFFLINE'
    | 'HYBRID'
  fairForm.city = fair.city || ''
  fairForm.address = fair.address || ''
  fairForm.startTime = toInputDateTime(fair.startTime) || defaultDateTimeOffset(3, 9, 30)
  fairForm.endTime = toInputDateTime(fair.endTime) || defaultDateTimeOffset(5, 18, 0)
  fairForm.registrationDeadline = toInputDateTime(fair.registrationDeadline)
  fairForm.companyLimit = fair.companyLimit
  fairForm.candidateLimit = fair.candidateLimit
  fairForm.needAudit = fair.needAudit
  tagInput.value = ''
  formDrawerOpen.value = true
}

function addTag(raw?: string) {
  const val = (raw ?? tagInput.value).trim()
  if (!val) return
  if (!fairForm.tags.includes(val) && fairForm.tags.length < 6) {
    fairForm.tags.push(val)
  }
  if (raw === undefined) tagInput.value = ''
}

function removeTag(tag: string) {
  fairForm.tags = fairForm.tags.filter((t) => t !== tag)
}

function handleCoverChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (file.size > 2 * 1024 * 1024) {
    store.showToast('封面图片不能超过 2MB', 'warning')
    input.value = ''
    return
  }
  const reader = new FileReader()
  reader.onload = () => {
    const rawUrl = String(reader.result || '')
    const img = new Image()
    img.onload = () => {
      const maxW = 480
      const scale = img.width > maxW ? maxW / img.width : 1
      const canvas = document.createElement('canvas')
      canvas.width = Math.round(img.width * scale)
      canvas.height = Math.round(img.height * scale)
      const ctx = canvas.getContext('2d')
      if (ctx) {
        ctx.drawImage(img, 0, 0, canvas.width, canvas.height)
        fairForm.coverDataUrl = canvas.toDataURL('image/jpeg', 0.72)
      } else {
        fairForm.coverDataUrl = rawUrl
      }
    }
    img.onerror = () => {
      fairForm.coverDataUrl = rawUrl
    }
    img.src = rawUrl
  }
  reader.readAsDataURL(file)
}

function handleSaveDraft() {
  if (!fairForm.title.trim()) {
    store.showToast('请先填写招聘会名称再保存草稿', 'warning')
    return
  }
  store.saveJobFairDraft({
    draftId: editingDraftId.value,
    title: fairForm.title,
    description: fairForm.description,
    tags: [...fairForm.tags],
    coverDataUrl: fairForm.coverDataUrl || undefined,
    mode: fairForm.mode,
    city: fairForm.city,
    address: fairForm.address,
    startTime: fairForm.startTime,
    endTime: fairForm.endTime,
    registrationDeadline: fairForm.registrationDeadline,
    companyLimit: Number(fairForm.companyLimit) || 50,
    candidateLimit: Number(fairForm.candidateLimit) || 2000,
    needAudit: fairForm.needAudit
  })
  formDrawerOpen.value = false
}

async function handlePublish() {
  if (!fairForm.title.trim()) {
    store.showToast('请填写招聘会名称', 'warning')
    return
  }
  if (fairForm.mode !== 'ONLINE' && !fairForm.city.trim()) {
    store.showToast('线下或混合招聘会请填写举办城市', 'warning')
    return
  }
  if (!fairForm.startTime || !fairForm.endTime || fairForm.endTime <= fairForm.startTime) {
    store.showToast('请填写活动时间，结束时间须晚于开始时间', 'warning')
    return
  }
  if (fairForm.registrationDeadline && fairForm.registrationDeadline > fairForm.endTime) {
    store.showToast('报名截止时间不能晚于活动结束时间', 'warning')
    return
  }
  if (![fairForm.companyLimit, fairForm.candidateLimit].every(n => Number.isInteger(n) && n > 0)) {
    store.showToast('报名名额需要填写正整数', 'warning')
    return
  }
  submitting.value = true
  try {
    await store.publishJobFair({
      editingFairId: editingFairId.value,
      draftId: editingDraftId.value,
      title: fairForm.title,
      description: fairForm.description,
      tags: [...fairForm.tags],
      coverDataUrl: fairForm.coverDataUrl || undefined,
      mode: fairForm.mode,
      city: fairForm.city,
      address: fairForm.address,
      startTime: fairForm.startTime,
      endTime: fairForm.endTime,
      registrationDeadline: fairForm.registrationDeadline,
      companyLimit: Number(fairForm.companyLimit) || 50,
      candidateLimit: Number(fairForm.candidateLimit) || 2000,
      needAudit: fairForm.needAudit
    })
    formDrawerOpen.value = false
  } catch (e: any) {
    store.showToast(`提交失败：${e.message}`, 'error')
  } finally {
    submitting.value = false
  }
}

async function quickPublishDraft(fair: JobFairDisplayItem) {
  try {
    await store.publishJobFair({
      draftId: fair.draftId,
      title: fair.title,
      description: fair.description || '',
      tags: fair.tags,
      coverDataUrl: fair.coverDataUrl,
      mode: (['ONLINE', 'OFFLINE', 'HYBRID'].includes(fair.mode) ? fair.mode : 'HYBRID') as
        | 'ONLINE'
        | 'OFFLINE'
        | 'HYBRID',
      city: fair.city === '待定' ? '北京' : fair.city,
      address: fair.address || '',
      startTime: fair.startTime || defaultDateTimeOffset(3, 9, 30),
      endTime: fair.endTime || defaultDateTimeOffset(5, 18, 0),
      registrationDeadline: fair.registrationDeadline || defaultDateTimeOffset(2, 23, 59),
      companyLimit: fair.companyLimit,
      candidateLimit: fair.candidateLimit,
      needAudit: fair.needAudit
    })
  } catch (e: any) {
    store.showToast(`发布失败：${e.message}`, 'error')
  }
}

async function openDetailDrawer(fair: JobFairDisplayItem, tab: 'info' | 'registrations' = 'info') {
  openMoreId.value = null
  detailTab.value = tab
  detailFair.value = fair
  detailDrawerOpen.value = true
  if (!fair.isDraft) {
    if (!await store.loadJobFairRegistrations(fair.id)) {
      detailDrawerOpen.value = false
      return
    }
    if (detailFair.value?.id !== fair.id) return
    const updated = store.jobfairs.value.find((f) => f.id === fair.id)
    if (updated) detailFair.value = updated
  }
}

const reviewingId = ref<number | null>(null)
async function reviewRegistration(id: number, status: 'APPROVED' | 'REJECTED') {
  const fair = detailFair.value
  if (!fair || reviewingId.value !== null) return
  reviewingId.value = id
  try {
    await store.reviewRegistration(fair.id, id, status)
    if (detailFair.value?.id === fair.id) detailFair.value = store.jobfairs.value.find(f => f.id === fair.id) || fair
  } catch (e: any) {
    store.showToast(e.message, 'error')
  } finally {
    reviewingId.value = null
  }
}

function handleExportList() {
  const rows = filteredFairs.value.map((f) => [
    f.isDraft ? '草稿' : f.id,
    f.title,
    f.tags.join(' / '),
    formatDateTime(f.startTime),
    formatModeCell(f),
    f.companyCount,
    f.candidateCount,
    statusMeta(f.status).label
  ])
  exportCsv(
    `招聘会运营数据_${new Date().toISOString().slice(0, 10)}.csv`,
    ['编号', '招聘会名称', '招聘方向', '举办时间', '举办形式', '参与企业', '报名人数', '状态'],
    rows
  )
  store.showToast(`已导出 ${rows.length} 条招聘会数据`, 'success')
}

async function handleExportRegistrations(fair: JobFairDisplayItem) {
  if (!fair.isDraft && fair.id > 0) {
    if (!await store.loadJobFairRegistrations(fair.id)) return
  }
  const latest = store.jobfairs.value.find((f) => !f.isDraft && f.id === fair.id) || fair
  const rows = latest.registrations.map((r) => [
    r.id,
    r.participantType === 'COMPANY' ? '参会企业' : '报名人才',
    r.participantName,
    r.reviewStatus === 'PENDING' ? '待审核' : r.reviewStatus === 'REJECTED' ? '已驳回' : '已通过',
    r.boothNo || '-',
    formatDateTime(r.createdAt)
  ])
  exportCsv(
    `${latest.title}_报名名单.csv`,
    ['报名编号', '参与类型', '名称', '状态', '展位号', '报名时间'],
    rows
  )
  store.showToast(`已导出 ${rows.length} 条报名记录`, 'success')
}

function closeMoreOnOutsideClick() {
  openMoreId.value = null
}

onMounted(() => document.addEventListener('click', closeMoreOnOutsideClick))
onBeforeUnmount(() => document.removeEventListener('click', closeMoreOnOutsideClick))
</script>

<template>
  <div>
    <!-- ① 页面标题区 -->
    <div class="page-header">
      <div>
        <h1 class="page-title">招聘会管理</h1>
        <p class="page-subtitle">创建和管理线上、线下招聘活动，跟踪企业参与及人才报名情况。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn" @click="handleExportList">
          <Icon name="download" :size="15" />
          <span>导出数据</span>
        </button>
        <button type="button" class="btn btn-primary" @click="openCreateDrawer">
          <Icon name="plus" :size="15" />
          <span>新建招聘会</span>
        </button>
      </div>
    </div>

    <!-- ② 运营数据概览（四张纯白轻量卡片） -->
    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">招聘会总数</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ countsByStatus.ALL }}</span>
            <span class="kpi-unit">场</span>
          </div>
          <div class="kpi-meta">
            <span>本月新增 {{ thisMonthCount }} 场</span>
          </div>
        </div>
        <div class="kpi-icon-box primary">
          <Icon name="calendar" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">进行中</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ countsByStatus.LIVE }}</span>
            <span class="kpi-unit">场</span>
          </div>
          <div class="kpi-meta">
            <span>即将开始 {{ countsByStatus.UPCOMING }} 场</span>
          </div>
        </div>
        <div class="kpi-icon-box success">
          <Icon name="activity" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">入驻企业</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ totalCompaniesCount }}</span>
            <span class="kpi-unit">家</span>
          </div>
          <div class="kpi-meta">
            <span>场均入驻 {{ avgCompanyPerFair }} 家</span>
          </div>
        </div>
        <div class="kpi-icon-box info">
          <Icon name="building" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">累计报名人数</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ totalCandidatesCount }}</span>
            <span class="kpi-unit">人</span>
          </div>
          <div class="kpi-meta">
            <span>场均报名 {{ avgCandidatePerFair }} 人</span>
          </div>
        </div>
        <div class="kpi-icon-box warning">
          <Icon name="users" :size="18" />
        </div>
      </div>
    </div>

    <!-- ③ 搜索与筛选区 + 状态页签 + ④ 结构化招聘会列表 -->
    <div class="card">
      <div class="filter-bar">
        <div class="input-with-icon filter-field-search">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input
            v-model="filterDraft.keyword"
            class="input"
            type="text"
            placeholder="搜索招聘会名称或方向"
            @keyup.enter="applySearch"
          />
        </div>

        <select v-model="filterDraft.status" class="select filter-field" style="width: 140px;">
          <option value="ALL">全部活动状态</option>
          <option value="UPCOMING">即将开始</option>
          <option value="LIVE">进行中</option>
          <option value="ENDED">已结束</option>
          <option value="DRAFT">草稿</option>
        </select>

        <select v-model="filterDraft.mode" class="select filter-field" style="width: 140px;">
          <option value="ALL">全部举办形式</option>
          <option value="ONLINE">线上专场</option>
          <option value="OFFLINE">线下专场</option>
          <option value="HYBRID">线上 + 线下</option>
        </select>

        <div class="filter-field-date">
          <input v-model="filterDraft.dateFrom" class="input" type="date" aria-label="开始日期" />
          <span class="text-muted text-xs">至</span>
          <input v-model="filterDraft.dateTo" class="input" type="date" aria-label="结束日期" />
        </div>

        <div class="filter-actions">
          <button type="button" class="btn btn-sm" @click="resetSearch">重置</button>
        </div>
      </div>

      <!-- 状态页签 -->
      <div class="status-tabs" role="tablist">
        <button
          v-for="tab in [
            { key: 'ALL', label: '全部', count: countsByStatus.ALL },
            { key: 'UPCOMING', label: '即将开始', count: countsByStatus.UPCOMING },
            { key: 'LIVE', label: '进行中', count: countsByStatus.LIVE },
            { key: 'ENDED', label: '已结束', count: countsByStatus.ENDED },
            { key: 'DRAFT', label: '草稿', count: countsByStatus.DRAFT }
          ]"
          :key="tab.key"
          type="button"
          class="status-tab"
          :class="{ active: filterDraft.status === tab.key }"
          @click="selectStatusTab(tab.key)"
        >
          <span>{{ tab.label }}</span>
          <span class="status-tab-count">({{ tab.count }})</span>
        </button>
      </div>

      <!-- 结构化表格 -->
      <div v-if="!filteredFairs.length" class="empty-state">
        <Icon name="calendar" :size="32" />
        <div class="empty-state-title">暂无符合条件的招聘会</div>
        <p class="empty-state-desc">调整筛选条件或点击右上角「新建招聘会」创建新的专场活动。</p>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th style="min-width: 300px;">招聘会名称</th>
              <th style="min-width: 130px;">举办时间</th>
              <th style="min-width: 110px;">举办形式</th>
              <th style="min-width: 96px;">参与企业</th>
              <th style="min-width: 96px;">报名人数</th>
              <th style="min-width: 108px;">状态</th>
              <th style="min-width: 168px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="fair in filteredFairs" :key="fairRowKey(fair)">
              <td>
                <div class="fair-name-cell">
                  <div class="fair-cover" :style="{ background: coverPalette(fair).bg, color: coverPalette(fair).fg }">
                    <img v-if="fair.coverDataUrl" :src="fair.coverDataUrl" :alt="fair.title" />
                    <svg v-else width="56" height="38" viewBox="0 0 56 38" fill="none" aria-hidden="true">
                      <rect x="0" y="0" width="56" height="38" :fill="coverPalette(fair).bg" />
                      <circle cx="46" cy="8" r="12" :fill="coverPalette(fair).fg" fill-opacity="0.10" />
                      <rect x="6" y="7" width="16" height="3" rx="1.5" :fill="coverPalette(fair).fg" fill-opacity="0.7" />
                      <rect x="6" y="13" width="24" height="2.5" rx="1.25" :fill="coverPalette(fair).fg" fill-opacity="0.32" />
                      <text x="6" y="31" :fill="coverPalette(fair).fg" font-size="9" font-weight="600">{{ coverPalette(fair).label }}</text>
                    </svg>
                  </div>
                  <div class="fair-info">
                    <div class="fair-title" @click="openDetailDrawer(fair)">{{ fair.title }}</div>
                    <div class="fair-tags">
                      <span v-for="tag in fair.tags.slice(0, 4)" :key="tag" class="tag">{{ tag }}</span>
                      <span v-if="!fair.tags.length" class="text-xs text-muted">{{ fair.theme }}</span>
                    </div>
                  </div>
                </div>
              </td>
              <td>
                <div class="td-num">{{ fair.isDraft && !fair.startTime ? '待定' : formatDateTime(fair.startTime, true) }}</div>
                <div v-if="fair.endTime" class="text-xs text-muted">至 {{ formatDateTime(fair.endTime, true) }}</div>
              </td>
              <td>
                <span class="text-secondary">{{ formatModeCell(fair) }}</span>
              </td>
              <td class="td-num">{{ fair.companyCount }}</td>
              <td class="td-num">{{ fair.candidateCount }}</td>
              <td>
                <span class="status-pill" :class="statusMeta(fair.status).cls">
                  <span class="status-dot" />
                  <span>{{ statusMeta(fair.status).label }}</span>
                </span>
              </td>
              <td>
                <div class="row-actions">
                  <template v-if="fair.status === 'DRAFT'">
                    <button type="button" class="link-btn" @click="openEditDrawer(fair)">编辑</button>
                    <button type="button" class="link-btn success" @click="quickPublishDraft(fair)">发布</button>
                  </template>
                  <template v-else-if="fair.status === 'ENDED'">
                    <button type="button" class="link-btn" @click="openDetailDrawer(fair, 'info')">详情</button>
                    <button type="button" class="link-btn secondary" @click="openDetailDrawer(fair, 'registrations')">数据</button>
                  </template>
                  <template v-else>
                    <button type="button" class="link-btn" @click="openDetailDrawer(fair, 'info')">详情</button>
                    <button type="button" class="link-btn secondary" @click="openEditDrawer(fair)">编辑</button>
                  </template>

                  <div class="dropdown-wrap" @click.stop>
                    <button
                      type="button"
                      class="link-btn secondary"
                      @click="openMoreId = openMoreId === fairRowKey(fair) ? null : fairRowKey(fair)"
                    >
                      <span>更多</span>
                      <Icon name="chevron-down" :size="12" />
                    </button>
                    <div v-if="openMoreId === fairRowKey(fair)" class="dropdown-menu">
                      <template v-if="fair.isDraft">
                        <button type="button" class="dropdown-item" @click="openDetailDrawer(fair)">预览详情</button>
                        <div class="dropdown-divider" />
                        <button
                          type="button"
                          class="dropdown-item danger"
                          @click="openMoreId = null; pendingDeleteDraft = fair"
                        >
                          删除草稿
                        </button>
                      </template>
                      <template v-else>
                        <button type="button" class="dropdown-item" @click="openDetailDrawer(fair, 'registrations')">
                          查看报名名单
                        </button>
                        <button type="button" class="dropdown-item" @click="openMoreId = null; handleExportRegistrations(fair)">
                          导出报名名单
                        </button>
                        <div class="dropdown-divider" />
                        <button
                          v-if="fair.status !== 'LIVE'"
                          type="button"
                          class="dropdown-item"
                          @click="openMoreId = null; store.updateFairStatus(fair, 'LIVE')"
                        >
                          标记为进行中
                        </button>
                        <button
                          v-if="fair.status !== 'UPCOMING'"
                          type="button"
                          class="dropdown-item"
                          @click="openMoreId = null; store.updateFairStatus(fair, 'UPCOMING')"
                        >
                          标记为即将开始
                        </button>
                        <button
                          v-if="fair.status !== 'ENDED'"
                          type="button"
                          class="dropdown-item"
                          @click="openMoreId = null; store.updateFairStatus(fair, 'ENDED')"
                        >
                          结束本场活动
                        </button>
                      </template>
                    </div>
                  </div>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div class="table-footer">
        <span>
          共 {{ filteredFairs.length }} 场招聘会<template v-if="filteredFairs.length !== countsByStatus.ALL">（总计 {{ countsByStatus.ALL }} 场）</template>
        </span>
        <span class="text-xs">企业与求职者报名数实时同步自活动报名记录</span>
      </div>
    </div>

    <!-- ⑤ 新建 / 编辑招聘会右侧抽屉 (560px) -->
    <Drawer
      :open="formDrawerOpen"
      :width="560"
      :title="editingFairId ? '编辑招聘会' : editingDraftId ? '编辑招聘会草稿' : '新建招聘会'"
      subtitle="配置活动基础信息、时间地点与报名限额"
      @close="formDrawerOpen = false"
    >
      <!-- 第一部分：基本信息 -->
      <div class="form-section">
        <h3 class="form-section-title">基本信息</h3>

        <div class="form-group">
          <label class="form-label">招聘会名称 <span class="form-required">*</span></label>
          <input
            v-model="fairForm.title"
            class="input"
            type="text"
            maxlength="80"
            placeholder="例如：2027 春季 Agent 工程人才专场"
          />
        </div>

        <div class="form-group">
          <label class="form-label">招聘会封面上传</label>
          <div class="cover-upload-box">
            <div v-if="fairForm.coverDataUrl" class="cover-preview">
              <img :src="fairForm.coverDataUrl" alt="招聘会封面预览" />
              <button type="button" class="btn btn-sm" @click="fairForm.coverDataUrl = ''">移除封面</button>
            </div>
            <label v-else class="cover-dropzone">
              <input type="file" accept="image/*" style="display: none;" @change="handleCoverChange" />
              <Icon name="upload" :size="18" class="text-muted" />
              <div>
                <div class="cover-drop-title">点击上传活动封面</div>
                <div class="cover-drop-hint">建议尺寸 480×300，支持 PNG / JPG，不超过 2MB</div>
              </div>
            </label>
          </div>
        </div>

        <div class="form-group">
          <label class="form-label">招聘会简介</label>
          <textarea
            v-model="fairForm.description"
            class="textarea"
            rows="3"
            placeholder="简述面向人群、参会企业特色及现场互动流程"
          />
        </div>

        <div class="form-group">
          <label class="form-label">招聘方向标签</label>
          <div class="tag-editor">
            <span v-for="tag in fairForm.tags" :key="tag" class="tag tag-primary">
              <span>{{ tag }}</span>
              <button type="button" class="tag-remove" @click="removeTag(tag)">×</button>
            </span>
            <input
              v-model="tagInput"
              class="tag-input"
              type="text"
              placeholder="输入方向按回车添加"
              @keydown.enter.prevent="addTag()"
            />
          </div>
          <div class="preset-tags">
            <span class="text-xs text-muted">常用标签：</span>
            <button
              v-for="preset in PRESET_TAGS"
              :key="preset"
              type="button"
              class="preset-chip"
              :disabled="fairForm.tags.includes(preset)"
              @click="addTag(preset)"
            >
              + {{ preset }}
            </button>
          </div>
        </div>
      </div>

      <!-- 第二部分：活动安排 -->
      <div class="form-section">
        <h3 class="form-section-title">活动安排</h3>

        <div class="form-group">
          <label class="form-label">举办形式</label>
          <div class="segmented">
            <button
              v-for="opt in [
                { val: 'ONLINE', label: '线上专场' },
                { val: 'OFFLINE', label: '线下专场' },
                { val: 'HYBRID', label: '线上 + 线下' }
              ]"
              :key="opt.val"
              type="button"
              class="segmented-item"
              :class="{ active: fairForm.mode === opt.val }"
              @click="fairForm.mode = opt.val as any"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>

        <div class="form-row-2 form-group">
          <div>
            <label class="form-label" for="fair-city">举办城市</label>
            <input
              id="fair-city"
              v-model="fairForm.city"
              class="input"
              type="text"
              :placeholder="fairForm.mode === 'ONLINE' ? '线上专场（可选填区域）' : '例如：北京 / 上海 / 南京'"
            />
          </div>
          <div>
            <label class="form-label" for="fair-addr">{{ fairForm.mode === 'ONLINE' ? '线上会场入口说明' : '详细地址' }}</label>
            <input
              id="fair-addr"
              v-model="fairForm.address"
              class="input"
              type="text"
              :placeholder="fairForm.mode === 'ONLINE' ? '例如：职遇 JobMeet在线直播间' : '例如：海淀区中关村会议中心一层'"
            />
          </div>
        </div>

        <div class="form-row-2 form-group">
          <div>
            <label class="form-label" for="fair-start">活动开始时间</label>
            <input id="fair-start" v-model="fairForm.startTime" class="input" type="datetime-local" />
          </div>
          <div>
            <label class="form-label" for="fair-end">活动结束时间</label>
            <input id="fair-end" v-model="fairForm.endTime" class="input" type="datetime-local" />
          </div>
        </div>

        <div class="form-group">
          <label class="form-label" for="fair-deadline">报名截止时间</label>
          <input id="fair-deadline" v-model="fairForm.registrationDeadline" class="input" type="datetime-local" />
        </div>
      </div>

      <!-- 第三部分：报名设置 -->
      <div class="form-section">
        <h3 class="form-section-title">报名设置</h3>

        <div class="form-row-2 form-group">
          <div>
            <label class="form-label" for="fair-co-limit">企业参与数量限制</label>
            <input id="fair-co-limit" v-model.number="fairForm.companyLimit" class="input" type="number" min="1" max="1000" />
            <div class="form-hint">达到上限后停止接受新企业展位申请</div>
          </div>
          <div>
            <label class="form-label" for="fair-cand-limit">求职者报名人数限制</label>
            <input id="fair-cand-limit" v-model.number="fairForm.candidateLimit" class="input" type="number" min="1" max="100000" />
            <div class="form-hint">用于控制单场活动容量与分流</div>
          </div>
        </div>

        <div class="form-group">
          <label class="form-label">企业报名审核</label>
          <button
            type="button"
            role="switch"
            :aria-checked="fairForm.needAudit"
            class="switch switch-btn"
            @click="fairForm.needAudit = !fairForm.needAudit"
          >
            <span class="switch-track" :class="{ checked: fairForm.needAudit }">
              <span class="switch-thumb" />
            </span>
            <span class="text-sm text-secondary">
              {{ fairForm.needAudit ? '开启审核（参会企业需管理员确认后分配展位）' : '免审核（认证企业报名后自动分配展位）' }}
            </span>
          </button>
        </div>
      </div>

      <template #footer>
        <button type="button" class="btn" @click="formDrawerOpen = false">取消</button>
        <button v-if="!editingFairId" type="button" class="btn" :disabled="submitting" @click="handleSaveDraft">
          保存草稿
        </button>
        <button type="button" class="btn btn-primary" :disabled="submitting" @click="handlePublish">
          {{ submitting ? '提交中...' : editingFairId ? '保存修改' : '确认发布' }}
        </button>
      </template>
    </Drawer>

    <!-- 招聘会详情 & 报名数据抽屉 -->
    <Drawer
      :open="detailDrawerOpen"
      :width="560"
      :title="detailFair?.title || '招聘会详情'"
      :subtitle="detailFair ? `${formatModeCell(detailFair)} · ${statusMeta(detailFair.status).label}` : ''"
      @close="detailDrawerOpen = false"
    >
      <template v-if="detailFair">
        <div class="detail-tabs">
          <button
            type="button"
            class="detail-tab"
            :class="{ active: detailTab === 'info' }"
            @click="detailTab = 'info'"
          >
            活动信息
          </button>
          <button
            type="button"
            class="detail-tab"
            :class="{ active: detailTab === 'registrations' }"
            @click="detailTab = 'registrations'"
          >
            参与企业与报名数据 ({{ detailFair.registrations.length }})
          </button>
        </div>

        <div v-if="detailTab === 'info'" class="detail-content">
          <div v-if="detailFair.coverDataUrl" class="detail-cover mb-16">
            <img :src="detailFair.coverDataUrl" :alt="detailFair.title" />
          </div>

          <div class="kv-grid">
            <div>
              <div class="kv-label">活动状态</div>
              <div class="kv-value">
                <span class="status-pill" :class="statusMeta(detailFair.status).cls">
                  <span class="status-dot" />
                  <span>{{ statusMeta(detailFair.status).label }}</span>
                </span>
              </div>
            </div>
            <div>
              <div class="kv-label">举办形式</div>
              <div class="kv-value">{{ formatModeCell(detailFair) }}</div>
            </div>
            <div>
              <div class="kv-label">开始时间</div>
              <div class="kv-value">{{ formatDateTime(detailFair.startTime) }}</div>
            </div>
            <div>
              <div class="kv-label">结束时间</div>
              <div class="kv-value">{{ formatDateTime(detailFair.endTime) }}</div>
            </div>
            <div>
              <div class="kv-label">企业限额</div>
              <div class="kv-value">{{ detailFair.companyCount }} / {{ detailFair.companyLimit }} 家</div>
            </div>
            <div>
              <div class="kv-label">求职者限额</div>
              <div class="kv-value">{{ detailFair.candidateCount }} / {{ detailFair.candidateLimit }} 人</div>
            </div>
            <div v-if="detailFair.address" class="kv-item-full">
              <div class="kv-label">详细地址 / 会场入口</div>
              <div class="kv-value">{{ detailFair.address }}</div>
            </div>
            <div class="kv-item-full">
              <div class="kv-label">招聘方向标签</div>
              <div class="kv-value fair-tags" style="margin-top: 4px;">
                <span v-for="t in detailFair.tags" :key="t" class="tag tag-primary">{{ t }}</span>
                <span v-if="!detailFair.tags.length" class="text-muted text-sm">{{ detailFair.theme }}</span>
              </div>
            </div>
            <div class="kv-item-full">
              <div class="kv-label">招聘会简介</div>
              <div class="kv-value text-secondary">{{ detailFair.description || '暂无简介' }}</div>
            </div>
          </div>
        </div>

        <div v-else class="detail-content">
          <div class="reg-summary mb-16">
            <div class="reg-stat-box">
              <div class="text-xs text-muted">参会企业</div>
              <div class="reg-stat-num">{{ detailFair.companyCount }} 家</div>
            </div>
            <div class="reg-stat-box">
              <div class="text-xs text-muted">报名求职者</div>
              <div class="reg-stat-num">{{ detailFair.candidateCount }} 人</div>
            </div>
            <div class="reg-stat-box">
              <div class="text-xs text-muted">审核模式</div>
              <div class="reg-stat-num" style="font-size: 15px;">{{ detailFair.needAudit ? '需审核' : '自动通过' }}</div>
            </div>
          </div>

          <div v-if="!detailFair.registrations.length" class="empty-state" style="padding: 32px 12px;">
            <Icon name="inbox" :size="28" />
            <div class="empty-state-title">暂无企业或人才报名记录</div>
            <p class="empty-state-desc">企业端或求职者端报名该场招聘会后，名单将实时同步至此处。</p>
          </div>

          <table v-else class="data-table">
            <thead>
              <tr>
                <th>类型</th>
                <th>名称</th>
                <th>审核状态</th>
                <th>展位号</th>
                <th>报名时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="reg in detailFair.registrations" :key="reg.id">
                <td>
                  <span class="tag" :class="reg.participantType === 'COMPANY' ? 'tag-primary' : 'tag-info'">
                    {{ reg.participantType === 'COMPANY' ? '企业' : '求职者' }}
                  </span>
                </td>
                <td>{{ reg.participantName }}</td>
                <td>
                  <div v-if="reg.reviewStatus === 'PENDING' && detailFair.status !== 'ENDED'" class="flex-center">
                    <button type="button" class="link-btn" :disabled="reviewingId !== null" @click="reviewRegistration(reg.id, 'APPROVED')">通过</button>
                    <button type="button" class="link-btn danger" :disabled="reviewingId !== null" @click="reviewRegistration(reg.id, 'REJECTED')">驳回</button>
                  </div>
                  <span v-else>{{ reg.reviewStatus === 'REJECTED' ? '已驳回' : reg.reviewStatus === 'PENDING' ? '未审核' : '已通过' }}</span>
                </td>
                <td class="td-mono">{{ reg.boothNo || '-' }}</td>
                <td class="text-xs text-muted">{{ formatDateTime(reg.createdAt, true) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>

      <template #footer>
        <button
          v-if="detailFair && !detailFair.isDraft && detailFair.registrations.length"
          type="button"
          class="btn"
          @click="handleExportRegistrations(detailFair)"
        >
          <Icon name="download" :size="14" />
          <span>导出报名名单</span>
        </button>
        <button
          v-if="detailFair"
          type="button"
          class="btn"
          @click="detailDrawerOpen = false; openEditDrawer(detailFair)"
        >
          编辑活动
        </button>
        <button type="button" class="btn btn-primary" @click="detailDrawerOpen = false">关闭</button>
      </template>
    </Drawer>

    <ConfirmDialog
      :open="Boolean(pendingDeleteDraft)"
      title="确认删除招聘会草稿？"
      :message="pendingDeleteDraft ? `删除草稿「${pendingDeleteDraft.title}」后将无法恢复。` : ''"
      confirm-text="确认删除"
      danger
      @cancel="pendingDeleteDraft = null"
      @confirm="pendingDeleteDraft?.draftId && store.deleteJobFairDraft(pendingDeleteDraft.draftId); pendingDeleteDraft = null"
    />
  </div>
</template>

<style scoped>
.fair-name-cell {
  display: flex;
  align-items: center;
  gap: 12px;
}

.fair-cover {
  width: 56px;
  height: 38px;
  border-radius: 6px;
  overflow: hidden;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--border-light);
}

.fair-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.fair-cover-tag {
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.fair-info {
  min-width: 0;
}

.fair-title {
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
  line-height: 20px;
  cursor: pointer;
}

.fair-title:hover {
  color: var(--primary);
}

.fair-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 5px;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.cover-dropzone {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 16px;
  border: 1px dashed #C9CDD4;
  border-radius: 8px;
  background: var(--bg-subtle);
  cursor: pointer;
  transition: border-color 0.15s ease, background-color 0.15s ease;
}

.cover-dropzone:hover {
  border-color: var(--primary);
  background: #FAFBFD;
}

.cover-drop-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
}

.cover-drop-hint {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}

.cover-preview {
  display: flex;
  align-items: center;
  gap: 14px;
}

.cover-preview img {
  width: 120px;
  height: 76px;
  object-fit: cover;
  border-radius: 6px;
  border: 1px solid var(--border);
}

.tag-editor {
  min-height: 38px;
  padding: 5px 8px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  background: var(--bg-card);
}

.tag-editor:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 2px rgba(79, 70, 229, 0.12);
}

.tag-remove {
  background: transparent;
  border: none;
  color: inherit;
  cursor: pointer;
  padding: 0 0 0 2px;
  font-size: 14px;
  line-height: 1;
}

.tag-input {
  flex: 1;
  min-width: 120px;
  border: none;
  outline: none;
  font-size: 13px;
  padding: 2px 4px;
  background: transparent;
}

.preset-tags {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}

.preset-chip {
  padding: 2px 8px;
  border-radius: 4px;
  border: 1px solid var(--border);
  background: var(--bg-card);
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
}

.preset-chip:hover:not(:disabled) {
  border-color: var(--primary);
  color: var(--primary);
}

.preset-chip:disabled {
  opacity: 0.45;
  cursor: default;
}

.detail-tabs {
  display: flex;
  gap: 4px;
  border-bottom: 1px solid var(--border);
  margin-bottom: 18px;
}

.detail-tab {
  position: relative;
  padding: 8px 14px;
  border: none;
  background: transparent;
  font-size: 14px;
  color: var(--text-secondary);
  cursor: pointer;
}

.detail-tab.active {
  color: var(--primary);
  font-weight: 500;
}

.detail-tab.active::after {
  content: '';
  position: absolute;
  left: 8px;
  right: 8px;
  bottom: -1px;
  height: 2px;
  background: var(--primary);
}

.detail-cover img {
  width: 100%;
  max-height: 180px;
  object-fit: cover;
  border-radius: 8px;
  border: 1px solid var(--border);
}

.reg-summary {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.reg-stat-box {
  padding: 12px 14px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--bg-subtle);
}

.reg-stat-num {
  margin-top: 4px;
  font-size: 20px;
  font-weight: 600;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}
</style>
