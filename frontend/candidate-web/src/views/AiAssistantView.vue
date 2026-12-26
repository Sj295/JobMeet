<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { http, parseJsonArray, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { AssistantSession, AssistantSessionMessage, JobPosting } from '../types'
import { formatNowTime, formatScore, getApplicationStatusMeta, getInterviewStageLabel, getRecommendationMeta, sanitizeAiSummary } from '../utils/format'

const store = useCandidateStore()

const sidebarTab = ref<'all' | 'resume' | 'interview' | 'bookmarked'>('all')
const inputText = ref('')
const sending = ref(false)
const applyingJobId = ref<number | null>(null)
const chatScrollRef = ref<HTMLElement | null>(null)

const QUICK_STARTERS = [
  {
    key: 'job-search' as const,
    title: '帮我找工作',
    desc: '根据你的技能经历和期望，直接筛选并推荐可投递岗位。',
    icon: 'search'
  },
  {
    key: 'resume' as const,
    title: '帮我改简历',
    desc: '调用简历诊断智能体，指出表达问题并给出结构化优化建议。',
    icon: 'file-text'
  },
  {
    key: 'job-analysis' as const,
    title: '帮我分析岗位',
    desc: '解析在招 JD 核心要求，逐项对比你当前简历的技能匹配差距。',
    icon: 'briefcase'
  },
  {
    key: 'mock-interview' as const,
    title: '模拟面试',
    desc: '结合目标岗位和简历开启多轮技术追问并输出综合评估报告。',
    icon: 'mic'
  }
]

const currentSession = computed<AssistantSession | null>(
  () => store.assistantSessions.value.find((s) => s.id === store.activeAssistantSessionId.value) || null
)

const filteredSessions = computed(() =>
  store.assistantSessions.value.filter((s) => {
    if (sidebarTab.value === 'resume') return s.mode === 'resume'
    if (sidebarTab.value === 'interview') return s.mode === 'mock-interview'
    if (sidebarTab.value === 'bookmarked') return Boolean(s.bookmarked)
    return true
  })
)

const resumeSkills = computed(() => parseJsonArray(store.activeResume.value?.skillsJson))

function ensureSession(): AssistantSession {
  if (currentSession.value) return currentSession.value
  return store.createAssistantSession('general', '新的求职会话')
}

async function scrollBottom() {
  await nextTick()
  if (chatScrollRef.value) {
    chatScrollRef.value.scrollTo({ top: chatScrollRef.value.scrollHeight, behavior: 'smooth' })
  }
}

function pushMsg(session: AssistantSession, msg: Omit<AssistantSessionMessage, 'id' | 'time'>) {
  session.messages.push({
    id: `m-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
    time: formatNowTime(),
    ...msg
  })
  session.updatedAt = formatNowTime()
  store.saveAssistantSessions()
}

function toggleBookmark(session: AssistantSession) {
  session.bookmarked = !session.bookmarked
  store.saveAssistantSessions()
  store.showToast(session.bookmarked ? '已收藏该分析会话' : '已取消收藏', 'info')
}

async function runQuickStarter(mode: 'job-search' | 'resume' | 'job-analysis' | 'mock-interview', presetJob?: JobPosting) {
  if (sending.value) return
  if (mode !== 'job-search' && !store.loggedIn.value) {
    store.openAuthModal('login', () => runQuickStarter(mode, presetJob))
    return
  }
  const session = currentSession.value && !currentSession.value.messages.length
    ? currentSession.value
    : store.createAssistantSession(mode, QUICK_STARTERS.find((x) => x.key === mode)?.title || 'AI 会话', presetJob?.id)

  session.mode = mode
  if (presetJob) session.targetJobId = presetJob.id

  if (mode === 'job-search') {
    const resume = store.activeResume.value
    const query = resume
      ? `${resume.city || '北京'} ${resume.targetRole || ''} ${parseJsonArray(resume.skillsJson).slice(0, 3).join(' ')}`.trim()
      : '北京 Python AI Agent 25k以上'
    await handleSend(query, 'job-search', session)
    return
  }

  if (mode === 'resume') {
    const resume = store.activeResume.value
    if (!resume) {
      pushMsg(session, {
        role: 'assistant',
        content: '你还没有保存在线简历，请先完善一份基础简历后再运行 AI 诊断优化。',
        suggestedActions: ['前往完善在线简历']
      })
      return
    }
    session.title = presetJob ? `针对 ${presetJob.title} 优化简历` : `简历诊断 · ${resume.targetRole}`
    pushMsg(session, {
      role: 'user',
      content: presetJob
        ? `请结合「${presetJob.title}」的岗位要求，帮我诊断并优化当前简历。`
        : '请帮我分析当前在线简历的内容、亮点与待改进问题。'
    })
    sending.value = true
    await scrollBottom()
    try {
      const { diagnosis, engine } = await store.diagnoseResume(resume.id, presetJob)
      pushMsg(session, {
        role: 'assistant',
        kind: 'resume-diagnosis',
        content: presetJob
          ? `已结合「${presetJob.title}」完成简历诊断。岗位专属建议保存在本次会话中。`
          : '已完成在线简历诊断。你可以根据以下建议修改简历。',
        diagnosis,
        engine,
        suggestedActions: ['前往编辑在线简历', '帮我找匹配职位']
      })
    } catch (e: any) {
      store.showToast(`诊断失败：${e.message}`, 'error')
    } finally {
      sending.value = false
      await scrollBottom()
    }
    return
  }

  if (mode === 'job-analysis') {
    const targetJob =
      presetJob ||
      (session.targetJobId ? store.allPublicJobs.value.find((j) => j.id === session.targetJobId) : null) ||
      store.allPublicJobs.value[0]
    if (!targetJob) {
      store.showToast('当前暂无可分析的在招职位', 'warning')
      return
    }
    session.title = `岗位分析 · ${targetJob.title}`
    session.targetJobId = targetJob.id
    pushMsg(session, {
      role: 'user',
      content: `请帮我深度分析「${targetJob.companyName} · ${targetJob.title}」的岗位要求与我的匹配差距。`
    })
    let match = store.computeJobMatchPreview(targetJob)
    let engineUsed = 'local'
    if (store.loggedIn.value && store.activeResume.value) {
      sending.value = true
      await scrollBottom()
      try {
        const resume = store.activeResume.value
        const jobSkills = parseJsonArray(targetJob.skillsJson)
        const candSkills = parseJsonArray(resume.skillsJson)
        const res = await unwrap<any>(
          http.post('/ai/match/evaluate', {
            jobTitle: targetJob.title,
            jobCity: targetJob.city,
            jobExperience: targetJob.experienceYears,
            jobEducation: targetJob.education,
            jobSkills,
            jobDescription: `${targetJob.description}\n${targetJob.requirements}`.slice(0, 1500),
            candidateName: resume.fullName || store.user.value?.realName || '候选人',
            candidateCity: resume.city,
            candidateExperienceYears: resume.experienceYears,
            candidateEducation: resume.education,
            candidateSkills: candSkills,
            resumeSummary: (resume.rawText || resume.summary || '').slice(0, 1500)
          })
        )
        const evalData = res.data || res
        engineUsed = res.engine || ''
        if (evalData && typeof evalData.overallScore === 'number') {
          const matchedSkills: string[] = Array.isArray(evalData.matchedSkills) ? evalData.matchedSkills : match.matchedSkills
          const missingSkills: string[] = Array.isArray(evalData.missingSkills) ? evalData.missingSkills : match.missingSkills
          match = {
            score: Math.round(evalData.overallScore),
            reason: evalData.strengths?.[0] || evalData.summary || match.reason,
            gap: evalData.gaps?.[0] || match.gap,
            matchedSkills,
            missingSkills,
            dimensions: [
              { dimension: '技能匹配度', status: (evalData.skillScore ?? 0) >= 80 ? 'high' : 'medium', label: `${Math.round(evalData.skillScore ?? 0)} 分` },
              { dimension: '经验契合度', status: (evalData.experienceScore ?? 0) >= 80 ? 'high' : 'medium', label: `${Math.round(evalData.experienceScore ?? 0)} 分` },
              { dimension: '学历匹配度', status: (evalData.educationScore ?? 0) >= 80 ? 'high' : 'medium', label: `${Math.round(evalData.educationScore ?? 0)} 分` },
              ...matchedSkills.slice(0, 3).map((sk) => ({ dimension: sk, status: 'high' as const, label: '已命中' })),
              ...missingSkills.slice(0, 3).map((sk) => ({ dimension: sk, status: 'missing' as const, label: '待补充 / 核验' }))
            ],
            basisLabel: engineUsed === 'llm' ? 'AI 大模型实时深度评估' : 'AI 匹配引擎评估'
          }
        }
      } catch (e: any) {
        store.showToast(`实时评估失败，显示已有匹配信息。 ${e.message}`, 'warning')
      } finally {
        sending.value = false
      }
    }
    pushMsg(session, {
      role: 'assistant',
      kind: 'job-analysis',
      content: `已为你拆解「${targetJob.title}」（${targetJob.salaryMin}-${targetJob.salaryMax}K）的核心能力要求与当前简历匹配情况${match.reason ? `：${match.reason}` : '：'}`,
      analysis: { job: targetJob, match },
      engine: engineUsed || undefined,
      suggestedActions: ['针对该岗位生成模拟面试', '针对该岗位优化简历']
    })
    await scrollBottom()
    return
  }

  if (mode === 'mock-interview') {
    const targetJob =
      presetJob ||
      (session.targetJobId ? store.allPublicJobs.value.find((j) => j.id === session.targetJobId) : null) ||
      store.allPublicJobs.value[0]
    session.title = targetJob ? `模拟面试 · ${targetJob.title}` : 'AI 模拟面试'
    session.targetJobId = targetJob?.id ?? null
    session.interviewRound = 0
    session.interviewStage = 'OPENING'
    session.interviewDone = false
    await executeMockInterviewTurn(session, null)
  }
}

async function executeMockInterviewTurn(session: AssistantSession, answer: string | null) {
  const targetJob = session.targetJobId
    ? store.allPublicJobs.value.find((j) => j.id === session.targetJobId)
    : null
  const jobSkills = targetJob
    ? parseJsonArray(targetJob.skillsJson)
    : resumeSkills.value.length
    ? resumeSkills.value
    : ['Java', 'Python', 'LangGraph', 'Redis']

  const history = session.messages
    .filter((m) => m.kind === 'interview')
    .map((m) => ({
      role: m.role === 'assistant' ? 'interviewer' : 'candidate',
      stage: m.interviewMeta?.stage || session.interviewStage || 'OPENING',
      content: m.content,
      score: m.role === 'user' ? m.interviewMeta?.score ?? null : null
    }))

  const prevStage = session.interviewStage || 'OPENING'
  const prevRound = session.interviewRound || 0
  let pushedUserMsgId: string | null = null
  if (answer) {
    pushMsg(session, {
      role: 'user',
      kind: 'interview',
      content: answer,
      interviewMeta: { stage: prevStage, round: prevRound, maxRounds: 4 }
    })
    pushedUserMsgId = session.messages[session.messages.length - 1]?.id || null
  }
  sending.value = true
  await scrollBottom()
  try {
    const res = await unwrap<any>(
      http.post('/ai/interview/turn', {
        interviewId: 0,
        jobTitle: targetJob?.title || store.activeResume.value?.targetRole || 'AI 应用开发工程师',
        jobSkills,
        candidateName: store.activeResume.value?.fullName || store.user.value?.realName || '候选人',
        resumeSummary: store.activeResume.value?.rawText || '',
        currentStage: prevStage,
        currentRound: prevRound,
        maxRounds: 4,
        history,
        candidateAnswer: answer
      })
    )
    const turn = res.data || res
    if (answer && (turn.answerScore != null || turn.answerFeedback)) {
      const lastUser = [...session.messages].reverse().find((m) => m.role === 'user' && m.kind === 'interview')
      if (lastUser?.interviewMeta) {
        lastUser.interviewMeta.score = turn.answerScore
        lastUser.interviewMeta.feedback = turn.answerFeedback || null
      }
    }
    session.interviewStage = turn.nextStage
    session.interviewRound = turn.nextRound
    session.interviewDone = Boolean(turn.isCompleted)

    pushMsg(session, {
      role: 'assistant',
      kind: 'interview',
      content:
        (!turn.isCompleted && turn.question) ||
        (turn.report
          ? `模拟面试已全部完成！综合得分 ${Math.round(turn.report.overallScore)} 分，以下是评估总结：`
          : '感谢作答！'),
      interviewMeta: {
        stage: turn.nextStage,
        round: turn.nextRound,
        maxRounds: 4,
        score: turn.answerScore,
        feedback: turn.answerFeedback || null,
        report: turn.report || null,
        isFollowUp: Boolean(turn.isFollowUp)
      },
      engine: res.engine || undefined,
      suggestedActions: turn.isCompleted ? ['模拟面试', '帮我改简历'] : undefined
    })
  } catch (e: any) {
    // 失败时撤回刚压入的用户回答，防止重试时历史重复污染
    if (pushedUserMsgId) {
      session.messages = session.messages.filter((m) => m.id !== pushedUserMsgId)
      if (currentSession.value?.id === session.id) inputText.value = answer || ''
      store.saveAssistantSessions()
    }
    store.showToast(`模拟面试调用失败：${e.message}`, 'error')
  } finally {
    sending.value = false
    await scrollBottom()
  }
}

async function handleSend(overrideText?: string, forceMode?: AssistantSession['mode'], targetSession?: AssistantSession) {
  const text = (overrideText ?? inputText.value).trim()
  if (!text || sending.value) return
  const session = targetSession || ensureSession()
  if (overrideText === undefined) inputText.value = ''

  if (session.mode === 'mock-interview' && !session.interviewDone && !forceMode) {
    await executeMockInterviewTurn(session, text)
    return
  }

  if (!session.messages.length && session.title === '新的求职会话') {
    session.title = text.slice(0, 18)
  }
  pushMsg(session, { role: 'user', content: text })
  sending.value = true
  await scrollBottom()

  const looksLikeQuestion = /(怎么|如何|为什么|常考|准备|区别|流程|技巧|建议|需要注意|是什么|\?|？)/i.test(text)
  const shouldSearchJobs =
    forceMode === 'job-search' ||
    /(推荐|查|搜|找|有什么|有哪些).*(职位|岗位|工作|实习)/.test(text) ||
    (!looksLikeQuestion && /\d\s*(?:[k千]元?|万元?|元)\s*(?:以上|以下|以内|封顶|起|\+)/i.test(text))

  try {
    if (shouldSearchJobs) {
      const res = await unwrap<any>(http.get('/jobs/search', { params: { q: text } }))
      const items = Array.isArray(res.items) ? res.items.slice(0, 4) : []
      const intent = res.parsedIntent
      const parts: string[] = []
      if (intent?.city) parts.push(`城市 ${intent.city}`)
      if (intent?.salaryMin) parts.push(`薪资 ≥ ${intent.salaryMin}K`)
      if (intent?.salaryMax) parts.push(`薪资 ≤ ${intent.salaryMax}K`)
      if (intent?.skills?.length) parts.push(`技能 ${intent.skills.join('、')}`)
      pushMsg(session, {
        role: 'assistant',
        kind: items.length ? 'jobs' : 'text',
        content: items.length
          ? `已根据你的要求${parts.length ? `（${parts.join(' · ')}）` : ''}匹配到 ${items.length} 个高相关职位，你可以在下方直接收藏、沟通或一键投递：`
          : '暂未匹配到完全符合条件的在招职位，建议放宽城市或薪资条件后重试。',
        jobs: items,
        engine: intent?.engine,
        suggestedActions: ['放宽条件查看全部职位', '帮我改简历']
      })
    } else if (store.loggedIn.value) {
      const activeRes = store.activeResume.value
      const res = await unwrap<any>(
        http.post('/ai/qa/chat', {
          role: 'CANDIDATE',
          question: text,
          history: session.messages.slice(0, -1).filter(m => !m.kind || m.kind === 'text')
            .slice(-6).map(m => ({ role: m.role, content: m.content.slice(0, 1500) })),
          context: activeRes
            ? {
                targetRole: activeRes.targetRole,
                city: activeRes.city,
                education: activeRes.education,
                experienceYears: activeRes.experienceYears,
                skills: resumeSkills.value.slice(0, 12),
                applicationsCount: store.applications.value.length
              }
            : { applicationsCount: store.applications.value.length }
        })
      )
      const body = res.data || res
      pushMsg(session, {
        role: 'assistant',
        kind: 'text',
        content: body.answer || '已收到你的问题，你可以点击左侧快捷入口体验找工作、改简历或模拟面试。',
        citedSources: body.citedSources || [],
        suggestedActions: body.suggestedActions || [],
        engine: res.engine || undefined
      })
    } else {
      pushMsg(session, {
        role: 'assistant',
        kind: 'text',
        content: '登录后可使用完整 AI 求职问答、简历诊断与模拟面试功能；现在你也可以直接输入求职意向，让我为你搜索推荐在招职位。',
        suggestedActions: ['立即登录', '帮我找工作']
      })
    }
  } catch (e: any) {
    store.showToast(`请求失败：${e.message}`, 'error')
  } finally {
    sending.value = false
    await scrollBottom()
  }
}

async function applyFromChat(job: JobPosting) {
  if (!store.loggedIn.value) {
    store.openAuthModal('login')
    return
  }
  applyingJobId.value = job.id
  try {
    await store.applyJob(job)
  } catch (e: any) {
    store.showToast(`投递失败：${e.message}`, 'error')
  } finally {
    applyingJobId.value = null
  }
}

function handleSuggestedAction(action: string) {
  if (action === '立即登录') {
    store.openAuthModal('login')
    return
  }
  if (action === '查看投递进度' || action === '查看我的面试邀约') {
    store.navigate('profile', action === '查看投递进度' ? 'applications' : 'interviews')
    return
  }
  if (action.includes('编辑在线简历') || action.includes('完善在线简历')) {
    store.navigate('profile', 'resume')
    return
  }
  if (action.includes('放宽条件') || action.includes('全部职位')) {
    store.searchQuery.value = ''
    store.searchCity.value = '全国'
    store.loadPublicJobs()
    store.navigate('jobs')
    return
  }
  if (action.includes('模拟面试')) {
    const job = currentSession.value?.targetJobId
      ? store.allPublicJobs.value.find((j) => j.id === currentSession.value?.targetJobId)
      : undefined
    runQuickStarter('mock-interview', job)
    return
  }
  if (action.includes('改简历') || action.includes('优化简历')) {
    const job = currentSession.value?.targetJobId
      ? store.allPublicJobs.value.find((j) => j.id === currentSession.value?.targetJobId)
      : undefined
    runQuickStarter('resume', job)
    return
  }
  if (action.includes('找匹配职位') || action.includes('帮我找工作')) {
    runQuickStarter('job-search')
    return
  }
  handleSend(action)
}

onMounted(() => {
  // 仅接收本次从职位详情发起的任务。切换或恢复历史会话不重复调用模型。
  const s = currentSession.value
  if (s && s.id === store.pendingAssistantActionId.value && s.mode !== 'general') {
    store.pendingAssistantActionId.value = ''
    const job = store.allPublicJobs.value.find(j => j.id === s.targetJobId)
      ?? (store.viewingJob.value?.id === s.targetJobId ? store.viewingJob.value : undefined)
    runQuickStarter(s.mode, job ?? undefined)
  }
})
</script>

<template>
  <div class="ai-workspace">
    <!-- Left 240px: Session History -->
    <aside class="card ai-sidebar">
      <div class="ai-side-top">
        <button
          type="button"
          class="btn btn-sm btn-primary"
          style="width: 100%;"
          @click="store.createAssistantSession('general', '新的求职会话')"
        >
          <Icon name="plus" :size="14" />
          <span>新建会话</span>
        </button>
      </div>

      <div class="side-filter-tabs">
        <button
          v-for="t in [
            { key: 'all', label: '全部' },
            { key: 'resume', label: '改简历' },
            { key: 'interview', label: '面试' },
            { key: 'bookmarked', label: '收藏' }
          ]"
          :key="t.key"
          type="button"
          class="sf-tab"
          :class="{ active: sidebarTab === t.key }"
          @click="sidebarTab = t.key as any"
        >
          {{ t.label }}
        </button>
      </div>

      <div class="session-list">
        <div v-if="!filteredSessions.length" class="text-xs text-muted" style="padding: 16px 12px; text-align: center;">
          暂无历史会话记录
        </div>
        <button
          v-for="s in filteredSessions"
          :key="s.id"
          type="button"
          class="s-item"
          :class="{ active: store.activeAssistantSessionId.value === s.id }"
          @click="store.activeAssistantSessionId.value = s.id"
        >
          <div class="s-title">{{ s.title }}</div>
          <div class="flex-between text-xs text-muted">
            <span>{{ s.updatedAt }}</span>
            <span v-if="s.bookmarked" style="color: var(--warning);">★</span>
          </div>
        </button>
      </div>
    </aside>

    <!-- Center: Main Chat & Actionable Business Cards -->
    <section class="card ai-chat-panel">
      <div class="chat-head">
        <div>
          <div class="chat-title">{{ currentSession?.title || 'AI 求职助手' }}</div>
          <div class="text-xs text-muted">支持职位推荐直投、简历诊断优化、JD 对比与多轮模拟面试</div>
        </div>
        <button
          v-if="currentSession && currentSession.messages.length"
          type="button"
          class="btn btn-sm"
          @click="toggleBookmark(currentSession)"
        >
          <Icon :name="currentSession.bookmarked ? 'star-filled' : 'star'" :size="14" />
          <span>{{ currentSession.bookmarked ? '已收藏报告' : '收藏会话' }}</span>
        </button>
      </div>

      <div ref="chatScrollRef" class="chat-body">
        <!-- Empty Welcome with 4 Quick Functional Starters -->
        <div v-if="!currentSession || (!currentSession.messages.length && !sending)" class="starter-wrap">
          <h2 class="starter-heading">你好，我是职遇 JobMeet AI 求职助手</h2>
          <p class="starter-sub">选择一个高频求职任务，或直接在下方输入你的求职诉求</p>
          <div class="starter-grid">
            <button
              v-for="item in QUICK_STARTERS"
              :key="item.key"
              type="button"
              class="starter-card"
              @click="runQuickStarter(item.key)"
            >
              <div class="starter-icon">
                <Icon :name="item.icon" :size="18" />
              </div>
              <div class="starter-title">{{ item.title }}</div>
              <div class="starter-desc">{{ item.desc }}</div>
            </button>
          </div>
        </div>

        <!-- Messages Stream -->
        <template v-else>
          <div v-for="m in currentSession.messages" :key="m.id" class="msg-block" :class="m.role">
            <div class="m-avatar" :class="m.role">{{ m.role === 'assistant' ? 'AI' : '我' }}</div>
            <div class="m-content-col">
              <div class="m-bubble" :class="m.role">
                <div v-if="m.interviewMeta" class="iv-meta-line">
                  <span class="tag tag-primary">{{ getInterviewStageLabel(m.interviewMeta.stage) }}</span>
                  <span class="text-xs text-muted td-num">第 {{ m.interviewMeta.round }}/{{ m.interviewMeta.maxRounds }} 轮</span>
                  <span v-if="m.interviewMeta.isFollowUp" class="tag tag-warning">追问</span>
                  <span v-if="m.interviewMeta.score != null" class="tag tag-success td-num">
                    上轮 {{ Math.round(m.interviewMeta.score) }} 分
                  </span>
                </div>

                <div class="m-text">{{ m.content }}</div>
                <div v-if="m.role === 'assistant' && m.interviewMeta?.feedback" class="text-xs text-secondary" style="margin-top: 6px; padding: 6px 8px; border-radius: 6px; background: var(--bg-subtle);">
                  <strong>上轮点评：</strong>{{ m.interviewMeta.feedback }}
                </div>
                <div v-if="m.citedSources?.length" class="text-xs text-muted" style="margin-top: 6px;">
                  参考来源：{{ m.citedSources.join(' · ') }}
                </div>

                <!-- Actionable Embedded Job Cards -->
                <div v-if="m.kind === 'jobs' && m.jobs?.length" class="embed-jobs">
                  <div v-for="item in m.jobs" :key="item.job.id" class="embed-job-card">
                    <div class="flex-between">
                      <strong class="ej-title" @click="store.openJobDetail(item.job)">{{ item.job.title }}</strong>
                      <span class="ej-sal td-num">{{ item.job.salaryMin }}-{{ item.job.salaryMax }}K</span>
                    </div>
                    <div class="text-xs text-muted" style="margin-top: 3px;">
                      {{ item.job.companyName }} · {{ item.job.city }} · {{ item.job.experienceYears }} · {{ item.job.education }}
                    </div>
                    <div class="ej-actions">
                      <button type="button" class="link-btn secondary" @click="store.toggleFavorite(item.job.id)">
                        {{ store.favoriteJobIds.value.includes(item.job.id) ? '★ 已收藏' : '☆ 收藏' }}
                      </button>
                      <button type="button" class="link-btn secondary" @click="store.openJobDetail(item.job)">查看详情</button>
                      <button type="button" class="link-btn" @click="store.startChatWithJob(item.job)">发起沟通</button>
                      <button
                        v-if="!store.appliedJobMap.value[item.job.id]"
                        type="button"
                        class="btn btn-sm btn-primary"
                        style="height: 28px; padding: 0 10px; font-size: 12px;"
                        :disabled="applyingJobId === item.job.id"
                        @click="applyFromChat(item.job)"
                      >
                        {{ applyingJobId === item.job.id ? '投递中' : '确认投递' }}
                      </button>
                      <span v-else class="tag tag-success">已投递</span>
                    </div>
                  </div>
                </div>

                <!-- Embedded Resume Diagnosis Card -->
                <div v-if="m.kind === 'resume-diagnosis' && m.diagnosis" class="embed-card">
                  <div class="flex-between" style="margin-bottom: 8px;">
                    <strong>简历综合评分</strong>
                    <strong class="td-num" style="font-size: 18px; color: var(--primary);">{{ m.diagnosis.score }} / 100</strong>
                  </div>
                  <div class="text-xs" style="color: #15803D; margin-bottom: 6px;">
                    <strong>优势：</strong>{{ m.diagnosis.strengths.join('；') }}
                  </div>
                  <div class="text-xs" style="color: #B45309; margin-bottom: 6px;">
                    <strong>待改进：</strong>{{ m.diagnosis.issues.join('；') }}
                  </div>
                  <div class="text-xs text-secondary">
                    <strong>优化建议：</strong>{{ m.diagnosis.suggestions.join('；') }}
                  </div>
                </div>

                <!-- Embedded Job Analysis Comparison Table -->
                <div v-if="m.kind === 'job-analysis' && m.analysis" class="embed-card">
                  <div class="flex-between" style="margin-bottom: 8px;">
                    <strong>{{ m.analysis.job.title }} · 岗位匹配度</strong>
                    <strong class="td-num" style="color: var(--primary);">
                      {{ !store.loggedIn.value ? '登录后查看' : m.analysis.match.score > 0 ? `${m.analysis.match.score}%` : '待完善简历' }}
                    </strong>
                  </div>
                  <table class="embed-table">
                    <thead>
                      <tr>
                        <th>分析维度</th>
                        <th>匹配情况</th>
                      </tr>
                    </thead>
                    <tbody>
                      <tr v-for="d in m.analysis.match.dimensions" :key="d.dimension">
                        <td>{{ d.dimension }}</td>
                        <td>{{ d.label }}</td>
                      </tr>
                    </tbody>
                  </table>
                </div>

                <!-- Embedded Mock Interview Evaluation Report -->
                <div v-if="m.interviewMeta?.report" class="embed-card">
                  <div class="flex-between" style="margin-bottom: 8px;">
                    <strong>AI 模拟面试评估报告</strong>
                    <span class="status-pill" :class="getRecommendationMeta(m.interviewMeta.report.recommendation).tone">
                      {{ getRecommendationMeta(m.interviewMeta.report.recommendation).label }}
                    </span>
                  </div>
                  <div class="iv-scores text-xs td-num">
                    <span>综合 {{ formatScore(m.interviewMeta.report.overallScore) }}</span>
                    <span>技术深度 {{ formatScore(m.interviewMeta.report.technicalDepth) }}</span>
                    <span>架构设计 {{ formatScore(m.interviewMeta.report.architectureDesign) }}</span>
                    <span>沟通表达 {{ formatScore(m.interviewMeta.report.communication) }}</span>
                  </div>
                  <p class="text-xs text-secondary" style="margin: 8px 0 0;">{{ sanitizeAiSummary(m.interviewMeta.report.summary) }}</p>
                </div>

                <div v-if="m.suggestedActions?.length" class="sugg-row">
                  <button
                    v-for="act in m.suggestedActions"
                    :key="act"
                    type="button"
                    class="sugg-btn"
                    @click="handleSuggestedAction(act)"
                  >
                    {{ act }}
                  </button>
                </div>
              </div>
              <div class="m-time">
                {{ m.time }}
                <span v-if="m.engine"> · {{ m.engine === 'llm' ? '大模型生成' : m.engine === 'local' ? '本地预览' : '规则兜底' }}</span>
              </div>
            </div>
          </div>

          <div v-if="sending" class="msg-block assistant">
            <div class="m-avatar assistant">AI</div>
            <div class="m-bubble assistant text-xs text-muted">AI 助手正在分析并调用招聘智能体...</div>
          </div>
        </template>
      </div>

      <!-- Bottom Multi-purpose Input -->
      <div class="chat-composer">
        <div class="composer-bar">
          <button type="button" class="mini-tool" @click="runQuickStarter('job-search')">帮我找工作</button>
          <button type="button" class="mini-tool" @click="runQuickStarter('resume')">帮我改简历</button>
          <button type="button" class="mini-tool" @click="runQuickStarter('job-analysis')">分析岗位</button>
          <button type="button" class="mini-tool" @click="runQuickStarter('mock-interview')">模拟面试</button>
        </div>
        <div class="composer-input-row">
          <textarea
            v-model="inputText"
            class="textarea composer-textarea"
            rows="2"
            :disabled="sending"
            :placeholder="
              currentSession?.mode === 'mock-interview' && !currentSession.interviewDone
                ? '输入你的面试回答（Ctrl/Cmd + Enter 快速提交）...'
                : '输入求职诉求、职位关键词或简历疑问（Ctrl/Cmd + Enter 发送）...'
            "
            @keydown.ctrl.enter.prevent="handleSend()"
            @keydown.meta.enter.prevent="handleSend()"
          />
          <button
            type="button"
            class="btn btn-primary send-btn"
            :disabled="sending || !inputText.trim()"
            @click="handleSend()"
          >
            <Icon name="send" :size="15" />
            <span>发送</span>
          </button>
        </div>
      </div>
    </section>

    <!-- Right 270px: Job Seeking Context -->
    <aside class="card ai-context">
      <div class="ctx-head">
        <span class="side-title">当前求职上下文</span>
        <button type="button" class="link-btn" style="padding: 2px 4px; font-size: 12px;" @click="store.navigate('profile', 'resume')">
          编辑
        </button>
      </div>

      <div class="ctx-body">
        <div v-if="!store.loggedIn.value" class="text-xs text-muted">
          登录后将自动关联你的在线简历、求职意向、技能标签与投递进度，使 AI 回答更具针对性。
          <button type="button" class="btn btn-sm btn-primary" style="width: 100%; margin-top: 10px;" @click="store.openAuthModal('login')">
            登录同步上下文
          </button>
        </div>

        <template v-else>
          <div class="ctx-sec">
            <div class="ctx-label">当前简历</div>
            <div class="ctx-val">
              {{ store.activeResume.value?.fullName || store.user.value?.realName }} · {{ store.activeResume.value?.education || '本科' }} ·
              {{ store.activeResume.value?.experienceYears ?? 0 }} 年经验
            </div>
          </div>

          <div class="ctx-sec">
            <div class="ctx-label">目标岗位与意向</div>
            <div class="ctx-val">{{ store.activeResume.value?.targetRole || '暂未设置' }}</div>
            <div class="text-xs text-muted" style="margin-top: 2px;">
              {{ store.activeResume.value?.city || '北京' }} ·
              {{ store.activeResume.value?.expectedSalaryMin ?? 15 }}-{{ store.activeResume.value?.expectedSalaryMax ?? 25 }}K
            </div>
          </div>

          <div class="ctx-sec">
            <div class="ctx-label">技能标签</div>
            <div class="ctx-tags">
              <span v-for="sk in resumeSkills" :key="sk" class="tag">{{ sk }}</span>
              <span v-if="!resumeSkills.length" class="text-xs text-muted">未填写技能标签</span>
            </div>
          </div>

          <div class="ctx-sec">
            <div class="ctx-label">当前申请进度 ({{ store.applications.value.length }})</div>
            <div v-if="!store.applications.value.length" class="text-xs text-muted">暂无投递记录</div>
            <div v-else class="ctx-apps">
              <button
                v-for="app in store.applications.value.slice(0, 4)"
                :key="app.id"
                type="button"
                class="ctx-app-item"
                @click="store.navigate('profile', 'applications')"
              >
                <div class="ctx-app-title">{{ app.jobTitle }}</div>
                <span class="text-xs" style="color: var(--primary);">{{ getApplicationStatusMeta(app.status).label }}</span>
              </button>
            </div>
          </div>
        </template>
      </div>
    </aside>
  </div>
</template>

<style scoped>
.ai-workspace {
  display: grid;
  grid-template-columns: 240px minmax(0, 1fr) 270px;
  gap: 16px;
  height: calc(100vh - var(--nav-height) - 54px);
  min-height: 600px;
}

.ai-sidebar,
.ai-chat-panel,
.ai-context {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-height: 0;
}

.ai-side-top {
  padding: 14px;
  border-bottom: 1px solid var(--border-light);
}

.side-filter-tabs {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  padding: 6px 8px;
  gap: 2px;
  border-bottom: 1px solid var(--border-light);
}

.sf-tab {
  height: 28px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
}

.sf-tab.active {
  background: var(--primary-soft);
  color: var(--primary);
  font-weight: 600;
}

.session-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.s-item {
  width: 100%;
  padding: 9px 10px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.s-item:hover { background: var(--bg-subtle); }
.s-item.active { background: var(--primary-soft); border-color: var(--primary-border); }
.s-title { font-size: 13px; font-weight: 500; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; margin-bottom: 3px; }

/* Center Chat */
.chat-head {
  padding: 14px 18px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.chat-title { font-size: 15px; font-weight: 600; color: var(--text-primary); }

.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 20px;
  background: #FAFBFD;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.starter-wrap {
  margin: auto;
  max-width: 640px;
  width: 100%;
  text-align: center;
}

.starter-heading { margin: 0; font-size: 20px; font-weight: 600; color: var(--text-primary); }
.starter-sub { margin: 6px 0 20px; font-size: 13.5px; color: var(--text-muted); }

.starter-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  text-align: left;
}

.starter-card {
  padding: 16px;
  border-radius: 10px;
  border: 1px solid var(--border);
  background: #FFFFFF;
  cursor: pointer;
  transition: border-color 0.14s ease, box-shadow 0.14s ease;
}

.starter-card:hover {
  border-color: var(--primary);
  box-shadow: var(--shadow-card-hover);
}

.starter-icon {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--primary-soft);
  color: var(--primary);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 10px;
}

.starter-title { font-size: 14.5px; font-weight: 600; color: var(--text-primary); }
.starter-desc { margin-top: 4px; font-size: 12.5px; color: var(--text-secondary); line-height: 1.5; }

.msg-block { display: flex; gap: 10px; align-items: flex-start; max-width: 90%; }
.msg-block.user { align-self: flex-end; flex-direction: row-reverse; }

.m-avatar {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  font-size: 11.5px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.m-avatar.assistant { background: var(--primary-soft); color: var(--primary); border: 1px solid var(--primary-border); }
.m-avatar.user { background: var(--primary); color: #FFFFFF; }
.m-content-col { min-width: 0; }

.m-bubble {
  padding: 12px 15px;
  border-radius: 10px;
  font-size: 14px;
  line-height: 1.6;
}

.m-bubble.assistant { background: #FFFFFF; border: 1px solid var(--border); color: var(--text-primary); }
.m-bubble.user { background: var(--primary); color: #FFFFFF; }
.m-text { white-space: pre-wrap; word-break: break-word; }
.m-time { margin-top: 4px; font-size: 11px; color: var(--text-muted); }
.msg-block.user .m-time { text-align: right; }

.iv-meta-line { display: flex; align-items: center; gap: 6px; margin-bottom: 8px; flex-wrap: wrap; }

.embed-jobs { margin-top: 10px; display: flex; flex-direction: column; gap: 8px; }
.embed-job-card {
  padding: 11px 12px;
  border-radius: 8px;
  background: var(--bg-subtle);
  border: 1px solid var(--border);
}

.ej-title { font-size: 14px; cursor: pointer; color: var(--text-primary); }
.ej-title:hover { color: var(--primary); }
.ej-sal { font-size: 13.5px; font-weight: 700; color: var(--salary); }
.ej-actions { margin-top: 8px; display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }

.embed-card {
  margin-top: 10px;
  padding: 12px;
  border-radius: 8px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
}

.embed-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
.embed-table th, .embed-table td { text-align: left; padding: 6px 8px; border-bottom: 1px solid var(--border-light); }
.embed-table th { color: var(--text-muted); font-weight: 500; }

.iv-scores { display: flex; flex-wrap: wrap; gap: 10px; color: var(--primary-hover); font-weight: 600; }

.sugg-row { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px; }
.sugg-btn {
  padding: 4px 10px;
  border-radius: 6px;
  border: 1px solid var(--primary-border);
  background: var(--primary-soft);
  color: var(--primary);
  font-size: 12px;
  cursor: pointer;
}

.chat-composer {
  padding: 10px 14px 14px;
  border-top: 1px solid var(--border);
  background: #FFFFFF;
}

.composer-bar { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.mini-tool {
  padding: 3px 10px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--bg-subtle);
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
}
.mini-tool:hover { border-color: var(--primary); color: var(--primary); background: var(--primary-soft); }

.composer-input-row { display: flex; gap: 8px; align-items: flex-end; }
.composer-textarea { min-height: 56px; max-height: 120px; }
.send-btn { height: 56px; }

/* Right Context Panel */
.ctx-head {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.side-title { font-size: 14.5px; font-weight: 600; color: var(--text-primary); }
.ctx-body { flex: 1; overflow-y: auto; padding: 14px 16px; }
.ctx-sec { margin-bottom: 16px; padding-bottom: 14px; border-bottom: 1px solid var(--border-light); }
.ctx-sec:last-child { border-bottom: none; margin-bottom: 0; }
.ctx-label { font-size: 12px; color: var(--text-muted); margin-bottom: 5px; }
.ctx-val { font-size: 13.5px; font-weight: 500; color: var(--text-primary); }
.ctx-tags { display: flex; flex-wrap: wrap; gap: 5px; }
.ctx-apps { display: flex; flex-direction: column; gap: 6px; }
.ctx-app-item {
  width: 100%;
  padding: 8px 10px;
  border-radius: 7px;
  border: 1px solid var(--border-light);
  background: var(--bg-subtle);
  text-align: left;
  cursor: pointer;
}
.ctx-app-title { font-size: 13px; font-weight: 500; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

@media (max-width: 1120px) {
  .ai-workspace {
    grid-template-columns: 220px minmax(0, 1fr);
  }
  .ai-context { display: none; }
}

@media (max-width: 768px) {
  .ai-workspace {
    grid-template-columns: 1fr;
    height: auto;
    min-height: 0;
  }
  .ai-sidebar { max-height: 200px; }
  .chat-body { min-height: 420px; }
  .starter-grid { grid-template-columns: 1fr; }
}
</style>
