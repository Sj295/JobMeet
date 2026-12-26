import { computed, reactive, ref } from 'vue'
import { http, setUnauthorizedHandler, TOKEN_KEY, unwrap } from '../api'
import type {
  AdminSettings,
  AdminUser,
  AiHealth,
  AiMetrics,
  Company,
  DailyFunnelMetric,
  FunnelTotals,
  IntentDictionary,
  JobFair,
  JobFairDisplayItem,
  JobFairExtendedMeta,
  JobFairRegistration,
  JobPosting,
  MenuItemDef,
  MenuKey,
  NotificationMessage,
  OperationLogItem,
  PlatformUser,
  ToastItem
} from '../types'

const FAIR_META_KEY = 'jobmeet_admin_jobfair_meta_v1'
const FAIR_DRAFTS_KEY = 'jobmeet_admin_jobfair_drafts_v1'
const OP_LOGS_KEY = 'jobmeet_admin_oplogs_v1'
const SETTINGS_KEY = 'jobmeet_admin_settings_v1'

export const MENU_GROUPS: { group: string; items: MenuItemDef[] }[] = [
  {
    group: '工作台',
    items: [
      { key: 'dashboard-overview', label: '数据概览', group: '工作台', icon: 'dashboard' },
      { key: 'dashboard-todos', label: '待办事项', group: '工作台', icon: 'checklist' }
    ]
  },
  {
    group: '业务管理',
    items: [
      { key: 'business-companies', label: '企业入驻审核', group: '业务管理', icon: 'building' },
      { key: 'business-jobs', label: '职位合规审核', group: '业务管理', icon: 'briefcase' },
      { key: 'business-jobfairs', label: '招聘会管理', group: '业务管理', icon: 'calendar' }
    ]
  },
  {
    group: '智能服务',
    items: [
      { key: 'ai-dict', label: '意图词典管理', group: '智能服务', icon: 'book' },
      { key: 'ai-monitor', label: 'AI 智能体监控', group: '智能服务', icon: 'cpu' },
      { key: 'ai-degradation', label: '服务降级记录', group: '智能服务', icon: 'alert-triangle' }
    ]
  },
  {
    group: '系统管理',
    items: [
      { key: 'system-users', label: '用户账号管理', group: '系统管理', icon: 'users' },
      { key: 'system-logs', label: '操作日志', group: '系统管理', icon: 'file-text' },
      { key: 'system-settings', label: '系统设置', group: '系统管理', icon: 'settings' }
    ]
  }
]

export const ALL_MENU_ITEMS: MenuItemDef[] = MENU_GROUPS.flatMap((g) => g.items)

export const AGENT_CATALOG: Record<string, { label: string; desc: string; scene: string }> = {
  jd_agent: { label: 'JD 智能生成', desc: '岗位描述撰写与核心能力画像提取', scene: '企业发布职位' },
  intent_search_agent: { label: '意图语义搜索', desc: '求职自然语言意图解析与词典归一化', scene: '求职者职位搜索' },
  resume_agent: { label: '简历解析诊断', desc: '多格式简历结构化提取与质量评分建议', scene: '简历上传与诊断' },
  matching_agent: { label: '人岗智能匹配', desc: '技能、经验、学历多维加权评分归因', scene: '简历投递初筛' },
  interview_agent: { label: 'AI 模拟面试', desc: '多轮动态追问与综合能力评估报告', scene: '在线智能面试' },
  qa_agent: { label: '智能招聘问答', desc: '分角色平台政策咨询与业务流程指引', scene: '全端智能客服' },
  analytics_agent: { label: '漏斗分析预测', desc: '招聘转化瓶颈诊断与招满周期预测', scene: '运营与企业看板' }
}

function readJsonStorage<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key)
    if (!raw) return fallback
    return JSON.parse(raw) as T
  } catch {
    return fallback
  }
}

function writeJsonStorage<T>(key: string, value: T): void {
  try {
    localStorage.setItem(key, JSON.stringify(value))
  } catch {
    // ignore storage quota errors
  }
}

function emptyFunnel(): FunnelTotals {
  return {
    jobViews: 0,
    applicationsCount: 0,
    screenedCount: 0,
    interviewsCount: 0,
    offersCount: 0,
    hiredCount: 0,
    avgMatchScore: 0,
    aiCallsTotal: 0,
    aiFallbackCount: 0
  }
}

function emptyAiHealth(): AiHealth {
  return {
    status: 'UNKNOWN',
    mode: '-',
    agents: Object.keys(AGENT_CATALOG),
    lastLlmError: null
  }
}

function emptyAiMetrics(): AiMetrics {
  return {
    uptimeSeconds: 0,
    totalCalls: 0,
    llmCalls: 0,
    fallbackCalls: 0,
    errorCalls: 0,
    fallbackRate: 0,
    agents: {}
  }
}

const DEFAULT_SETTINGS: AdminSettings = {
  autoComplianceScan: true,
  highRiskDoubleConfirm: true,
  fallbackAlertThreshold: 15,
  latencyWarnMs: 1500,
  monitorAutoRefreshSec: 0
}

// Sensitive compliance terms for automatic scanning on JobPosting
export const COMPLIANCE_RULES: { keyword: string; label: string; severity: 'HIGH' | 'MEDIUM' }[] = [
  { keyword: '限男性', label: '疑似性别歧视', severity: 'HIGH' },
  { keyword: '限女性', label: '疑似性别歧视', severity: 'HIGH' },
  { keyword: '押金', label: '疑似违规收费', severity: 'HIGH' },
  { keyword: '培训贷', label: '疑似培训贷风险', severity: 'HIGH' },
  { keyword: '包过', label: '疑似夸大承诺', severity: 'MEDIUM' },
  { keyword: '刷单', label: '疑似非法兼职', severity: 'HIGH' },
  { keyword: '仅限985', label: '疑似学历歧视表述', severity: 'MEDIUM' }
]

export function scanJobCompliance(job: JobPosting, autoScanEnabled = settings.value.autoComplianceScan): {
  level: 'OK' | 'WARN' | 'RISK'
  tags: string[]
  reasons: string[]
} {
  const tags: string[] = []
  const reasons: string[] = []
  const text = `${job.title || ''} ${job.description || ''} ${job.requirements || ''}`
  let hasHigh = false

  if (autoScanEnabled) {
    for (const rule of COMPLIANCE_RULES) {
      if (text.includes(rule.keyword)) {
        if (!tags.includes(rule.label)) tags.push(rule.label)
        reasons.push(`包含敏感词「${rule.keyword}」`)
        if (rule.severity === 'HIGH') hasHigh = true
      }
    }
    if (job.salaryMax > 0 && job.salaryMin > 0 && job.salaryMax - job.salaryMin > 35) {
      tags.push('薪资跨度偏大')
      reasons.push(`薪资区间 ${job.salaryMin}K-${job.salaryMax}K 跨度超过 35K，建议核实真实性`)
    }
    if ((job.description || '').trim().length < 20) {
      tags.push('岗位描述过短')
      reasons.push('岗位职责描述字数不足 20 字')
    }
  }
  if (job.status === 'REJECTED') {
    tags.push('已驳回')
    if (job.auditRemark) reasons.push(`驳回说明：${job.auditRemark}`)
    hasHigh = true
  } else if (job.status === 'PENDING_AUDIT') {
    tags.push('待人工复核')
  }

  if (hasHigh) return { level: 'RISK', tags, reasons }
  if (tags.length > 0) return { level: 'WARN', tags, reasons }
  return { level: 'OK', tags: ['合规正常'], reasons: [] }
}

export function parseTagsFromTheme(theme?: string | null): string[] {
  if (!theme) return []
  return theme
    .split(/[·、,/|+]/)
    .map((s) => s.replace(/专场|招聘会|人才/g, '').trim())
    .filter((s) => s.length >= 2 && s.length <= 20)
    .slice(0, 5)
}

export function formatDateTime(raw?: string | null, short = false): string {
  if (!raw) return '待定'
  const normalized = raw.replace('T', ' ').replace(/\.\d+$/, '')
  const match = normalized.match(/^(\d{4})-(\d{2})-(\d{2})(?:\s+(\d{2}):(\d{2}))?/)
  if (!match) return normalized
  const [, y, m, d, hh = '09', mm = '00'] = match
  return short ? `${m}-${d} ${hh}:${mm}` : `${y}-${m}-${d} ${hh}:${mm}`
}

export function exportCsv(filename: string, headers: string[], rows: (string | number | null | undefined)[][]) {
  const escapeCell = (val: string | number | null | undefined) => {
    const str = val == null ? '' : String(val)
    if (/[",\n\r]/.test(str)) {
      return `"${str.replace(/"/g, '""')}"`
    }
    return str
  }
  const csvBody = [headers.map(escapeCell).join(','), ...rows.map((r) => r.map(escapeCell).join(','))].join('\r\n')
  const blob = new Blob(['\uFEFF' + csvBody], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}

export interface AdminTodoTask {
  id: string
  category: 'COMPANY' | 'JOB' | 'JOBFAIR' | 'AI'
  categoryLabel: string
  priority: 'HIGH' | 'MEDIUM' | 'LOW'
  title: string
  detail: string
  time: string
  targetMenu: MenuKey
  actionLabel: string
}

export function formatFairModeLabel(mode?: string | null): string {
  switch ((mode || '').toUpperCase()) {
    case 'ONLINE':
      return '线上专场'
    case 'OFFLINE':
      return '线下专场'
    case 'HYBRID':
      return '线上 + 线下'
    default:
      return mode || '专场活动'
  }
}

export function formatLatencyMs(ms?: number | null): string {
  if (ms == null || Number.isNaN(Number(ms))) return '-'
  return `${Number(ms).toFixed(1)} ms`
}

// Singleton reactive store
const activeMenu = ref<MenuKey>(resolveInitialMenu())
const loggedIn = ref<boolean>(Boolean(localStorage.getItem(TOKEN_KEY)))
const currentUser = ref<AdminUser | null>(null)
const refreshing = ref(false)
const initialLoading = ref(true)
const lastRefreshedAt = ref<string>('')
const lastDictSyncedAt = ref<string>('')
const mobileSidebarOpen = ref(false)
const sidebarCollapsed = ref(false)

const companies = ref<Company[]>([])
const jobs = ref<JobPosting[]>([])
const platformUsers = ref<PlatformUser[]>([])
const platformFunnel = ref<FunnelTotals>(emptyFunnel())
const funnelDaily = ref<DailyFunnelMetric[]>([])
const dictTerms = ref<IntentDictionary[]>([])
const aiHealth = ref<AiHealth>(emptyAiHealth())
const aiMetrics = ref<AiMetrics>(emptyAiMetrics())
const jobfairsRaw = ref<JobFair[]>([])
const fairRegistrationsMap = reactive<Record<number, JobFairRegistration[]>>({})
const fairCountsMap = reactive<Record<number, { companyCount: number; candidateCount: number }>>({})
const notifications = ref<NotificationMessage[]>([])

const fairMetaMap = ref<Record<string, JobFairExtendedMeta>>(readJsonStorage(FAIR_META_KEY, {}))
const fairDrafts = ref<(JobFair & { draftId: string })[]>(readJsonStorage(FAIR_DRAFTS_KEY, []))
const opLogs = ref<OperationLogItem[]>(readJsonStorage(OP_LOGS_KEY, []))
const settings = ref<AdminSettings>({ ...DEFAULT_SETTINGS, ...readJsonStorage(SETTINGS_KEY, {}) })

const toasts = ref<ToastItem[]>([])
let toastSeq = 1

function resolveInitialMenu(): MenuKey {
  const hash = window.location.hash.replace(/^#\/?/, '') as MenuKey
  if (ALL_MENU_ITEMS.some((m) => m.key === hash)) {
    return hash
  }
  return 'dashboard-overview'
}

let hashListenerBound = false

export function useAdminStore() {
  if (!hashListenerBound && typeof window !== 'undefined') {
    hashListenerBound = true
    window.addEventListener('hashchange', () => {
      const next = resolveInitialMenu()
      if (activeMenu.value !== next) {
        activeMenu.value = next
      }
    })
  }

  function setMenu(key: MenuKey) {
    activeMenu.value = key
    mobileSidebarOpen.value = false
    if (window.location.hash !== `#/${key}`) {
      window.history.pushState(null, '', `#/${key}`)
    }
  }

  function showToast(message: string, type: ToastItem['type'] = 'info') {
    const id = toastSeq++
    toasts.value.push({ id, type, message })
    window.setTimeout(() => {
      toasts.value = toasts.value.filter((t) => t.id !== id)
    }, 3600)
  }

  function appendLog(entry: Omit<OperationLogItem, 'id' | 'time' | 'operator'>) {
    const now = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    const timeStr = `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(now.getMinutes())}`
    const item: OperationLogItem = {
      id: `log-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      time: timeStr,
      operator: currentUser.value?.realName || currentUser.value?.username || '平台管理员',
      ...entry
    }
    opLogs.value = [item, ...opLogs.value].slice(0, 200)
    writeJsonStorage(OP_LOGS_KEY, opLogs.value)
  }

  function updateSettings(partial: Partial<AdminSettings>) {
    settings.value = { ...settings.value, ...partial }
    writeJsonStorage(SETTINGS_KEY, settings.value)
    appendLog({
      module: '系统管理',
      action: '更新系统配置',
      target: '平台风控与监控策略',
      result: 'SUCCESS',
      detail: '已保存最新告警与风控策略配置'
    })
    showToast('系统设置已保存', 'success')
  }

  function resetAuthedState() {
    loggedIn.value = false
    currentUser.value = null
    companies.value = []
    jobs.value = []
    platformUsers.value = []
    platformFunnel.value = emptyFunnel()
    funnelDaily.value = []
    dictTerms.value = []
    jobfairsRaw.value = []
    notifications.value = []
    aiHealth.value = emptyAiHealth()
    aiMetrics.value = emptyAiMetrics()
    Object.keys(fairRegistrationsMap).forEach((k) => delete fairRegistrationsMap[Number(k)])
    Object.keys(fairCountsMap).forEach((k) => delete fairCountsMap[Number(k)])
    lastRefreshedAt.value = ''
    lastDictSyncedAt.value = ''
    initialLoading.value = false
  }

  function logout() {
    localStorage.removeItem(TOKEN_KEY)
    resetAuthedState()
    showToast('已安全退出登录', 'info')
  }

  setUnauthorizedHandler(() => {
    resetAuthedState()
    showToast('管理员会话已过期，请重新登录', 'warning')
  })

  async function hydrateUser() {
    try {
      const me = await unwrap<AdminUser>(http.get('/users/me'))
      if (me?.role && me.role !== 'ADMIN') {
        localStorage.removeItem(TOKEN_KEY)
        resetAuthedState()
        showToast(`账号角色为 ${me.role}，请使用管理员账号登录`, 'error')
        return
      }
      currentUser.value = me
    } catch {
      if (!currentUser.value) {
        resetAuthedState()
      }
    }
  }

  async function login(username: string, password: string): Promise<boolean> {
    try {
      const res = await unwrap<any>(http.post('/auth/login', { username: username.trim(), password }))
      if (res.user?.role && res.user.role !== 'ADMIN') {
        showToast(`账号 ${res.user.username} 角色为 ${res.user.role}，请使用管理员账号登录`, 'error')
        return false
      }
      localStorage.setItem(TOKEN_KEY, res.token)
      currentUser.value = res.user
      loggedIn.value = true
      appendLog({
        module: '系统管理',
        action: '管理员登录',
        target: res.user?.username || username,
        result: 'SUCCESS',
        detail: '登录运营管理后台'
      })
      showToast('欢迎回来，已加载平台运营数据', 'success')
      await refreshAll()
      return true
    } catch (e: any) {
      showToast(`登录失败：${e.message}`, 'error')
      return false
    }
  }

  async function loadJobFairRegistrations(fairId: number) {
    try {
      const regs = await unwrap<JobFairRegistration[]>(http.get(`/jobfairs/${fairId}/registrations`))
      const list = Array.isArray(regs) ? regs : []
      fairRegistrationsMap[fairId] = list
      fairCountsMap[fairId] = {
        companyCount: list.filter((r) => r.participantType === 'COMPANY' && r.reviewStatus !== 'REJECTED').length,
        candidateCount: list.filter((r) => r.participantType === 'CANDIDATE').length
      }
      return true
    } catch {
      showToast('报名名单加载失败，请刷新后重试', 'warning')
      return false
    }
  }

  async function reviewRegistration(fairId: number, id: number, status: 'APPROVED' | 'REJECTED') {
    const reg = await unwrap<JobFairRegistration>(http.post(`/jobfairs/${fairId}/registrations/${id}/review`, { status }))
    appendLog({ module: '招聘会管理', action: '审核参展申请', target: reg.participantName,
      result: 'SUCCESS', detail: reg.boothNo ? `通过，展位 ${reg.boothNo}` : '已驳回' })
    await loadJobFairRegistrations(fairId)
    showToast(reg.boothNo ? `已通过，展位 ${reg.boothNo}` : '参展申请已驳回', 'success')
  }

  async function loadPlatformUsers() {
    if (!loggedIn.value) return
    try {
      const list = await unwrap<PlatformUser[]>(http.get('/users'))
      platformUsers.value = Array.isArray(list) ? list : []
    } catch {
      // ignore
    }
  }

  async function refreshAll(silent = false): Promise<boolean> {
    if (!loggedIn.value) return false
    refreshing.value = true
    const errors: string[] = []
    try {
      const ov = await unwrap<any>(http.get('/bff/admin/overview'))
      if (ov.partial) showToast('部分运营数据暂未加载，请稍后刷新', 'warning')
      companies.value = Array.isArray(ov.companies) ? ov.companies : []
      jobs.value = Array.isArray(ov.jobs) ? ov.jobs : []
      platformFunnel.value = ov.funnel?.totals ? { ...emptyFunnel(), ...ov.funnel.totals } : emptyFunnel()
      funnelDaily.value = Array.isArray(ov.funnel?.daily) ? ov.funnel.daily : []
      aiHealth.value = ov.aiHealth ? { ...emptyAiHealth(), ...ov.aiHealth } : emptyAiHealth()
      aiMetrics.value = ov.aiMetrics ? { ...emptyAiMetrics(), ...ov.aiMetrics } : emptyAiMetrics()
    } catch (e: any) {
      aiHealth.value = emptyAiHealth()
      errors.push(`总览(${e.message})`)
    }

    const [dictRes, fairRes, notifRes, countsRes, usersRes] = await Promise.allSettled([
      unwrap<IntentDictionary[]>(http.get('/dict')),
      unwrap<JobFair[]>(http.get('/jobfairs')),
      unwrap<NotificationMessage[]>(http.get('/notifications')),
      unwrap<Record<string, { companyCount: number; candidateCount: number }>>(http.get('/jobfairs/registration-counts')),
      unwrap<PlatformUser[]>(http.get('/users'))
    ])

    if (dictRes.status === 'fulfilled') {
      dictTerms.value = Array.isArray(dictRes.value) ? dictRes.value : []
    } else {
      errors.push(`词典(${dictRes.reason?.message || '失败'})`)
    }

    if (fairRes.status === 'fulfilled') {
      jobfairsRaw.value = Array.isArray(fairRes.value) ? fairRes.value : []
      if (countsRes.status === 'fulfilled' && countsRes.value && typeof countsRes.value === 'object') {
        for (const [k, v] of Object.entries(countsRes.value)) {
          fairCountsMap[Number(k)] = v
        }
      } else {
        // Graceful fallback only for first 5 fairs if counts endpoint isn't active yet
        await Promise.allSettled(jobfairsRaw.value.slice(0, 5).map((f) => loadJobFairRegistrations(f.id)))
      }
    } else {
      errors.push(`招聘会(${fairRes.reason?.message || '失败'})`)
    }

    if (notifRes.status === 'fulfilled') {
      notifications.value = Array.isArray(notifRes.value) ? notifRes.value : []
    }

    if (usersRes.status === 'fulfilled') {
      platformUsers.value = Array.isArray(usersRes.value) ? usersRes.value : []
    }

    const now = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    lastRefreshedAt.value = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
    refreshing.value = false
    initialLoading.value = false

    if (errors.length && !silent) {
      showToast(`部分模块数据加载失败：${errors.join('；')}`, 'warning')
    }
    return errors.length === 0
  }

  async function refreshAiOnly(): Promise<boolean> {
    if (!loggedIn.value) return false
    try {
      const [h, m] = await Promise.all([
        unwrap<AiHealth>(http.get('/ai/health')),
        unwrap<AiMetrics>(http.get('/ai/metrics'))
      ])
      aiHealth.value = { ...emptyAiHealth(), ...h }
      aiMetrics.value = { ...emptyAiMetrics(), ...m }
      const now = new Date()
      const pad = (n: number) => String(n).padStart(2, '0')
      lastRefreshedAt.value = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
      return true
    } catch (e: any) {
      aiHealth.value = emptyAiHealth()
      showToast(`刷新智能体状态失败：${e.message}`, 'error')
      return false
    }
  }

  async function auditCompany(
    company: Company,
    auditStatus: 'APPROVED' | 'REJECTED',
    riskLevel: 'LOW' | 'MEDIUM' | 'HIGH',
    auditRemark: string
  ) {
    try {
      const updated = await unwrap<Company>(
        http.post(`/admin/companies/${company.id}/audit`, {
          auditStatus,
          riskLevel,
          auditRemark: auditRemark.trim() || (auditStatus === 'APPROVED' ? '管理端资质审核通过' : '资质证明材料不符合要求')
        })
      )
      company.auditStatus = updated.auditStatus
      company.riskLevel = updated.riskLevel
      company.auditRemark = updated.auditRemark
      company.updatedAt = updated.updatedAt
      appendLog({
        module: '企业审核',
        action: auditStatus === 'APPROVED' ? '审核通过' : '审核驳回',
        target: company.name,
        result: 'SUCCESS',
        detail: `风险等级：${riskLevel}；备注：${updated.auditRemark || '-'}`
      })
      showToast(`企业「${company.name}」已更新为${auditStatus === 'APPROVED' ? '已通过' : '已驳回'}`, 'success')
      return updated
    } catch (e: any) {
      appendLog({
        module: '企业审核',
        action: '资质审核',
        target: company.name,
        result: 'FAILED',
        detail: e.message
      })
      showToast(`企业审核失败：${e.message}`, 'error')
      throw e
    }
  }

  async function auditJob(job: JobPosting, status: 'OPEN' | 'CLOSED' | 'REJECTED', auditRemark?: string) {
    const defaultRemark =
      status === 'OPEN' ? '管理端合规审核上架' : status === 'CLOSED' ? '管理端下架关闭' : '职位内容不符合平台发布规范'
    try {
      const updated = await unwrap<JobPosting>(
        http.post(`/jobs/${job.id}/audit`, {
          status,
          auditRemark: auditRemark?.trim() || defaultRemark
        })
      )
      job.status = updated.status
      job.auditRemark = updated.auditRemark
      job.updatedAt = updated.updatedAt
      const label = status === 'OPEN' ? '上架' : status === 'CLOSED' ? '关闭' : '驳回'
      appendLog({
        module: '职位合规',
        action: `职位${label}`,
        target: `${job.title} (#${job.id})`,
        result: 'SUCCESS',
        detail: updated.auditRemark || defaultRemark
      })
      return updated
    } catch (e: any) {
      appendLog({
        module: '职位合规',
        action: '更新职位状态',
        target: `${job.title} (#${job.id})`,
        result: 'FAILED',
        detail: e.message
      })
      throw e
    }
  }

  async function saveDictTerm(payload: {
    dictType: string
    canonicalTerm: string
    synonyms: string[]
    weight: number
  }) {
    const saved = await unwrap<IntentDictionary>(http.post('/dict', payload))
    const idx = dictTerms.value.findIndex((d) => d.id === saved.id || (d.dictType === saved.dictType && d.canonicalTerm === saved.canonicalTerm))
    if (idx >= 0) {
      dictTerms.value.splice(idx, 1, saved)
    } else {
      dictTerms.value.unshift(saved)
    }
    const now = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    lastDictSyncedAt.value = saved.syncedRedis ? `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}` : ''
    const typeNameMap: Record<string, string> = { SKILL: '技能词典', CITY: '城市词典', ROLE: '岗位词典', BENEFIT: '福利词典' }
    appendLog({
      module: '意图词典',
      action: idx >= 0 ? '更新词条' : '新增词条',
      target: `${saved.canonicalTerm}（${typeNameMap[saved.dictType] || saved.dictType}）`,
      result: 'SUCCESS',
      detail: `同义词 ${payload.synonyms.length} 个，权重 ${saved.weight}，${saved.syncedRedis ? 'Redis 已同步' : '仅更新 AI 内存词典'}`
    })
    showToast(saved.syncedRedis ? `词条「${saved.canonicalTerm}」已保存并实时同步` : '已保存，Redis 尚未同步', saved.syncedRedis ? 'success' : 'warning')
    return saved
  }

  async function deleteDictTerm(term: IntentDictionary) {
    await unwrap(http.delete(`/dict/${term.id}`))
    dictTerms.value = dictTerms.value.filter((d) => d.id !== term.id)
    appendLog({
      module: '意图词典',
      action: '删除词条',
      target: term.canonicalTerm,
      result: 'SUCCESS',
      detail: '已从词典库移除该词条'
    })
    showToast(`已删除词条「${term.canonicalTerm}」`, 'info')
  }

  function saveFairExtendedMeta(key: string, meta: JobFairExtendedMeta) {
    fairMetaMap.value = {
      ...fairMetaMap.value,
      [key]: { ...(fairMetaMap.value[key] || {}), ...meta }
    }
    writeJsonStorage(FAIR_META_KEY, fairMetaMap.value)
  }

  function saveJobFairDraft(
    form: {
      draftId?: string
      title: string
      description: string
      tags: string[]
      coverDataUrl?: string
      mode: 'ONLINE' | 'OFFLINE' | 'HYBRID'
      city: string
      address: string
      startTime: string
      endTime: string
      registrationDeadline: string
      companyLimit: number
      candidateLimit: number
      needAudit: boolean
    }
  ) {
    const draftId = form.draftId || `draft-${Date.now()}`
    const theme = form.tags.length ? form.tags.join(' · ') : '综合人才专场'
    const draftItem: JobFair & { draftId: string } = {
      id: -Math.abs(Date.now() % 1000000),
      draftId,
      isDraft: true,
      title: form.title.trim() || '未命名招聘会草稿',
      theme,
      city: form.city.trim() || '待定',
      mode: form.mode,
      startTime: form.startTime || null,
      endTime: form.endTime || null,
      description: form.description.trim(),
      status: 'DRAFT',
      createdAt: new Date().toISOString()
    }
    const existingIdx = fairDrafts.value.findIndex((d) => d.draftId === draftId)
    if (existingIdx >= 0) {
      draftItem.id = fairDrafts.value[existingIdx].id
      fairDrafts.value.splice(existingIdx, 1, draftItem)
    } else {
      fairDrafts.value = [draftItem, ...fairDrafts.value]
    }
    writeJsonStorage(FAIR_DRAFTS_KEY, fairDrafts.value)
    saveFairExtendedMeta(draftId, {
      coverDataUrl: form.coverDataUrl,
      tags: form.tags,
      address: form.address,
      startTime: form.startTime,
      endTime: form.endTime,
      registrationDeadline: form.registrationDeadline,
      companyLimit: form.companyLimit,
      candidateLimit: form.candidateLimit,
      needAudit: form.needAudit
    })
    appendLog({
      module: '招聘会管理',
      action: '保存草稿',
      target: draftItem.title,
      result: 'SUCCESS',
      detail: `举办形式：${formatFairModeLabel(form.mode)}，城市：${draftItem.city}`
    })
    showToast(`招聘会草稿「${draftItem.title}」已保存`, 'success')
  }

  function deleteJobFairDraft(draftId: string) {
    const target = fairDrafts.value.find((d) => d.draftId === draftId)
    fairDrafts.value = fairDrafts.value.filter((d) => d.draftId !== draftId)
    writeJsonStorage(FAIR_DRAFTS_KEY, fairDrafts.value)
    if (target) {
      appendLog({
        module: '招聘会管理',
        action: '删除草稿',
        target: target.title,
        result: 'SUCCESS',
        detail: '已移除本地草稿记录'
      })
      showToast(`已删除草稿「${target.title}」`, 'info')
    }
  }

  async function publishJobFair(form: {
    editingFairId?: number | null
    draftId?: string
    title: string
    description: string
    tags: string[]
    coverDataUrl?: string
    mode: 'ONLINE' | 'OFFLINE' | 'HYBRID'
    city: string
    address: string
    startTime: string
    endTime: string
    registrationDeadline: string
    companyLimit: number
    candidateLimit: number
    needAudit: boolean
    status?: 'UPCOMING' | 'LIVE' | 'ENDED'
  }) {
    const theme = form.tags.length ? form.tags.join(' · ') : '重点人才专场'
    const policy = {
      address: form.address.trim(),
      registrationDeadline: form.registrationDeadline || '',
      companyLimit: form.companyLimit,
      candidateLimit: form.candidateLimit,
      needAudit: form.needAudit
    }
    // Editing an existing published job fair -> persist to backend PUT /api/jobfairs/{id}
    if (form.editingFairId && form.editingFairId > 0) {
      const updated = await unwrap<JobFair>(
        http.put(`/jobfairs/${form.editingFairId}`, {
          ...policy,
          title: form.title.trim(),
          theme,
          city: form.city.trim() || (form.mode === 'ONLINE' ? '线上专场' : '北京'),
          mode: form.mode,
          startTime: form.startTime || undefined,
          endTime: form.endTime || undefined,
          description: form.description.trim(),
          status: form.status
        })
      )
      const idx = jobfairsRaw.value.findIndex((f) => f.id === updated.id)
      if (idx >= 0) jobfairsRaw.value.splice(idx, 1, updated)

      saveFairExtendedMeta(String(form.editingFairId), {
        coverDataUrl: form.coverDataUrl,
        tags: form.tags,
        address: form.address,
        startTime: undefined,
        endTime: undefined,
        registrationDeadline: form.registrationDeadline || undefined,
        companyLimit: form.companyLimit,
        candidateLimit: form.candidateLimit,
        needAudit: form.needAudit,
        titleOverride: undefined,
        descriptionOverride: undefined,
        cityOverride: undefined,
        modeOverride: undefined,
        statusOverride: undefined
      })
      appendLog({
        module: '招聘会管理',
        action: '更新招聘会配置',
        target: updated.title,
        result: 'SUCCESS',
        detail: '已同步更新至后端数据库与全端展示'
      })
      showToast(`招聘会「${updated.title}」配置已更新`, 'success')
      return updated
    }

    const saved = await unwrap<JobFair>(
      http.post('/jobfairs', {
        ...policy,
        title: form.title.trim(),
        theme,
        city: form.city.trim() || (form.mode === 'ONLINE' ? '线上专场' : '北京'),
        mode: form.mode,
        startTime: form.startTime || undefined,
        endTime: form.endTime || undefined,
        description: form.description.trim() || '面向优质企业与专业人才的精准对接专场招聘会'
      })
    )
    jobfairsRaw.value = [saved, ...jobfairsRaw.value]
    fairRegistrationsMap[saved.id] = []
    fairCountsMap[saved.id] = { companyCount: 0, candidateCount: 0 }
    saveFairExtendedMeta(String(saved.id), {
      coverDataUrl: form.coverDataUrl,
      tags: form.tags,
      address: form.address,
      registrationDeadline: form.registrationDeadline || undefined,
      companyLimit: form.companyLimit,
      candidateLimit: form.candidateLimit,
      needAudit: form.needAudit
    })
    if (form.draftId) {
      fairDrafts.value = fairDrafts.value.filter((d) => d.draftId !== form.draftId)
      writeJsonStorage(FAIR_DRAFTS_KEY, fairDrafts.value)
    }
    appendLog({
      module: '招聘会管理',
      action: '发布招聘会',
      target: saved.title,
      result: 'SUCCESS',
      detail: `编号 #${saved.id}，形式：${saved.mode}，城市：${saved.city}`
    })
    showToast(`招聘会「${saved.title}」发布成功`, 'success')
    return saved
  }

  async function updateFairStatus(fair: JobFairDisplayItem, nextStatus: 'UPCOMING' | 'LIVE' | 'ENDED') {
    const map: Record<string, string> = { UPCOMING: '即将开始', LIVE: '进行中', ENDED: '已结束' }
    try {
      if (!fair.isDraft && fair.id > 0) {
        const updated = await unwrap<JobFair>(
          http.put(`/jobfairs/${fair.id}`, { status: nextStatus })
        )
        const idx = jobfairsRaw.value.findIndex((f) => f.id === updated.id)
        if (idx >= 0) jobfairsRaw.value.splice(idx, 1, updated)
        saveFairExtendedMeta(String(fair.id), { statusOverride: undefined })
      } else if (fair.draftId) {
        saveFairExtendedMeta(fair.draftId, { statusOverride: nextStatus })
      }
      appendLog({
        module: '招聘会管理',
        action: '变更活动状态',
        target: fair.title,
        result: 'SUCCESS',
        detail: `状态变更为「${map[nextStatus]}」`
      })
      showToast(`招聘会「${fair.title}」状态已更新为${map[nextStatus]}`, 'success')
    } catch (e: any) {
      appendLog({
        module: '招聘会管理',
        action: '变更活动状态',
        target: fair.title,
        result: 'FAILED',
        detail: e.message
      })
      showToast(`状态变更失败：${e.message}`, 'error')
    }
  }

  async function markNotificationRead(notif: NotificationMessage) {
    if (notif.isRead === 1) return
    try {
      await unwrap(http.post(`/notifications/${notif.id}/read`))
      notif.isRead = 1
    } catch {
      showToast('标记已读失败，请稍后重试', 'warning')
    }
  }

  async function markAllNotificationsRead() {
    const unread = notifications.value.filter((n) => n.isRead === 0)
    if (!unread.length) return
    try {
      await unwrap(http.post('/notifications/read-all'))
    } catch {
      showToast('批量标记失败，请稍后重试', 'warning')
      return
    }
    unread.forEach((n) => (n.isRead = 1))
    showToast('已将全部站内通知标为已读', 'success')
  }

  // Computed unified JobFairs (real backend fairs + saved drafts + extended metadata + registration counts)
  const jobfairs = computed<JobFairDisplayItem[]>(() => {
    const published: JobFairDisplayItem[] = jobfairsRaw.value.map((f) => {
      const meta = fairMetaMap.value[String(f.id)] || {}
      const regs = fairRegistrationsMap[f.id] || []
      const counts = fairCountsMap[f.id]
      const companyCount = counts ? counts.companyCount : regs.filter((r) => r.participantType === 'COMPANY').length
      const candidateCount = counts ? counts.candidateCount : regs.filter((r) => r.participantType === 'CANDIDATE').length
      const parsedTags = meta.tags && meta.tags.length ? meta.tags : parseTagsFromTheme(f.theme)
      return {
        ...f,
        title: meta.titleOverride || f.title,
        description: meta.descriptionOverride ?? f.description,
        city: meta.cityOverride || f.city,
        mode: meta.modeOverride || f.mode,
        startTime: meta.startTime || f.startTime,
        endTime: meta.endTime || f.endTime,
        status: meta.statusOverride || f.status,
        coverDataUrl: meta.coverDataUrl,
        tags: parsedTags,
        address: f.address ?? meta.address ?? '',
        registrationDeadline: f.registrationDeadline ?? '',
        companyLimit: f.companyLimit ?? 50,
        candidateLimit: f.candidateLimit ?? 2000,
        needAudit: f.needAudit ?? false,
        companyCount,
        candidateCount,
        registrations: regs,
        isDraft: false
      }
    })

    const drafts: JobFairDisplayItem[] = fairDrafts.value.map((d) => {
      const meta = fairMetaMap.value[d.draftId] || {}
      return {
        ...d,
        status: 'DRAFT',
        coverDataUrl: meta.coverDataUrl,
        tags: meta.tags && meta.tags.length ? meta.tags : parseTagsFromTheme(d.theme),
        address: meta.address || '',
        registrationDeadline: meta.registrationDeadline || '',
        companyLimit: meta.companyLimit ?? 50,
        candidateLimit: meta.candidateLimit ?? 2000,
        needAudit: meta.needAudit ?? true,
        companyCount: 0,
        candidateCount: 0,
        registrations: [],
        isDraft: true
      }
    })

    return [...drafts, ...published].sort((a, b) => {
      const ta = a.createdAt ? new Date(a.createdAt).getTime() : 0
      const tb = b.createdAt ? new Date(b.createdAt).getTime() : 0
      return tb - ta
    })
  })

  // Computed operational badges
  const aiStatus = computed(() => {
    const health = aiHealth.value
    if (health.status !== 'UP') return { tone: 'danger', label: '服务状态异常' }
    if (health.lastLlmError) return { tone: 'warning', label: '最近模型调用失败' }
    if (health.lastEmbeddingError) return { tone: 'warning', label: '向量服务降级' }
    if (health.mode !== 'llm') return { tone: 'warning', label: '规则兜底模式' }
    if (!aiMetrics.value.llmCalls) return { tone: 'info', label: '等待首次模型响应' }
    return { tone: 'success', label: '大模型已响应' }
  })
  const modelRate = computed(() => {
    const m = aiMetrics.value
    return m.totalCalls ? ((m.llmCalls / m.totalCalls) * 100).toFixed(1) : '—'
  })
  const pendingCompaniesCount = computed(() => companies.value.filter((c) => c.auditStatus === 'PENDING').length)
  const flaggedOrPendingJobsCount = computed(() =>
    jobs.value.filter((j) => j.status === 'PENDING_AUDIT' || scanJobCompliance(j).level !== 'OK').length
  )
  const degradationAlertCount = computed(() => {
    const ratePct = (aiMetrics.value.fallbackRate || 0) * 100
    let count = 0
    if (aiHealth.value.lastLlmError) count += 1
    if (aiHealth.value.lastEmbeddingError) count += 1
    if (aiMetrics.value.fallbackCalls > 0 && ratePct >= settings.value.fallbackAlertThreshold) count += 1
    return count
  })

  // Unified operational todo list shared across Sidebar badge, Topbar, Dashboard Overview, and TodosView
  const todoTasks = computed<AdminTodoTask[]>(() => {
    const list: AdminTodoTask[] = []

    for (const c of companies.value.filter((x) => x.auditStatus === 'PENDING')) {
      list.push({
        id: `company-${c.id}`,
        category: 'COMPANY',
        categoryLabel: '企业审核',
        priority: c.riskLevel === 'HIGH' ? 'HIGH' : 'MEDIUM',
        title: `核验入驻企业「${c.name}」资质材料`,
        detail: `${c.city} · ${c.industry} · 信用代码 ${c.licenseNo}`,
        time: formatDateTime(c.createdAt, true),
        targetMenu: 'business-companies',
        actionLabel: '前往审核'
      })
    }

    for (const j of jobs.value) {
      const scan = scanJobCompliance(j)
      if (j.status === 'PENDING_AUDIT' || scan.level !== 'OK') {
        list.push({
          id: `job-${j.id}`,
          category: 'JOB',
          categoryLabel: '职位合规',
          priority: scan.level === 'RISK' ? 'HIGH' : 'MEDIUM',
          title: `复核职位「${j.title}」合规状态`,
          detail: `${j.companyName} · ${scan.reasons[0] || scan.tags.join('、')}`,
          time: formatDateTime(j.updatedAt || j.createdAt, true),
          targetMenu: 'business-jobs',
          actionLabel: '前往处理'
        })
      }
    }

    for (const f of jobfairs.value.filter((x) => x.status === 'DRAFT' || x.status === 'UPCOMING')) {
      list.push({
        id: `fair-${f.isDraft ? f.draftId : f.id}`,
        category: 'JOBFAIR',
        categoryLabel: '招聘会跟进',
        priority: 'LOW',
        title: f.status === 'DRAFT' ? `完善并发布招聘会草稿「${f.title}」` : `确认即将开始的招聘会「${f.title}」筹备进度`,
        detail: `举办时间：${formatDateTime(f.startTime, true)} · 已入驻 ${f.companyCount} 家企业`,
        time: formatDateTime(f.createdAt, true),
        targetMenu: 'business-jobfairs',
        actionLabel: '查看活动'
      })
    }

    if (aiHealth.value.lastLlmError || degradationAlertCount.value > 0) {
      list.push({
        id: 'ai-degradation',
        category: 'AI',
        categoryLabel: '服务告警',
        priority: 'HIGH',
        title:
          aiHealth.value.mode === 'llm'
            ? '排查智能体模型调用异常与降级告警'
            : '当前智能服务以本地规则兜底模式运行',
        detail:
          aiHealth.value.lastLlmError || aiHealth.value.lastEmbeddingError ||
          `规则兜底占比 ${((aiMetrics.value.fallbackRate || 0) * 100).toFixed(1)}%（阈值 ${settings.value.fallbackAlertThreshold}%）`,
        time: lastRefreshedAt.value || '刚刚',
        targetMenu: 'ai-degradation',
        actionLabel: '查看降级记录'
      })
    }

    return list
  })

  const totalTodosCount = computed(() => todoTasks.value.length)
  const unreadNotificationCount = computed(
    () => notifications.value.filter((n) => n.isRead === 0).length + pendingCompaniesCount.value + degradationAlertCount.value
  )

  const currentMenuDef = computed(
    () => ALL_MENU_ITEMS.find((m) => m.key === activeMenu.value) || ALL_MENU_ITEMS[0]
  )

  // Baseline + recorded operation logs
  const allOperationLogs = computed<OperationLogItem[]>(() => {
    const derived: OperationLogItem[] = []
    for (const c of companies.value) {
      if (c.updatedAt) {
        derived.push({
          id: `sys-co-${c.id}`,
          time: formatDateTime(c.updatedAt),
          operator: c.auditStatus === 'PENDING' ? '企业提交' : '平台风控管理员',
          module: '企业审核',
          action: c.auditStatus === 'APPROVED' ? '企业资质通过' : c.auditStatus === 'REJECTED' ? '企业资质驳回' : '提交入驻申请',
          target: c.name,
          result: 'SUCCESS',
          detail: c.auditRemark || `统一社会信用代码 ${c.licenseNo}`
        })
      }
    }
    for (const f of jobfairsRaw.value) {
      if (f.createdAt) {
        derived.push({
          id: `sys-fair-${f.id}`,
          time: formatDateTime(f.createdAt),
          operator: '平台风控管理员',
          module: '招聘会管理',
          action: '发布招聘会',
          target: f.title,
          result: 'SUCCESS',
          detail: `${f.city} · ${formatFairModeLabel(f.mode)}`
        })
      }
    }
    const normalizedLocal = opLogs.value.map((l) => ({
      ...l,
      time: formatDateTime(l.time)
    }))
    const merged = [...normalizedLocal, ...derived]
    const seen = new Set<string>()
    return merged
      .filter((item) => {
        if (seen.has(item.id)) return false
        seen.add(item.id)
        return true
      })
      .sort((a, b) => b.time.localeCompare(a.time))
  })

  return {
    activeMenu,
    currentMenuDef,
    loggedIn,
    currentUser,
    refreshing,
    initialLoading,
    lastRefreshedAt,
    lastDictSyncedAt,
    mobileSidebarOpen,
    sidebarCollapsed,
    companies,
    jobs,
    platformUsers,
    platformFunnel,
    funnelDaily,
    dictTerms,
    aiHealth,
    aiMetrics,
    aiStatus,
    modelRate,
    jobfairs,
    notifications,
    settings,
    toasts,
    pendingCompaniesCount,
    flaggedOrPendingJobsCount,
    degradationAlertCount,
    todoTasks,
    totalTodosCount,
    unreadNotificationCount,
    allOperationLogs,
    setMenu,
    showToast,
    appendLog,
    updateSettings,
    hydrateUser,
    login,
    logout,
    refreshAll,
    refreshAiOnly,
    loadPlatformUsers,
    loadJobFairRegistrations,
    reviewRegistration,
    auditCompany,
    auditJob,
    saveDictTerm,
    deleteDictTerm,
    saveJobFairDraft,
    deleteJobFairDraft,
    publishJobFair,
    updateFairStatus,
    markNotificationRead,
    markAllNotificationsRead
  }
}
