import { computed, reactive, ref, watch } from 'vue'
import { http, setUnauthorizedHandler, TOKEN_KEY, unwrap } from '../api'
import type {
  ApplicationEventLog,
  CandidateResume,
  CompanyProfile,
  DailyFunnelMetric,
  FunnelTotals,
  HrChatThread,
  InterviewSession,
  JobApplication,
  JobDraft,
  JobFair,
  JobFairRegistration,
  JobOffer,
  JobPosting,
  MenuItemDef,
  NotificationMessage,
  QaChatMessage,
  RecruiterMenuKey,
  RecruiterUser,
  ToastItem
} from '../types'
import { formatDateTime, formatNowTime } from '../utils/format'

const JOB_DRAFTS_KEY = 'jobmeet_hr_job_drafts_v1'
const TALENT_POOL_KEY = 'jobmeet_hr_talent_pool_v1'
const HR_CHATS_KEY = 'jobmeet_hr_chat_threads_v1'
const HR_NOTES_KEY = 'jobmeet_hr_cand_notes_v1'

function readStorage<T>(key: string, fallback: T): T {
  try {
    if (!currentUser.value) return fallback
    const raw = localStorage.getItem(`${key}:${currentUser.value.id}`)
    return raw ? (JSON.parse(raw) as T) : fallback
  } catch {
    return fallback
  }
}

function writeStorage<T>(key: string, value: T) {
  try {
    if (currentUser.value) localStorage.setItem(`${key}:${currentUser.value.id}`, JSON.stringify(value))
  } catch {
    // ignore quota
  }
}

export const MENU_GROUPS: { group: string; items: MenuItemDef[] }[] = [
  {
    group: '工作台',
    items: [{ key: 'dashboard', label: '招聘概览', group: '工作台', icon: 'dashboard' }]
  },
  {
    group: '职位管理',
    items: [
      { key: 'jobs', label: '职位列表', group: '职位管理', icon: 'briefcase' },
      { key: 'job-publish', label: '发布职位', group: '职位管理', icon: 'plus' }
    ]
  },
  {
    group: '人才与筛选',
    items: [
      { key: 'resume-screen', label: 'AI 简历筛选', group: '人才与筛选', icon: 'file-text' },
      { key: 'talents', label: '人才推荐与人才库', group: '人才与筛选', icon: 'star' }
    ]
  },
  {
    group: '招聘流程',
    items: [
      { key: 'pipeline', label: '候选人看板', group: '招聘流程', icon: 'kanban' },
      { key: 'interviews', label: '面试与 Offer', group: '招聘流程', icon: 'mic' }
    ]
  },
  {
    group: '沟通与活动',
    items: [
      { key: 'messages', label: '消息中心', group: '沟通与活动', icon: 'message-circle' },
      { key: 'jobfairs', label: '招聘会参展', group: '沟通与活动', icon: 'calendar' }
    ]
  },
  {
    group: '智能与数据',
    items: [
      { key: 'copilot', label: 'AI 招聘助手', group: '智能与数据', icon: 'sparkles' },
      { key: 'analytics', label: '数据分析', group: '智能与数据', icon: 'trending-up' },
      { key: 'company', label: '企业管理', group: '智能与数据', icon: 'building' }
    ]
  }
]

export const ALL_MENU_ITEMS: MenuItemDef[] = MENU_GROUPS.flatMap((g) => g.items)

function resolveInitialMenu(): RecruiterMenuKey {
  const hash = window.location.hash.replace(/^#\/?/, '') as RecruiterMenuKey
  return ALL_MENU_ITEMS.some((m) => m.key === hash) ? hash : 'dashboard'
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

// Singleton state
const activeMenu = ref<RecruiterMenuKey>(resolveInitialMenu())
const loggedIn = ref<boolean>(Boolean(localStorage.getItem(TOKEN_KEY)))
const currentUser = ref<RecruiterUser | null>(null)
const companyProfile = ref<CompanyProfile | null>(null)
const mySubmittedCompanies = ref<CompanyProfile[]>([])

const refreshing = ref(false)
const lastRefreshedAt = ref('')
const mobileSidebarOpen = ref(false)
const sidebarCollapsed = ref(false)

const jobs = ref<JobPosting[]>([])
const jobDrafts = ref<JobDraft[]>([])
const editingDraft = ref<JobDraft | null>(null)
const editingJob = ref<JobPosting | null>(null)
const selectedScreenAppId = ref<number | null>(null)

const applications = ref<JobApplication[]>([])
const interviews = ref<InterviewSession[]>([])
const offers = ref<JobOffer[]>([])
const notifications = ref<NotificationMessage[]>([])
const funnel = ref<FunnelTotals>(emptyFunnel())
const funnelDaily = ref<DailyFunnelMetric[]>([])
const jobfairs = ref<JobFair[]>([])
const myFairRegistrations = ref<JobFairRegistration[]>([])

// Resume cache & HR saved talent pool & notes
const resumeCache = reactive<Record<number, CandidateResume>>({})
const savedTalentAppIds = ref<number[]>([])
const hrNotesMap = ref<Record<number, string>>({})

// HR Chat threads
const chatThreads = ref<HrChatThread[]>([])
const activeThreadId = ref('')

watch(() => currentUser.value?.id, (id) => {
  if (!id) return
  jobDrafts.value = readStorage(JOB_DRAFTS_KEY, [])
  savedTalentAppIds.value = readStorage(TALENT_POOL_KEY, [])
  hrNotesMap.value = readStorage(HR_NOTES_KEY, {})
  chatThreads.value = readStorage(HR_CHATS_KEY, [])
  activeThreadId.value = chatThreads.value[0]?.id || ''
}, { flush: 'sync' })

// Copilot messages
const copilotMessages = ref<QaChatMessage[]>([
  {
    id: 'hr-welcome',
    role: 'assistant',
    content: '你好！我是职遇 JobMeet AI 招聘助手，支持解读 AI 面试评估、诊断招聘漏斗瓶颈、辅助编写职位 JD 及回复候选人咨询。你可以直接点击上方常用问题，或在下方输入框提问。',
    time: formatNowTime()
  }
])

const toasts = ref<ToastItem[]>([])
let toastSeq = 1
let hashListenerBound = false

export function useRecruiterStore() {
  if (!hashListenerBound && typeof window !== 'undefined') {
    hashListenerBound = true
    window.addEventListener('hashchange', () => {
      const next = resolveInitialMenu()
      if (activeMenu.value !== next) activeMenu.value = next
    })
  }

  function setMenu(key: RecruiterMenuKey) {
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

  function resetAuthedState() {
    loggedIn.value = false
    currentUser.value = null
    companyProfile.value = null
    mySubmittedCompanies.value = []
    jobs.value = []
    applications.value = []
    interviews.value = []
    offers.value = []
    notifications.value = []
    funnel.value = emptyFunnel()
    funnelDaily.value = []
    jobfairs.value = []
    myFairRegistrations.value = []
    editingJob.value = null
    editingDraft.value = null
    selectedScreenAppId.value = null
    Object.keys(resumeCache).forEach((k) => delete resumeCache[Number(k)])
    chatThreads.value = []
    activeThreadId.value = ''
    savedTalentAppIds.value = []
    hrNotesMap.value = {}
    jobDrafts.value = []
    copilotMessages.value = [
      {
        id: 'hr-welcome',
        role: 'assistant',
        content: '你好！我是职遇 JobMeet AI 招聘助手，支持解读 AI 面试评估、诊断招聘漏斗瓶颈、辅助编写职位 JD 及回复候选人咨询。你可以直接点击上方常用问题，或在下方输入框提问。',
        time: formatNowTime()
      }
    ]
  }

  function logout() {
    localStorage.removeItem(TOKEN_KEY)
    resetAuthedState()
    showToast('已安全退出登录', 'info')
  }

  setUnauthorizedHandler(() => {
    resetAuthedState()
    showToast('登录状态已过期，请重新登录', 'warning')
  })

  async function hydrateUser() {
    try {
      const me = await unwrap<RecruiterUser>(http.get('/users/me'))
      if (me?.role && me.role !== 'RECRUITER' && me.role !== 'ADMIN') {
        localStorage.removeItem(TOKEN_KEY)
        resetAuthedState()
        showToast(`当前账号角色为 ${me.role}，请使用企业 HR 账号登录招聘端`, 'error')
        return
      }
      // 若企业入驻审核通过后数据库已绑定 companyId，刷新 JWT 使网关透传最新 X-Company-Id
      if (me.role === 'RECRUITER' && me.companyId) {
        try {
          const refreshed = await unwrap<any>(http.post('/auth/refresh'))
          if (refreshed?.token) {
            localStorage.setItem(TOKEN_KEY, refreshed.token)
            if (refreshed.user) currentUser.value = refreshed.user
            else currentUser.value = me
          } else {
            currentUser.value = me
          }
        } catch {
          currentUser.value = me
        }
      } else {
        currentUser.value = me
      }
      await loadCompanyInfo()
    } catch {
      if (!currentUser.value) {
        resetAuthedState()
      }
    }
  }

  async function loadCompanyInfo() {
    if (!currentUser.value) return
    if (currentUser.value.companyId) {
      try {
        companyProfile.value = await unwrap<CompanyProfile>(http.get(`/companies/${currentUser.value.companyId}`))
      } catch {
        // ignore
      }
    }
    try {
      const mine = await unwrap<CompanyProfile[]>(http.get('/companies/mine'))
      mySubmittedCompanies.value = Array.isArray(mine) ? mine : []
      if (!companyProfile.value && mySubmittedCompanies.value.length) {
        companyProfile.value = mySubmittedCompanies.value[0]
      }
    } catch {
      try {
        const all = await unwrap<CompanyProfile[]>(http.get('/companies'))
        if (Array.isArray(all)) {
          mySubmittedCompanies.value = all.filter((c) => c.ownerUserId === currentUser.value?.id)
          if (!companyProfile.value && mySubmittedCompanies.value.length) {
            companyProfile.value = mySubmittedCompanies.value[0]
          }
        }
      } catch {
        // ignore
      }
    }
  }

  async function login(username: string, password: string): Promise<boolean> {
    try {
      const res = await unwrap<any>(http.post('/auth/login', { username: username.trim(), password }))
      if (res.user?.role && res.user.role !== 'RECRUITER' && res.user.role !== 'ADMIN') {
        showToast(`当前账号角色为 ${res.user.role}，请使用企业 HR 账号登录招聘端`, 'error')
        return false
      }
      localStorage.setItem(TOKEN_KEY, res.token)
      currentUser.value = res.user
      loggedIn.value = true
      showToast(`欢迎回来，${res.user.realName || res.user.username}`, 'success')
      await hydrateUser()
      await loadDashboard(true, true)
      return true
    } catch (e: any) {
      showToast(`登录失败：${e.message}`, 'error')
      return false
    }
  }

  async function register(payload: {
    username: string
    password: string
    realName: string
    email?: string
    phone?: string
  }): Promise<boolean> {
    try {
      const res = await unwrap<any>(
        http.post('/auth/register', {
          username: payload.username.trim(),
          password: payload.password,
          realName: payload.realName.trim(),
          role: 'RECRUITER',
          email: payload.email?.trim() || undefined,
          phone: payload.phone?.trim() || undefined
        })
      )
      localStorage.setItem(TOKEN_KEY, res.token)
      currentUser.value = res.user
      loggedIn.value = true
      showToast('HR 账号注册成功，请提交企业入驻资质', 'success')
      setMenu('company')
      await loadCompanyInfo()
      return true
    } catch (e: any) {
      showToast(`注册失败：${e.message}`, 'error')
      return false
    }
  }

  async function loadDashboard(silent = false, skipCompanyLoad = false): Promise<boolean> {
    if (!loggedIn.value) return false
    refreshing.value = true
    try {
      if (!skipCompanyLoad) {
        await hydrateUser()
        if (!loggedIn.value) return false
      }

      const [fairsRes, myRegsRes] = await Promise.allSettled([
        unwrap<JobFair[]>(http.get('/jobfairs/public')),
        unwrap<JobFairRegistration[]>(http.get('/jobfairs/my-registrations'))
      ])
      if (fairsRes.status === 'fulfilled') jobfairs.value = Array.isArray(fairsRes.value) ? fairsRes.value : []
      if (myRegsRes.status === 'fulfilled') {
        myFairRegistrations.value = Array.isArray(myRegsRes.value) ? myRegsRes.value : []
      }

      if (currentUser.value?.role === 'RECRUITER' && !currentUser.value?.companyId) {
        if (!silent) showToast('当前账号尚未绑定企业，请先在「企业管理」提交入驻申请或等待管理员审核通过', 'warning')
        setMenu('company')
        return true
      }

      const cid = currentUser.value?.companyId || 1
      const owner = currentUser.value?.id
      const data = await unwrap<any>(http.get('/bff/recruiter/dashboard', { params: { companyId: cid } }))
      if (!owner || owner !== currentUser.value?.id) return false
      if (data.partial) showToast('部分招聘数据暂未加载，请稍后刷新', 'warning')
      jobs.value = Array.isArray(data.jobs) ? data.jobs : []
      applications.value = Array.isArray(data.applications) ? data.applications : []
      interviews.value = Array.isArray(data.interviews) ? data.interviews : []
      offers.value = Array.isArray(data.offers) ? data.offers : []
      notifications.value = Array.isArray(data.notifications) ? data.notifications : []
      funnel.value = data.funnel?.totals ? { ...emptyFunnel(), ...data.funnel.totals } : emptyFunnel()
      funnelDaily.value = Array.isArray(data.funnel?.daily) ? data.funnel.daily : []

      syncChatThreadsFromApplications()

      const now = new Date()
      const pad = (n: number) => String(n).padStart(2, '0')
      lastRefreshedAt.value = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
      return true
    } catch (e: any) {
      if (!silent) showToast(`拉取工作台数据失败：${e.message}`, 'error')
      return false
    } finally {
      refreshing.value = false
    }
  }

  function syncChatThreadsFromApplications() {
    const validAppIds = new Set(applications.value.map((a) => a.id))
    chatThreads.value = chatThreads.value.filter((t) => validAppIds.has(t.applicationId))
    for (const app of applications.value) {
      if (!chatThreads.value.some((t) => t.applicationId === app.id)) {
        const ts = app.createdAt ? formatDateTime(app.createdAt, true) : formatNowTime()
        chatThreads.value.push({
          id: `hr-chat-${app.id}`,
          applicationId: app.id,
          candidateId: app.candidateId,
          candidateName: app.candidateName,
          jobId: app.jobId,
          jobTitle: app.jobTitle,
          unread: app.status === 'SUBMITTED' || app.status === 'SCREENED' ? 1 : 0,
          updatedAt: ts,
          messages: [
            {
              id: `sys-${app.id}`,
              sender: 'system',
              content: `候选人 ${app.candidateName} 投递了「${app.jobTitle}」`,
              time: ts
            },
            {
              id: `cand-${app.id}`,
              sender: 'candidate',
              content: `您好，我非常关注贵司的「${app.jobTitle}」岗位，已附上在线简历，期待进一步交流。`,
              time: ts
            }
          ]
        })
      }
    }
    if (!chatThreads.value.some((t) => t.id === activeThreadId.value)) {
      activeThreadId.value = chatThreads.value[0]?.id || ''
    }
    writeStorage(HR_CHATS_KEY, chatThreads.value)
  }

  function openChatForApplication(app: JobApplication) {
    let thread = chatThreads.value.find((t) => t.applicationId === app.id)
    if (!thread) {
      thread = {
        id: `hr-chat-${app.id}`,
        applicationId: app.id,
        candidateId: app.candidateId,
        candidateName: app.candidateName,
        jobId: app.jobId,
        jobTitle: app.jobTitle,
        unread: 0,
        updatedAt: formatNowTime(),
        messages: [
          {
            id: `sys-${app.id}`,
            sender: 'system',
            content: `已建立与 ${app.candidateName}（${app.jobTitle}）的沟通会话`,
            time: formatNowTime()
          }
        ]
      }
      chatThreads.value.unshift(thread)
      writeStorage(HR_CHATS_KEY, chatThreads.value)
    }
    activeThreadId.value = thread.id
    thread.unread = 0
    writeStorage(HR_CHATS_KEY, chatThreads.value)
    setMenu('messages')
  }

  function markThreadRead(threadId: string) {
    activeThreadId.value = threadId
    const thread = chatThreads.value.find((t) => t.id === threadId)
    if (thread && thread.unread !== 0) {
      thread.unread = 0
      writeStorage(HR_CHATS_KEY, chatThreads.value)
    }
  }

  function toggleThreadPin(threadId: string) {
    const thread = chatThreads.value.find((t) => t.id === threadId)
    if (!thread) return
    thread.pinned = !thread.pinned
    writeStorage(HR_CHATS_KEY, chatThreads.value)
  }

  function appendHrChatMessage(threadId: string, msg: Omit<HrChatThread['messages'][number], 'id' | 'time'>) {
    const thread = chatThreads.value.find((t) => t.id === threadId)
    if (!thread) return
    const now = formatNowTime()
    thread.messages.push({
      id: `m-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      time: now,
      ...msg
    })
    thread.updatedAt = now
    writeStorage(HR_CHATS_KEY, chatThreads.value)
  }

  function toggleTalentPool(appId: number) {
    if (savedTalentAppIds.value.includes(appId)) {
      savedTalentAppIds.value = savedTalentAppIds.value.filter((x) => x !== appId)
      showToast('已移出收藏人才库', 'info')
    } else {
      savedTalentAppIds.value = [appId, ...savedTalentAppIds.value]
      showToast('已加入企业高潜人才库', 'success')
    }
    writeStorage(TALENT_POOL_KEY, savedTalentAppIds.value)
  }

  function saveHrNote(appId: number, note: string) {
    hrNotesMap.value = { ...hrNotesMap.value, [appId]: note }
    writeStorage(HR_NOTES_KEY, hrNotesMap.value)
    showToast('候选人评价已保存', 'success')
  }

  function saveJobDraft(draft: Omit<JobDraft, 'draftId' | 'updatedAt'> & { draftId?: string }) {
    const draftId = draft.draftId || `draft-${Date.now()}`
    const item: JobDraft = {
      ...draft,
      draftId,
      updatedAt: formatNowTime()
    }
    const idx = jobDrafts.value.findIndex((d) => d.draftId === draftId)
    if (idx >= 0) jobDrafts.value.splice(idx, 1, item)
    else jobDrafts.value.unshift(item)
    writeStorage(JOB_DRAFTS_KEY, jobDrafts.value)
    showToast(`职位草稿「${item.title || '未命名职位'}」已保存`, 'success')
    return item
  }

  function deleteJobDraft(draftId: string) {
    jobDrafts.value = jobDrafts.value.filter((d) => d.draftId !== draftId)
    writeStorage(JOB_DRAFTS_KEY, jobDrafts.value)
    showToast('已删除职位草稿', 'info')
  }

  // Application State Machine Helpers
  async function transitionApplication(app: JobApplication, targetStatus: string, remark: string) {
    const updated = await unwrap<JobApplication>(
      http.post(`/applications/${app.id}/transition`, { targetStatus, remark })
    )
    updateLocalApplication(updated)
    return updated
  }

  async function inviteAiInterview(app: JobApplication): Promise<InterviewSession> {
    if (app.status === 'SUBMITTED' || app.status === 'MATCHING') {
      await transitionApplication(app, 'SCREENED', 'HR 通过初筛并直接发起 AI 面试')
    }
    let session = interviewByAppId.value[app.id]
    if (!session) {
      session = await unwrap<InterviewSession>(
        http.post('/interviews', {
          applicationId: app.id,
          jobId: app.jobId,
          jobTitle: app.jobTitle,
          companyId: currentUser.value?.companyId || 1,
          candidateId: app.candidateId,
          candidateName: app.candidateName,
          maxRounds: 4
        })
      )
      interviews.value.unshift(session)
    }
    const latest = applications.value.find((a) => a.id === app.id) || app
    if (latest.status === 'SCREENED') {
      await transitionApplication(latest, 'INTERVIEW_INVITED', 'HR 发起 AI 技术面试邀约')
    }
    showToast(`已向 ${app.candidateName} 发出 AI 面试邀约（会话 #${session.id}）`, 'success')
    return session
  }

  async function sendOffer(app: JobApplication, salaryMonthlyK: number, monthsPerYear: number) {
    let offer = offerByAppId.value[app.id]
    if (!offer) {
      const matchedInterview = interviewByAppId.value[app.id]
      offer = await unwrap<JobOffer>(
        http.post('/offers', {
          applicationId: app.id,
          interviewId: matchedInterview?.id ?? null,
          jobId: app.jobId,
          jobTitle: app.jobTitle,
          companyId: currentUser.value?.companyId || 1,
          companyName: companyName.value,
          candidateId: app.candidateId,
          candidateName: app.candidateName,
          salaryMonthlyK,
          monthsPerYear
        })
      )
      offers.value.unshift(offer)
    }
    await transitionApplication(
      app,
      'OFFER_SENT',
      `HR 已发放正式 Offer（${offer.salaryMonthlyK}K × ${offer.monthsPerYear}薪）`
    )
    showToast(`已向 ${app.candidateName} 发放 ${offer.salaryMonthlyK}K × ${offer.monthsPerYear}薪 Offer`, 'success')
    return offer
  }

  async function submitCompanyOnboarding(payload: {
    name: string
    shortName?: string
    industry: string
    scale: string
    city: string
    address?: string
    website?: string
    licenseNo: string
    description?: string
  }): Promise<CompanyProfile> {
    const saved = await unwrap<CompanyProfile>(http.post('/companies', payload))
    mySubmittedCompanies.value = [saved, ...mySubmittedCompanies.value]
    if (!companyProfile.value) companyProfile.value = saved
    showToast(`企业「${saved.name}」入驻申请已提交，等待平台风控审核`, 'success')
    return saved
  }

  async function toggleJobStatus(job: JobPosting, status: 'OPEN' | 'CLOSED') {
    const updated = await unwrap<JobPosting>(http.post(`/jobs/${job.id}/status`, { status }))
    const idx = jobs.value.findIndex((j) => j.id === job.id)
    if (idx >= 0) jobs.value.splice(idx, 1, updated)
    showToast(`职位「${job.title}」已${status === 'OPEN' ? '重新上架' : '下线关闭'}`, 'success')
    return updated
  }

  async function updateCompanyProfile(
    id: number,
    payload: {
      shortName?: string
      industry: string
      scale: string
      city: string
      address?: string
      website?: string
      description?: string
    }
  ): Promise<CompanyProfile> {
    const saved = await unwrap<CompanyProfile>(http.put(`/companies/${id}`, payload))
    companyProfile.value = saved
    const idx = mySubmittedCompanies.value.findIndex((c) => c.id === saved.id)
    if (idx >= 0) mySubmittedCompanies.value.splice(idx, 1, saved)
    showToast('企业主体资料已更新', 'success')
    return saved
  }

  function openResumeScreenForApp(appId: number) {
    selectedScreenAppId.value = appId
    setMenu('resume-screen')
  }

  async function fetchCandidateResume(resumeId: number): Promise<CandidateResume> {
    if (resumeCache[resumeId]) return resumeCache[resumeId]
    const data = await unwrap<CandidateResume>(http.get(`/resumes/${resumeId}`))
    resumeCache[resumeId] = data
    return data
  }

  async function fetchApplicationLogs(appId: number): Promise<ApplicationEventLog[]> {
    const list = await unwrap<ApplicationEventLog[]>(http.get(`/applications/${appId}/logs`))
    return Array.isArray(list) ? list : []
  }

  function updateLocalApplication(updated: JobApplication) {
    const idx = applications.value.findIndex((a) => a.id === updated.id)
    if (idx >= 0) applications.value.splice(idx, 1, updated)
  }

  async function registerCompanyForFair(fair: JobFair) {
    const reg = await unwrap<JobFairRegistration>(
      http.post(`/jobfairs/${fair.id}/register`, {
        participantType: 'COMPANY',
        participantId: currentUser.value?.companyId || companyProfile.value?.id || 1,
        participantName: companyName.value
      })
    )
    if (!myFairRegistrations.value.some((r) => r.fairId === fair.id)) {
      myFairRegistrations.value.push(reg)
    }
    showToast(
      reg.reviewStatus === 'PENDING' ? '参展申请已提交，等待平台审核'
        : reg.reviewStatus === 'REJECTED' ? '该参展申请已被驳回' : `参展报名成功！展位号 ${reg.boothNo || '待分配'}`,
      reg.reviewStatus === 'REJECTED' ? 'warning' : 'success'
    )
    return reg
  }

  async function markNotificationRead(item: NotificationMessage) {
    if (item.isRead) return
    try {
      const updated = await unwrap<NotificationMessage>(http.post(`/notifications/${item.id}/read`))
      item.isRead = updated.isRead ?? 1
    } catch {
      showToast('标记已读失败，请稍后重试', 'warning')
    }
  }

  async function markAllNotificationsRead() {
    const unread = notifications.value.filter((n) => !n.isRead)
    if (!unread.length) return
    try {
      await unwrap(http.post('/notifications/read-all'))
    } catch {
      showToast('批量标记失败，请稍后重试', 'warning')
      return
    }
    unread.forEach((n) => (n.isRead = 1))
    showToast('已将全部通知标为已读', 'success')
  }

  const currentMenuDef = computed(
    () => ALL_MENU_ITEMS.find((m) => m.key === activeMenu.value) || ALL_MENU_ITEMS[0]
  )
  const companyName = computed(() => companyProfile.value?.name || '星云智创科技有限公司')
  const needsOnboarding = computed(
    () => Boolean(currentUser.value && currentUser.value.role === 'RECRUITER' && !currentUser.value.companyId)
  )
  const unreadNotifCount = computed(() => notifications.value.filter((n) => !n.isRead).length)
  const unreadChatCount = computed(() => chatThreads.value.reduce((acc, t) => acc + (t.unread || 0), 0))
  const pendingScreenCount = computed(
    () => applications.value.filter((a) => ['SUBMITTED', 'MATCHING', 'SCREENED'].includes(a.status)).length
  )
  const pendingOfferCount = computed(
    () => applications.value.filter((a) => a.status === 'EVALUATED').length
  )

  const interviewByAppId = computed<Record<number, InterviewSession>>(() => {
    const map: Record<number, InterviewSession> = {}
    for (const it of interviews.value) {
      if (it.status !== 'CANCELLED' && !map[it.applicationId]) map[it.applicationId] = it
    }
    return map
  })

  const offerByAppId = computed<Record<number, JobOffer>>(() => {
    const map: Record<number, JobOffer> = {}
    for (const ofItem of offers.value) {
      if (!map[ofItem.applicationId]) map[ofItem.applicationId] = ofItem
    }
    return map
  })

  const myFairRegMap = computed<Record<number, JobFairRegistration>>(() => {
    const map: Record<number, JobFairRegistration> = {}
    for (const r of myFairRegistrations.value) map[r.fairId] = r
    return map
  })

  return {
    activeMenu,
    currentMenuDef,
    loggedIn,
    currentUser,
    companyProfile,
    companyName,
    mySubmittedCompanies,
    needsOnboarding,
    refreshing,
    lastRefreshedAt,
    mobileSidebarOpen,
    sidebarCollapsed,
    jobs,
    jobDrafts,
    editingDraft,
    editingJob,
    selectedScreenAppId,
    applications,
    interviews,
    offers,
    notifications,
    funnel,
    funnelDaily,
    jobfairs,
    myFairRegistrations,
    myFairRegMap,
    resumeCache,
    savedTalentAppIds,
    hrNotesMap,
    chatThreads,
    activeThreadId,
    copilotMessages,
    toasts,
    unreadNotifCount,
    unreadChatCount,
    pendingScreenCount,
    pendingOfferCount,
    interviewByAppId,
    offerByAppId,
    setMenu,
    showToast,
    hydrateUser,
    loadCompanyInfo,
    login,
    register,
    logout,
    loadDashboard,
    openChatForApplication,
    markThreadRead,
    toggleThreadPin,
    appendHrChatMessage,
    toggleTalentPool,
    saveHrNote,
    saveJobDraft,
    deleteJobDraft,
    transitionApplication,
    inviteAiInterview,
    sendOffer,
    submitCompanyOnboarding,
    updateCompanyProfile,
    openResumeScreenForApp,
    toggleJobStatus,
    fetchCandidateResume,
    fetchApplicationLogs,
    updateLocalApplication,
    registerCompanyForFair,
    markNotificationRead,
    markAllNotificationsRead
  }
}
