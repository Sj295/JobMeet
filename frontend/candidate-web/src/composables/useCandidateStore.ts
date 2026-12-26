import { computed, ref, watch } from 'vue'
import { http, parseJsonArray, parseJsonObject, setUnauthorizedHandler, TOKEN_KEY, unwrap } from '../api'
import type {
  ApplicationEventLog,
  AssistantSession,
  CandidateResume,
  CandidateRoute,
  CandidateUser,
  ChatThread,
  CompanyInfo,
  InterviewSession,
  JobApplication,
  JobFair,
  JobFairRegistration,
  JobMatchPreview,
  JobOffer,
  JobPosting,
  JobSearchItem,
  NotificationMessage,
  ParsedIntent,
  ProfileSection,
  ResumeDiagnosis,
  SkillMatchDimension,
  ToastItem
} from '../types'
import { formatNowTime, getApplicationStatusMeta } from '../utils/format'

const FAVORITES_KEY = 'jobmeet_cand_favorites_v1'
const RECENT_VIEWS_KEY = 'jobmeet_cand_recent_jobs_v1'
const AI_SESSIONS_KEY = 'jobmeet_cand_ai_sessions_v1'
const CHAT_THREADS_KEY = 'jobmeet_cand_chat_threads_v1'

const VALID_ROUTES: CandidateRoute[] = [
  'home',
  'jobs',
  'companies',
  'campus',
  'jobfairs',
  'ai-assistant',
  'messages',
  'profile',
  'job-detail'
]

function readStorage<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(`${key}:${user.value?.id ?? 'guest'}`)
    return raw ? (JSON.parse(raw) as T) : fallback
  } catch {
    return fallback
  }
}

function writeStorage<T>(key: string, val: T) {
  try {
    localStorage.setItem(`${key}:${user.value?.id ?? 'guest'}`, JSON.stringify(val))
  } catch {
    // ignore quota
  }
}

function resolveRouteFromHash(): { route: CandidateRoute; jobId: number | null } {
  const raw = window.location.hash.replace(/^#\/?/, '')
  if (raw.startsWith('job/')) {
    const id = Number(raw.slice(4))
    if (Number.isFinite(id) && id > 0) {
      return { route: 'job-detail', jobId: id }
    }
  }
  const route = raw as CandidateRoute
  return { route: VALID_ROUTES.includes(route) ? route : 'home', jobId: null }
}

const initial = resolveRouteFromHash()

// Navigation & Auth
const activeRoute = ref<CandidateRoute>(initial.route)
const viewingJobId = ref<number | null>(initial.jobId)
const viewingJob = ref<JobPosting | null>(null)
const profileSection = ref<ProfileSection>('applications')

const loggedIn = ref<boolean>(Boolean(localStorage.getItem(TOKEN_KEY)))
const user = ref<CandidateUser | null>(null)
const authModalOpen = ref(false)
const authModalMode = ref<'login' | 'register'>('login')
let pendingAfterAuth: (() => void) | null = null

// Loading flags
const loadingJobs = ref(false)
let searchSequence = 0
const loadingWorkspace = ref(false)
const loadingJobFairs = ref(false)
const loadingCompanies = ref(false)

// Jobs & Search
const searchQuery = ref('')
const searchCity = ref('全国')
const parsedIntent = ref<ParsedIntent | null>(null)
const allPublicJobs = ref<JobPosting[]>([])
const searchResults = ref<JobSearchItem[]>([])
const companies = ref<CompanyInfo[]>([])

// User personal state
const resumes = ref<CandidateResume[]>([])
const selectedResumeId = ref<number | null>(null)
const applications = ref<JobApplication[]>([])
const offers = ref<JobOffer[]>([])
const interviews = ref<InterviewSession[]>([])
const notifications = ref<NotificationMessage[]>([])
const activeInterviewId = ref<number | null>(null)
const practiceMode = ref(false)

// Job fairs
const jobfairs = ref<JobFair[]>([])
const myFairRegistrations = ref<JobFairRegistration[]>([])

// Persisted UX data (favorites, recent views, AI sessions, chat threads)
const favoriteJobIds = ref<number[]>([])
const recentJobIds = ref<number[]>([])
const assistantSessions = ref<AssistantSession[]>([])
const activeAssistantSessionId = ref('')
const pendingAssistantActionId = ref('')
const chatThreads = ref<ChatThread[]>([])
const activeThreadId = ref('')

// 仅在确认身份后恢复该账号的会话，旧版未标明归属的记录不自动导入。
watch(() => user.value?.id, (id) => {
  if (loggedIn.value && !id) return
  favoriteJobIds.value = readStorage(FAVORITES_KEY, [])
  recentJobIds.value = readStorage(RECENT_VIEWS_KEY, [])
  assistantSessions.value = readStorage(AI_SESSIONS_KEY, [])
  activeAssistantSessionId.value = assistantSessions.value[0]?.id || ''
  chatThreads.value = readStorage(CHAT_THREADS_KEY, [])
  activeThreadId.value = chatThreads.value[0]?.id || ''
}, { immediate: true, flush: 'sync' })

// Toasts
const toasts = ref<ToastItem[]>([])
let toastSeq = 1
let hashBound = false

export function useCandidateStore() {
  if (!hashBound && typeof window !== 'undefined') {
    hashBound = true
    window.addEventListener('hashchange', () => {
      const parsed = resolveRouteFromHash()
      activeRoute.value = parsed.route
      if (parsed.jobId) {
        viewingJobId.value = parsed.jobId
        const cached =
          allPublicJobs.value.find((j) => j.id === parsed.jobId) ||
          searchResults.value.find((x) => x.job.id === parsed.jobId)?.job ||
          null
        viewingJob.value = cached
        fetchJobDetail(parsed.jobId, cached || undefined).then((fresh) => {
          if (fresh && viewingJobId.value === parsed.jobId) {
            viewingJob.value = fresh
          }
        })
      }
    })
  }

  function navigate(route: CandidateRoute, section?: ProfileSection) {
    activeRoute.value = route
    if (section) profileSection.value = section
    const nextHash = `#/${route}`
    if (window.location.hash !== nextHash) {
      window.history.pushState(null, '', nextHash)
    }
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }

  async function openJobDetail(job: JobPosting | number) {
    const id = typeof job === 'number' ? job : job.id
    viewingJobId.value = id
    if (typeof job !== 'number') {
      viewingJob.value = job
    } else {
      viewingJob.value = allPublicJobs.value.find((j) => j.id === id) || searchResults.value.find((x) => x.job.id === id)?.job || null
    }
    // Record recent view
    recentJobIds.value = [id, ...recentJobIds.value.filter((x) => x !== id)].slice(0, 8)
    writeStorage(RECENT_VIEWS_KEY, recentJobIds.value)

    activeRoute.value = 'job-detail'
    const nextHash = `#/job/${id}`
    if (window.location.hash !== nextHash) {
      window.history.pushState(null, '', nextHash)
    }
    window.scrollTo({ top: 0, behavior: 'smooth' })

    const fresh = await fetchJobDetail(id, viewingJob.value || undefined)
    if (fresh && viewingJobId.value === id) {
      viewingJob.value = fresh
    }
  }

  function showToast(message: string, type: ToastItem['type'] = 'info') {
    const id = toastSeq++
    toasts.value.push({ id, type, message })
    window.setTimeout(() => {
      toasts.value = toasts.value.filter((t) => t.id !== id)
    }, 3600)
  }

  function openAuthModal(mode: 'login' | 'register' = 'login', onSuccess?: () => void) {
    authModalMode.value = mode
    pendingAfterAuth = onSuccess || null
    authModalOpen.value = true
  }

  function closeAuthModal() {
    authModalOpen.value = false
    pendingAfterAuth = null
  }

  function requireAuth(onAuthed: () => void, tip = '请先登录求职者账号') {
    if (loggedIn.value) {
      onAuthed()
      return
    }
    showToast(tip, 'warning')
    openAuthModal('login', onAuthed)
  }

  function resetAuthedState() {
    loggedIn.value = false
    user.value = null
    resumes.value = []
    selectedResumeId.value = null
    applications.value = []
    offers.value = []
    interviews.value = []
    notifications.value = []
    myFairRegistrations.value = []
    activeInterviewId.value = null
    practiceMode.value = false
    pendingAfterAuth = null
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
      const me = await unwrap<CandidateUser>(http.get('/users/me'))
      if (me?.role && me.role !== 'CANDIDATE') {
        localStorage.removeItem(TOKEN_KEY)
        resetAuthedState()
        showToast(`当前账号角色为 ${me.role}，请使用求职者账号登录应聘端`, 'error')
        return
      }
      user.value = me
    } catch {
      if (!user.value) {
        resetAuthedState()
      }
    }
  }

  async function login(username: string, password: string): Promise<boolean> {
    try {
      const res = await unwrap<any>(http.post('/auth/login', { username: username.trim(), password }))
      if (res.user?.role && res.user.role !== 'CANDIDATE') {
        showToast(`账号角色为 ${res.user.role}，请使用求职者账号登录应聘端`, 'error')
        return false
      }
      localStorage.setItem(TOKEN_KEY, res.token)
      user.value = res.user
      loggedIn.value = true
      authModalOpen.value = false
      showToast(`欢迎回来，${res.user.realName || res.user.username}`, 'success')
      await Promise.all([loadWorkspace(true), loadMyFairRegistrations()])
      const cb = pendingAfterAuth
      pendingAfterAuth = null
      cb?.()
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
          role: 'CANDIDATE',
          email: payload.email?.trim() || undefined,
          phone: payload.phone?.trim() || undefined
        })
      )
      localStorage.setItem(TOKEN_KEY, res.token)
      user.value = res.user
      loggedIn.value = true
      authModalOpen.value = false
      showToast(`注册成功，欢迎加入职遇 JobMeet`, 'success')
      await Promise.all([loadWorkspace(true), loadMyFairRegistrations()])
      const cb = pendingAfterAuth
      pendingAfterAuth = null
      cb?.()
      return true
    } catch (e: any) {
      showToast(`注册失败：${e.message}`, 'error')
      return false
    }
  }

  async function loadPublicJobs(silent = false) {
    const seq = ++searchSequence
    loadingJobs.value = true
    try {
      const jobs = await unwrap<JobPosting[]>(http.get('/jobs/public'))
      const list = Array.isArray(jobs) ? jobs : []
      allPublicJobs.value = list
      if (seq === searchSequence) {
        parsedIntent.value = null
        searchResults.value = list.map((job) => ({ relevanceScore: 100, job }))
      }
      if (viewingJobId.value && !viewingJob.value) {
        const cached = list.find((j) => j.id === viewingJobId.value) || null
        viewingJob.value = cached
        fetchJobDetail(viewingJobId.value, cached || undefined).then((fresh) => {
          if (fresh && viewingJobId.value === fresh.id) {
            viewingJob.value = fresh
          }
        })
      }
    } catch (e: any) {
      if (!silent && seq === searchSequence) showToast(`加载职位失败：${e.message}`, 'error')
    } finally {
      if (seq === searchSequence) loadingJobs.value = false
    }
  }

  async function loadPublicCompanies() {
    loadingCompanies.value = true
    try {
      const list = await unwrap<CompanyInfo[]>(http.get('/companies/public'))
      companies.value = Array.isArray(list) ? list : []
    } catch {
      // Fallback: derive company summaries from loaded public jobs
      const map = new Map<number, CompanyInfo>()
      for (const j of allPublicJobs.value) {
        if (!map.has(j.companyId)) {
          map.set(j.companyId, {
            id: j.companyId,
            name: j.companyName,
            industry: j.category || '互联网 / AI',
            scale: '500-999人',
            city: j.city,
            auditStatus: 'APPROVED',
            description: `${j.companyName}正在招聘 ${j.title} 等优质岗位。`
          })
        }
      }
      companies.value = Array.from(map.values())
    } finally {
      loadingCompanies.value = false
    }
  }

  async function runIntentSearch(query?: string, cityOverride?: string) {
    const cityPrefix = cityOverride !== undefined ? cityOverride : searchCity.value
    const rawQ = (query !== undefined ? query : searchQuery.value).trim()
    if (query !== undefined) searchQuery.value = rawQ

    const effectiveQ =
      cityPrefix && cityPrefix !== '全国' && rawQ && !rawQ.includes(cityPrefix)
        ? `${cityPrefix} ${rawQ}`
        : rawQ || (cityPrefix && cityPrefix !== '全国' ? cityPrefix : '')

    if (!effectiveQ) {
      await loadPublicJobs()
      return
    }
    const seq = ++searchSequence
    loadingJobs.value = true
    try {
      const res = await unwrap<any>(http.get('/jobs/search', { params: { q: effectiveQ } }))
      if (seq !== searchSequence) return
      parsedIntent.value = res.parsedIntent || null
      searchResults.value = Array.isArray(res.items) ? res.items : []
    } catch (e: any) {
      if (seq === searchSequence) showToast(`搜索失败：${e.message}`, 'error')
    } finally {
      if (seq === searchSequence) loadingJobs.value = false
    }
  }

  async function fetchJobDetail(jobId: number, fallback?: JobPosting): Promise<JobPosting | null> {
    try {
      const endpoint = loggedIn.value ? `/jobs/${jobId}` : `/jobs/public/${jobId}`
      const detail = await unwrap<JobPosting>(http.get(endpoint))
      const idx = allPublicJobs.value.findIndex((j) => j.id === jobId)
      if (idx >= 0) allPublicJobs.value.splice(idx, 1, detail)
      const sIdx = searchResults.value.findIndex((x) => x.job.id === jobId)
      if (sIdx >= 0) searchResults.value[sIdx] = { ...searchResults.value[sIdx], job: detail }
      return detail
    } catch {
      return fallback || null
    }
  }

  async function loadWorkspace(silent = false) {
    const owner = user.value?.id
    if (!loggedIn.value || !owner) return
    loadingWorkspace.value = true
    try {
      const ws = await unwrap<any>(http.get('/bff/candidate/workspace'))
      if (owner !== user.value?.id) return
      if (ws.partial) showToast('部分求职数据暂未加载，请稍后刷新', 'warning')
      resumes.value = Array.isArray(ws.resumes) ? ws.resumes : []
      applications.value = Array.isArray(ws.applications) ? ws.applications : []
      offers.value = Array.isArray(ws.offers) ? ws.offers : []
      notifications.value = Array.isArray(ws.notifications) ? ws.notifications : []
      interviews.value = Array.isArray(ws.interviews) ? ws.interviews : []

      if (resumes.value.length) {
        if (!selectedResumeId.value || !resumes.value.some((r) => r.id === selectedResumeId.value)) {
          selectedResumeId.value = resumes.value[0].id
        }
      } else {
        selectedResumeId.value = null
      }

      if (interviews.value.length && !practiceMode.value) {
        if (!activeInterviewId.value || !interviews.value.some((it) => it.id === activeInterviewId.value)) {
          activeInterviewId.value = interviews.value[0].id
        }
      }

      syncChatThreadsWithApplications()
    } catch (e: any) {
      if (!silent) showToast(`加载个人数据失败：${e.message}`, 'error')
    } finally {
      loadingWorkspace.value = false
    }
  }

  async function loadPublicJobFairs() {
    loadingJobFairs.value = true
    try {
      const list = await unwrap<JobFair[]>(http.get('/jobfairs/public'))
      jobfairs.value = Array.isArray(list) ? list : []
    } catch {
      // ignore
    } finally {
      loadingJobFairs.value = false
    }
  }

  async function loadMyFairRegistrations() {
    if (!loggedIn.value) {
      myFairRegistrations.value = []
      return
    }
    try {
      const list = await unwrap<JobFairRegistration[]>(http.get('/jobfairs/my-registrations'))
      myFairRegistrations.value = Array.isArray(list) ? list : []
    } catch {
      // fallback
    }
  }

  function toggleFavorite(jobId: number) {
    if (favoriteJobIds.value.includes(jobId)) {
      favoriteJobIds.value = favoriteJobIds.value.filter((x) => x !== jobId)
      showToast('已取消收藏职位', 'info')
    } else {
      favoriteJobIds.value = [jobId, ...favoriteJobIds.value]
      showToast('已收藏该职位', 'success')
    }
    writeStorage(FAVORITES_KEY, favoriteJobIds.value)
  }

  // Deterministic, explainable match preview derived from candidate resume & job requirements
  function computeJobMatchPreview(job: JobPosting): JobMatchPreview {
    const existingApp = appliedJobMap.value[job.id]
    const jobSkills = parseJsonArray(job.skillsJson)
    const resume = activeResume.value
    const candSkills = resume ? parseJsonArray(resume.skillsJson) : []
    const candText = resume ? `${resume.rawText || ''} ${resume.summary || ''} ${candSkills.join(' ')}`.toLowerCase() : ''

    const matchedSkills: string[] = []
    const missingSkills: string[] = []
    const dimensions: SkillMatchDimension[] = []

    for (const sk of jobSkills) {
      const lower = sk.toLowerCase()
      const exact = candSkills.some((c) => c.toLowerCase() === lower || c.toLowerCase().includes(lower) || lower.includes(c.toLowerCase()))
      const inText = !exact && candText.includes(lower)
      if (exact) {
        matchedSkills.push(sk)
        dimensions.push({ dimension: sk, status: 'high', label: '高度匹配' })
      } else if (inText) {
        matchedSkills.push(sk)
        dimensions.push({ dimension: sk, status: 'medium', label: '具有相关项目经验' })
      } else {
        missingSkills.push(sk)
        dimensions.push({ dimension: sk, status: 'missing', label: resume ? '简历中缺少相关描述' : '登录后自动核验' })
      }
    }

    if (existingApp && existingApp.matchScore != null) {
      const detail = parseJsonObject<any>(existingApp.matchDetailJson)
      const score = Math.round(existingApp.matchScore)
      const reason =
        detail?.strengths?.[0] ||
        (matchedSkills.length ? `你的 ${matchedSkills.slice(0, 2).join(' / ')} 技能符合岗位核心要求` : detail?.summary || '已完成 AI 综合人岗匹配评估')
      const gap = detail?.gaps?.[0] || (missingSkills.length ? `建议补充 ${missingSkills.slice(0, 2).join('、')} 实践描述` : undefined)
      return {
        score,
        reason,
        gap,
        matchedSkills: detail?.matchedSkills?.length ? detail.matchedSkills : matchedSkills,
        missingSkills: detail?.missingSkills?.length ? detail.missingSkills : missingSkills,
        dimensions,
        basisLabel: existingApp.matchEngine === 'llm' ? '大模型投递评估' : '投递匹配评估'
      }
    }

    if (!resume) {
      return {
        score: 0,
        reason: '完善在线简历后，AI 将按技能、城市与年限自动计算匹配度',
        matchedSkills: [],
        missingSkills: jobSkills,
        dimensions,
        basisLabel: '待完善简历'
      }
    }

    const skillRatio = jobSkills.length ? matchedSkills.length / jobSkills.length : 0.7
    const cityBonus = resume.city && job.city && (job.city.includes(resume.city) || resume.city.includes(job.city)) ? 14 : 6
    const eduBonus = resume.education && job.education && resume.education === job.education ? 12 : 9
    const rawScore = Math.round(Math.min(98, Math.max(48, skillRatio * 68 + cityBonus + eduBonus + 4)))

    const reason = matchedSkills.length
      ? `你的 ${matchedSkills.slice(0, 3).join('、')} 经验符合岗位要求`
      : `目标方向与当前岗位（${job.category}）相关性待补充`
    const gap = missingSkills.length ? `缺少 ${missingSkills.slice(0, 2).join('、')} 相关描述` : undefined

    return {
      score: rawScore,
      reason,
      gap,
      matchedSkills,
      missingSkills,
      dimensions,
      basisLabel: '本地简历匹配预估'
    }
  }

  async function saveResume(payload: {
    id?: number | null
    fullName: string
    targetRole: string
    city: string
    experienceYears: number
    education: string
    expectedSalaryMin: number
    expectedSalaryMax: number
    skills: string[]
    rawText: string
  }): Promise<CandidateResume | null> {
    if (!loggedIn.value) {
      openAuthModal('login')
      return null
    }
    const saved = await unwrap<CandidateResume>(
      http.post('/resumes', {
        id: payload.id || undefined,
        fullName: payload.fullName.trim(),
        targetRole: payload.targetRole.trim(),
        city: payload.city.trim(),
        experienceYears: Number(payload.experienceYears) || 0,
        education: payload.education.trim(),
        expectedSalaryMin: Number(payload.expectedSalaryMin) || 15,
        expectedSalaryMax: Number(payload.expectedSalaryMax) || 25,
        skills: payload.skills,
        summary: payload.rawText.slice(0, 240),
        rawText: payload.rawText
      })
    )
    const idx = resumes.value.findIndex((r) => r.id === saved.id)
    if (idx >= 0) {
      resumes.value.splice(idx, 1, saved)
    } else {
      resumes.value.unshift(saved)
    }
    selectedResumeId.value = saved.id
    showToast(`简历「${saved.targetRole}」已保存`, 'success')
    return saved
  }

  async function diagnoseResume(resumeId: number, job?: JobPosting) {
    const context = job ? {
      targetRole: job.title.slice(0, 128),
      jobDescription: [parseJsonArray(job.skillsJson).join('、'), job.requirements, job.description]
        .filter(Boolean).join('\n').slice(0, 4000) || job.title
    } : undefined
    const res = await unwrap<{ engine: string; data: { diagnosis: ResumeDiagnosis } }>(
      http.post(`/resumes/${resumeId}/ai-diagnose`, context)
    )
    const diag = res.data?.diagnosis
    if (!diag) throw new Error('诊断结果为空，请重试')
    const target = resumes.value.find((r) => r.id === resumeId)
    if (target && !job) {
      target.aiDiagnosisScore = diag.score
      target.aiDiagnosisJson = JSON.stringify(diag)
    }
    return { diagnosis: diag, engine: res.engine }
  }

  async function applyJob(job: JobPosting): Promise<JobApplication | null> {
    if (!loggedIn.value) {
      openAuthModal('login')
      return null
    }
    const resume = activeResume.value
    if (!resume) {
      showToast('请先完善并保存一份在线简历后再投递', 'warning')
      navigate('profile', 'resume')
      return null
    }
    const res = await unwrap<JobApplication>(
      http.post('/applications', {
        jobId: job.id,
        jobTitle: job.title,
        companyId: job.companyId || 1,
        recruiterId: job.recruiterId || 1,
        candidateId: user.value?.id,
        candidateName: resume.fullName || user.value?.realName || user.value?.username,
        resumeId: resume.id,
        idempotencyKey: `apply-${user.value?.id}-${job.id}`,
        jobSkills: parseJsonArray(job.skillsJson),
        jobCity: job.city,
        jobExperience: job.experienceYears,
        jobEducation: job.education,
        jobDescription: job.description,
        candidateSkills: parseJsonArray(resume.skillsJson),
        candidateCity: resume.city,
        candidateEducation: resume.education,
        resumeSummary: resume.rawText || resume.summary || '',
        candidateExperienceYears: resume.experienceYears
      })
    )
    const idx = applications.value.findIndex((a) => a.id === res.id)
    if (idx >= 0) applications.value.splice(idx, 1, res)
    else applications.value.unshift(res)

    ensureChatThreadForJob(job, res)
    showToast(
      res.matchScore != null
        ? `投递成功！${res.matchEngine === 'llm' ? '大模型' : '规则'}匹配度 ${Math.round(res.matchScore)} 分`
        : '投递成功，已同步至企业招聘工作台',
      'success'
    )
    return res
  }

  async function syncApplicationStatus(applicationId: number | undefined, targetStatus: string, remark: string): Promise<boolean> {
    if (!applicationId) return true
    try {
      const updated = await unwrap<JobApplication>(
        http.post(`/applications/${applicationId}/transition`, { targetStatus, remark })
      )
      const idx = applications.value.findIndex((a) => a.id === applicationId)
      if (idx >= 0) applications.value.splice(idx, 1, updated)
      return true
    } catch {
      return false
    }
  }

  async function fetchApplicationLogs(applicationId: number): Promise<ApplicationEventLog[]> {
    const list = await unwrap<ApplicationEventLog[]>(http.get(`/applications/${applicationId}/logs`))
    return Array.isArray(list) ? list : []
  }

  async function respondOffer(offer: JobOffer, action: 'ACCEPT' | 'DECLINE') {
    const updated = await unwrap<JobOffer>(http.post(`/offers/${offer.id}/respond`, { action }))
    offer.status = updated.status
    const synced = await syncApplicationStatus(
      offer.applicationId,
      action === 'ACCEPT' ? 'HIRED' : 'REJECTED',
      action === 'ACCEPT' ? '候选人接受 Offer 完成入职结案' : '候选人婉拒 Offer'
    )
    if (!synced) {
      await loadWorkspace(true)
      showToast('已回复 Offer，投递进度尚未同步，请刷新确认', 'warning')
      return
    }
    showToast(
      action === 'ACCEPT' ? '恭喜！已接受 Offer 并完成入职确认' : '已婉拒该 Offer',
      action === 'ACCEPT' ? 'success' : 'info'
    )
  }

  async function registerJobFair(fair: JobFair) {
    if (!loggedIn.value) {
      openAuthModal('login')
      return
    }
    const reg = await unwrap<JobFairRegistration>(
      http.post(`/jobfairs/${fair.id}/register`, {
        participantType: 'CANDIDATE',
        participantId: user.value?.id,
        participantName: activeResume.value?.fullName || user.value?.realName || user.value?.username || '求职者'
      })
    )
    if (!myFairRegistrations.value.some((r) => r.fairId === fair.id)) {
      myFairRegistrations.value.push(reg)
    }
    showToast(`已成功报名「${fair.title}」`, 'success')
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
    showToast('已将全部消息标为已读', 'success')
  }

  // Chat Threads (Messaging Center)
  function syncChatThreadsWithApplications() {
    const validAppJobIds = new Set(applications.value.map((a) => a.jobId))
    const validPublicJobIds = new Set(allPublicJobs.value.map((j) => j.id))
    if (allPublicJobs.value.length > 0) {
      chatThreads.value = chatThreads.value.filter(
        (t) => validAppJobIds.has(t.jobId) || validPublicJobIds.has(t.jobId)
      )
    }
    for (const app of applications.value) {
      const existing = chatThreads.value.find((t) => t.jobId === app.jobId)
      const statusLabel = getApplicationStatusMeta(app.status).label
      if (existing) {
        existing.applicationId = app.id
        existing.statusLabel = statusLabel
      } else {
        const job = allPublicJobs.value.find((j) => j.id === app.jobId)
        chatThreads.value.unshift({
          id: `thread-job-${app.jobId}`,
          jobId: app.jobId,
          jobTitle: app.jobTitle,
          companyName: job?.companyName || '合作企业',
          hrName: '招聘负责人',
          hrTitle: '高级招聘经理',
          applicationId: app.id,
          statusLabel,
          unread: 0,
          updatedAt: formatNowTime(),
          messages: [
            {
              id: `sys-${app.id}`,
              sender: 'system',
              content: `已投递「${app.jobTitle}」，当前状态：${statusLabel}`,
              time: formatNowTime()
            },
            {
              id: `hr-${app.id}`,
              sender: 'hr',
              content: `你好，已收到你投递的「${app.jobTitle}」简历，我们会尽快评估并与你保持沟通。`,
              time: formatNowTime()
            }
          ]
        })
      }
    }
    if (!activeThreadId.value && chatThreads.value.length) {
      activeThreadId.value = chatThreads.value[0].id
    }
    writeStorage(CHAT_THREADS_KEY, chatThreads.value)
  }

  function ensureChatThreadForJob(job: JobPosting, app?: JobApplication) {
    let thread = chatThreads.value.find((t) => t.jobId === job.id)
    if (!thread) {
      const hrSurname = ['李', '张', '王', '陈', '周'][job.id % 5]
      thread = {
        id: `thread-job-${job.id}`,
        jobId: job.id,
        jobTitle: job.title,
        companyName: job.companyName,
        hrName: `${hrSurname}女士`,
        hrTitle: '招聘经理',
        applicationId: app?.id || appliedJobMap.value[job.id]?.id || null,
        statusLabel: app ? getApplicationStatusMeta(app.status).label : '沟通过',
        unread: 0,
        updatedAt: formatNowTime(),
        messages: [
          {
            id: `welcome-${job.id}`,
            sender: 'hr',
            content: `你好！欢迎咨询「${job.title}」（${job.salaryMin}-${job.salaryMax}K），可以直接向我介绍你的核心项目经验或发送在线简历。`,
            time: formatNowTime()
          }
        ]
      }
      chatThreads.value.unshift(thread)
    }
    if (app) {
      thread.applicationId = app.id
      thread.statusLabel = getApplicationStatusMeta(app.status).label
    }
    activeThreadId.value = thread.id
    writeStorage(CHAT_THREADS_KEY, chatThreads.value)
    return thread
  }

  function startChatWithJob(job: JobPosting) {
    requireAuth(() => {
      ensureChatThreadForJob(job)
      navigate('messages')
    }, '请先登录求职者账号后发起沟通')
  }

  function markThreadRead(threadId: string) {
    activeThreadId.value = threadId
    const thread = chatThreads.value.find((t) => t.id === threadId)
    if (thread && thread.unread !== 0) {
      thread.unread = 0
      writeStorage(CHAT_THREADS_KEY, chatThreads.value)
    }
  }

  function appendChatMessage(threadId: string, msg: Omit<ChatThread['messages'][number], 'id' | 'time'>) {
    const thread = chatThreads.value.find((t) => t.id === threadId)
    if (!thread) return
    const now = formatNowTime()
    thread.messages.push({
      id: `m-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      time: now,
      ...msg
    })
    thread.updatedAt = now
    writeStorage(CHAT_THREADS_KEY, chatThreads.value)
  }

  // AI Assistant Session management
  function saveAssistantSessions() {
    writeStorage(AI_SESSIONS_KEY, assistantSessions.value.slice(0, 20))
  }

  function createAssistantSession(
    mode: AssistantSession['mode'] = 'general',
    title = '新的求职咨询',
    targetJobId?: number | null
  ): AssistantSession {
    const session: AssistantSession = {
      id: `ai-${Date.now()}-${Math.random().toString(36).slice(2, 5)}`,
      title,
      mode,
      updatedAt: formatNowTime(),
      targetJobId: targetJobId ?? null,
      interviewRound: 0,
      interviewStage: 'OPENING',
      interviewDone: false,
      messages: []
    }
    assistantSessions.value = [session, ...assistantSessions.value].slice(0, 20)
    activeAssistantSessionId.value = session.id
    saveAssistantSessions()
    return assistantSessions.value[0]
  }

  function openAssistantWithAction(
    mode: 'job-analysis' | 'resume' | 'mock-interview',
    job?: JobPosting
  ) {
    const titleMap = {
      'job-analysis': job ? `岗位分析 · ${job.title}` : 'AI 岗位深度分析',
      resume: job ? `针对 ${job.title} 优化简历` : 'AI 简历诊断优化',
      'mock-interview': job ? `模拟面试 · ${job.title}` : 'AI 模拟面试'
    }
    pendingAssistantActionId.value = createAssistantSession(mode, titleMap[mode], job?.id ?? null).id
    navigate('ai-assistant')
  }

  function jumpToInterviewByAppId(applicationId: number) {
    const match = interviews.value.find((it) => it.applicationId === applicationId && it.status !== 'CANCELLED')
    if (match) {
      practiceMode.value = false
      activeInterviewId.value = match.id
    }
    navigate('profile', 'interviews')
  }

  // Computed properties
  const activeResume = computed<CandidateResume | null>(() => {
    if (!resumes.value.length) return null
    return resumes.value.find((r) => r.id === selectedResumeId.value) || resumes.value[0]
  })

  const resumeCompleteness = computed(() => {
    const r = activeResume.value
    if (!r) return 0
    let pts = 20
    if (r.fullName) pts += 15
    if (r.targetRole) pts += 15
    if (r.city && r.education) pts += 15
    if (parseJsonArray(r.skillsJson).length >= 3) pts += 15
    if ((r.rawText || r.summary || '').trim().length >= 30) pts += 20
    return Math.min(100, pts)
  })

  const appliedJobMap = computed<Record<number, JobApplication>>(() => {
    const map: Record<number, JobApplication> = {}
    for (const app of applications.value) {
      if (!map[app.jobId]) map[app.jobId] = app
    }
    return map
  })

  const registeredFairIdSet = computed<Set<number>>(() => new Set(myFairRegistrations.value.map((r) => r.fairId)))

  const recentViewedJobs = computed<JobPosting[]>(() => {
    const map = new Map(allPublicJobs.value.map((j) => [j.id, j]))
    return recentJobIds.value.map((id) => map.get(id)).filter((j): j is JobPosting => Boolean(j))
  })

  const favoriteJobs = computed<JobPosting[]>(() => {
    const map = new Map(allPublicJobs.value.map((j) => [j.id, j]))
    return favoriteJobIds.value.map((id) => map.get(id)).filter((j): j is JobPosting => Boolean(j))
  })

  const unreadNotifCount = computed(() => {
    if (!loggedIn.value) return 0
    return (
      notifications.value.filter((n) => !n.isRead).length +
      chatThreads.value.reduce((acc, t) => acc + (t.unread || 0), 0)
    )
  })

  const activeInterview = computed<InterviewSession | null>(() => {
    if (practiceMode.value || !activeInterviewId.value) return null
    return interviews.value.find((it) => it.id === activeInterviewId.value) || null
  })

  function parseDiagnosis(resume: CandidateResume | null): ResumeDiagnosis | null {
    if (!resume) return null
    return parseJsonObject<ResumeDiagnosis>(resume.aiDiagnosisJson)
  }

  return {
    activeRoute,
    viewingJobId,
    viewingJob,
    profileSection,
    loggedIn,
    user,
    authModalOpen,
    authModalMode,
    loadingJobs,
    loadingWorkspace,
    loadingJobFairs,
    loadingCompanies,
    searchQuery,
    searchCity,
    parsedIntent,
    allPublicJobs,
    searchResults,
    companies,
    resumes,
    selectedResumeId,
    activeResume,
    resumeCompleteness,
    applications,
    offers,
    interviews,
    activeInterviewId,
    activeInterview,
    practiceMode,
    notifications,
    jobfairs,
    myFairRegistrations,
    registeredFairIdSet,
    favoriteJobIds,
    favoriteJobs,
    recentViewedJobs,
    assistantSessions,
    activeAssistantSessionId,
    pendingAssistantActionId,
    chatThreads,
    activeThreadId,
    toasts,
    appliedJobMap,
    unreadNotifCount,
    navigate,
    openJobDetail,
    showToast,
    openAuthModal,
    closeAuthModal,
    requireAuth,
    hydrateUser,
    login,
    register,
    logout,
    loadPublicJobs,
    loadPublicCompanies,
    runIntentSearch,
    fetchJobDetail,
    loadWorkspace,
    loadPublicJobFairs,
    loadMyFairRegistrations,
    toggleFavorite,
    computeJobMatchPreview,
    saveResume,
    diagnoseResume,
    applyJob,
    syncApplicationStatus,
    fetchApplicationLogs,
    respondOffer,
    registerJobFair,
    markNotificationRead,
    markAllNotificationsRead,
    startChatWithJob,
    markThreadRead,
    appendChatMessage,
    createAssistantSession,
    saveAssistantSessions,
    openAssistantWithAction,
    jumpToInterviewByAppId,
    parseDiagnosis
  }
}
