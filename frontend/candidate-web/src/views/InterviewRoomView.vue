<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { http, parseJsonArray, parseJsonList, parseJsonObject, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import ScoreRing from '../components/ScoreRing.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { InterviewMessage, InterviewReport, InterviewSession } from '../types'
import {
  formatScore,
  getInterviewStageIndex,
  getInterviewStageLabel,
  getInterviewStatusMeta,
  getRecommendationMeta,
  INTERVIEW_STAGE_STEPS,
  sanitizeAiSummary
} from '../utils/format'

const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const store = useCandidateStore()

const chatBoxRef = ref<HTMLElement | null>(null)
const answerInput = ref('')
const submitting = ref(false)

// Local reactive state synced with either formal session or practice session
const currentRound = ref(0)
const maxRounds = ref(4)
const currentStage = ref('OPENING')
const completed = ref(false)
const messages = ref<InterviewMessage[]>([])
const report = ref<InterviewReport | null>(null)
const lastIsFollowUp = ref(false)

function bindSession(session: InterviewSession | null) {
  answerInput.value = ''
  lastIsFollowUp.value = false
  if (!session) {
    currentRound.value = 0
    maxRounds.value = 4
    currentStage.value = 'OPENING'
    completed.value = false
    messages.value = []
    report.value = null
    return
  }
  currentRound.value = session.currentRound ?? 0
  maxRounds.value = session.maxRounds ?? 4
  currentStage.value = session.currentStage || 'OPENING'
  completed.value = session.status === 'COMPLETED' || session.status === 'CANCELLED'
  messages.value = parseJsonList<InterviewMessage>(session.messagesJson)
  lastIsFollowUp.value = Boolean(messages.value[messages.value.length - 1]?.isFollowUp)
  report.value = parseJsonObject<InterviewReport>(session.evaluationReportJson)
}

watch(
  () => [store.activeInterview.value, store.practiceMode.value] as const,
  ([session, isPractice]) => {
    if (isPractice) {
      bindSession(null)
    } else {
      bindSession(session)
    }
  },
  { immediate: true }
)

async function scrollToBottom() {
  await nextTick()
  if (chatBoxRef.value) {
    chatBoxRef.value.scrollTo({ top: chatBoxRef.value.scrollHeight, behavior: 'smooth' })
  }
}

watch(
  () => messages.value.length,
  () => {
    scrollToBottom()
  }
)

const stageIndex = computed(() => getInterviewStageIndex(currentStage.value, completed.value))
const answerLength = computed(() => answerInput.value.trim().length)

const reportDimensions = computed(() => {
  if (!report.value) return []
  return [
    { label: '技术深度', value: Math.round(report.value.technicalDepth || 0) },
    { label: '架构设计', value: Math.round(report.value.architectureDesign || 0) },
    { label: '沟通表达', value: Math.round(report.value.communication || 0) },
    { label: '问题解决', value: Math.round(report.value.problemSolving || 0) }
  ]
})

function switchToSession(session: InterviewSession) {
  store.practiceMode.value = false
  store.activeInterviewId.value = session.id
  bindSession(session)
}

function enterPracticeMode() {
  store.practiceMode.value = true
  bindSession(null)
  store.showToast('已进入 AI 模拟面试练习模式', 'info')
}

async function resolveJobSkills(jobId?: number): Promise<string[]> {
  if (jobId) {
    const hit =
      store.allPublicJobs.value.find((j) => j.id === jobId) ||
      store.searchResults.value.find((item) => item.job.id === jobId)?.job
    if (hit?.skillsJson) {
      const parsed = parseJsonArray(hit.skillsJson)
      if (parsed.length) return parsed
    }
    try {
      const job = await unwrap<any>(http.get(`/jobs/${jobId}`, { params: { noView: true } }))
      const parsed = parseJsonArray(job?.skillsJson)
      if (parsed.length) return parsed
    } catch {
      // fallback to resume skills
    }
  }
  const resumeSkills = parseJsonArray(store.activeResume.value?.skillsJson)
  return resumeSkills.length ? resumeSkills : ['Python', 'LangGraph', 'FastAPI', 'Kafka', 'Redis']
}

async function submitTurn(isStart = false) {
  if (submitting.value || completed.value) return
  if (!store.loggedIn.value) {
    store.openAuthModal('login')
    return
  }
  if (!isStart && !answerInput.value.trim()) {
    store.showToast('请先输入你的回答内容', 'warning')
    return
  }
  submitting.value = true
  try {
    const active = store.activeInterview.value
    if (active && !store.practiceMode.value) {
      const currentApp = store.applications.value.find((a) => a.id === active.applicationId)
      if (currentApp?.status === 'INTERVIEW_INVITED') {
        const synced = await store.syncApplicationStatus(active.applicationId, 'AI_INTERVIEWING', '候选人进入 AI 面试房间')
        if (!synced) {
          store.showToast('投递状态已变化，请刷新后再进入面试', 'warning')
          return
        }
      }
      const jobSkills = await resolveJobSkills(active.jobId)
      const res = await unwrap<any>(
        http.post(`/interviews/${active.id}/turn`, {
          answer: isStart ? null : answerInput.value.trim(),
          jobSkills,
          resumeSummary: store.activeResume.value?.rawText || ''
        })
      )
      answerInput.value = ''
      if (res.engine && res.engine !== 'llm') store.showToast('本轮使用规则评估', 'warning')
      if (res.session) {
        const idx = store.interviews.value.findIndex((it) => it.id === res.session.id)
        if (idx >= 0) store.interviews.value.splice(idx, 1, res.session)
        bindSession(res.session)
      }
      if (res.session?.status === 'COMPLETED' || res.turn?.isCompleted) {
        const synced = await store.syncApplicationStatus(active.applicationId, 'EVALUATED', 'AI 面试完成并生成评估报告')
        if (!synced) store.showToast('报告已生成，投递进度尚未同步，请刷新确认', 'warning')
        const recLabel = getRecommendationMeta(res.session?.recommendation || res.turn?.report?.recommendation).label
        store.showToast(
          `AI 面试完成！综合得分 ${Math.round(res.session?.overallScore ?? res.turn?.report?.overallScore ?? 0)} 分（${recLabel}）`,
          'success'
        )
      }
      await scrollToBottom()
      return
    }

    // Practice mode: 锁定 practiceMode 避免后台 loadWorkspace 回调覆写正在进行的练习对话
    if (!store.practiceMode.value) {
      store.practiceMode.value = true
    }
    const skills = parseJsonArray(store.activeResume.value?.skillsJson)
    const submittedText = answerInput.value.trim()
    const res = await unwrap<any>(
      http.post('/ai/interview/turn', {
        interviewId: 0,
        jobTitle: store.activeResume.value?.targetRole || 'AI应用与智能体开发工程师',
        jobSkills: skills.length ? skills : ['Python', 'LangGraph', 'FastAPI', 'Kafka', 'Redis'],
        candidateName: store.activeResume.value?.fullName || store.user.value?.realName || '候选人',
        resumeSummary: store.activeResume.value?.rawText || '',
        currentStage: currentStage.value,
        currentRound: isStart ? 0 : currentRound.value,
        maxRounds: maxRounds.value,
        history: messages.value,
        candidateAnswer: isStart ? null : submittedText
      })
    )
    const turn = res.data || res
    if (res.engine !== 'llm') store.showToast('本轮使用规则评估', 'warning')
    lastIsFollowUp.value = Boolean(turn.isFollowUp)
    if (!isStart && submittedText) {
      messages.value.push({
        role: 'candidate',
        stage: currentStage.value,
        content: submittedText,
        score: turn.answerScore,
        feedback: turn.answerFeedback || null
      })
      answerInput.value = ''
    }
    if (!turn.isCompleted && turn.question) {
      messages.value.push({
        role: 'interviewer',
        stage: turn.nextStage,
        content: turn.question
      })
    }
    currentStage.value = turn.nextStage
    currentRound.value = turn.nextRound
    completed.value = Boolean(turn.isCompleted)
    if (turn.report) {
      report.value = turn.report
      store.showToast(
        `模拟面试完成！综合得分 ${Math.round(turn.report.overallScore)} 分`,
        'success'
      )
    }
    await scrollToBottom()
  } catch (e: any) {
    store.showToast(`AI 面试交互失败：${e.message}`, 'error')
  } finally {
    submitting.value = false
  }
}

function handleTextareaKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key === 'Enter' && !submitting.value) {
    e.preventDefault()
    submitTurn(false)
  }
}
</script>

<template>
  <div>
    <div class="page-header" :class="{ 'embedded-head': props.embedded }">
      <div>
        <component :is="props.embedded ? 'h2' : 'h1'" :class="props.embedded ? 'section-title' : 'page-title'">
          AI 智能面试室
        </component>
        <p :class="props.embedded ? 'section-subtitle' : 'page-subtitle'">
          多阶段技术深挖与动态追问，面试结束后即时生成结构化能力评估报告。
        </p>
      </div>
      <div class="page-actions">
        <button
          v-if="store.loggedIn.value"
          type="button"
          class="btn"
          :class="{ 'btn-soft': store.practiceMode.value || !store.activeInterview.value }"
          @click="enterPracticeMode"
          :disabled="submitting"
        >
          <Icon name="sparkles" :size="15" />
          <span>模拟面试练习</span>
        </button>
      </div>
    </div>

    <div v-if="!store.loggedIn.value" class="card empty-state">
      <Icon name="mic" :size="34" />
      <div class="empty-state-title">登录后进入 AI 面试房间</div>
      <p class="empty-state-desc">可参与企业发起的正式 AI 面试，也可随时开启不限次数的模拟练习。</p>
      <button type="button" class="btn btn-primary" style="margin-top: 14px;" @click="store.openAuthModal('login')">
        立即登录 / 注册
      </button>
    </div>

    <div v-else class="interview-layout">
      <!-- Session Switcher Sidebar -->
      <aside class="card session-sidebar">
        <div class="sidebar-head">
          <span class="section-title" style="font-size: 14.5px;">我的面试邀约</span>
          <span class="text-xs text-muted">{{ store.interviews.value.length }} 场</span>
        </div>

        <div class="session-list">
          <div v-if="!store.interviews.value.length" class="text-xs text-muted" style="padding: 14px 12px;">
            暂无正式面试邀约，可在右侧直接开始 AI 模拟练习。
          </div>
          <button
            v-for="it in store.interviews.value"
            :key="it.id"
            type="button"
            class="session-item"
            :disabled="submitting"
            :class="{ active: !store.practiceMode.value && store.activeInterview.value?.id === it.id }"
            @click="switchToSession(it)"
          >
            <div class="session-title">{{ it.jobTitle }}</div>
            <div class="session-meta">
              <span class="status-pill" :class="getInterviewStatusMeta(it.status).tone" style="padding: 1px 7px; font-size: 11.5px;">
                <span class="status-dot" />
                <span>{{ getInterviewStatusMeta(it.status).label }}</span>
              </span>
              <span class="text-xs text-muted td-num">
                {{ it.overallScore != null ? `${formatScore(it.overallScore)}分` : `第 ${it.currentRound}/${it.maxRounds} 轮` }}
              </span>
            </div>
          </button>
        </div>
      </aside>

      <!-- Main Interview Room -->
      <div class="room-main">
        <div class="card card-padded">
          <div class="room-head">
            <div>
              <div class="room-title">
                {{
                  store.activeInterview.value && !store.practiceMode.value
                    ? `正式面试 · ${store.activeInterview.value.jobTitle}`
                    : `AI 模拟练习 · ${store.activeResume.value?.targetRole || '综合技术岗位'}`
                }}
              </div>
              <div class="text-xs text-muted" style="margin-top: 2px;">
                当前阶段：{{ getInterviewStageLabel(currentStage) }} · 进度 {{ currentRound }} / {{ maxRounds }} 轮
              </div>
            </div>
            <span v-if="lastIsFollowUp && !completed" class="tag tag-warning">触发深度追问</span>
          </div>

          <!-- Stage Stepper -->
          <div class="stepper">
            <div
              v-for="(step, idx) in INTERVIEW_STAGE_STEPS"
              :key="step.key"
              class="step-item"
              :class="{ done: idx < stageIndex || completed, active: idx === stageIndex && !completed }"
            >
              <span class="step-num">{{ idx < stageIndex || completed ? '✓' : idx + 1 }}</span>
              <span class="step-label">{{ step.label }}</span>
            </div>
          </div>

          <!-- Chat History -->
          <div ref="chatBoxRef" class="chat-box">
            <div v-if="!messages.length" class="chat-empty">
              <Icon name="mic" :size="28" style="color: var(--primary);" />
              <div class="empty-state-title">
                {{
                  !store.practiceMode.value && store.activeInterview.value?.status === 'CANCELLED'
                    ? '该面试会话已取消'
                    : '准备就绪，随时开始面试'
                }}
              </div>
              <p class="empty-state-desc">
                {{
                  !store.practiceMode.value && store.activeInterview.value?.status === 'CANCELLED'
                    ? '可切换其他面试邀约或点击右上角进入 AI 模拟面试练习。'
                    : '建议在安静环境下作答，回答尽量结合具体项目背景与技术细节。'
                }}
              </p>
            </div>

            <div
              v-for="(m, idx) in messages"
              :key="idx"
              class="msg-row"
              :class="m.role === 'interviewer' ? 'ai' : 'me'"
            >
              <div class="msg-avatar" :class="m.role === 'interviewer' ? 'ai' : 'me'">
                {{ m.role === 'interviewer' ? 'AI' : '我' }}
              </div>
              <div class="msg-bubble" :class="m.role === 'interviewer' ? 'ai' : 'me'">
                <div class="msg-meta">
                  <span>{{ m.role === 'interviewer' ? 'AI 面试官' : '我的回答' }}</span>
                  <span>·</span>
                  <span>{{ getInterviewStageLabel(m.stage) }}</span>
                  <span v-if="m.score != null" class="msg-score td-num">本轮 {{ formatScore(m.score) }} 分</span>
                </div>
                <div class="msg-content">{{ m.content }}</div>
                <div v-if="m.feedback" class="text-xs" style="margin-top: 6px; opacity: 0.9; padding-top: 5px; border-top: 1px dashed rgba(255,255,255,0.28);">
                  AI 评语：{{ m.feedback }}
                </div>
              </div>
            </div>

            <div v-if="submitting" class="msg-row ai">
              <div class="msg-avatar ai">AI</div>
              <div class="msg-bubble ai">
                <div class="text-xs text-muted">AI 面试官正在评估回答并生成下一题...</div>
              </div>
            </div>
          </div>

          <!-- Action Controls -->
          <div v-if="!messages.length && !completed" class="start-bar">
            <button type="button" class="btn btn-primary" :disabled="submitting" @click="submitTurn(true)">
              <Icon name="mic" :size="15" />
              <span>{{ submitting ? '正在进入面试...' : '开始 AI 面试' }}</span>
            </button>
          </div>

          <div v-else-if="!completed" class="composer">
            <textarea
              v-model="answerInput"
              class="textarea"
              rows="3"
              placeholder="输入你的技术回答...（按 Ctrl + Enter 或 Cmd + Enter 快速提交）"
              :disabled="submitting"
              @keydown="handleTextareaKeydown"
            />
            <div class="composer-foot">
              <span class="text-xs" :class="answerLength > 0 && answerLength < 25 ? 'warn-text' : 'text-muted'">
                当前 {{ answerLength }} 字{{ answerLength > 0 && answerLength < 25 ? '（回答偏短可能触发追问，建议补充细节）' : ' · 快捷键 Ctrl/Cmd + Enter 发送' }}
              </span>
              <button
                type="button"
                class="btn btn-primary btn-sm"
                :disabled="submitting || !answerLength"
                @click="submitTurn(false)"
              >
                <Icon name="send" :size="14" />
                <span>{{ submitting ? '评估中...' : '提交回答' }}</span>
              </button>
            </div>
          </div>

          <div v-else-if="store.practiceMode.value || !store.activeInterview.value" class="start-bar">
            <button type="button" class="btn" @click="enterPracticeMode">重新开始模拟面试</button>
          </div>
        </div>

        <!-- Evaluation Report -->
        <div v-if="report" class="card card-padded report-card">
          <div class="report-top">
            <div class="flex-center" style="gap: 16px;">
              <ScoreRing :score="report.overallScore" :size="88" label="综合得分" />
              <div>
                <div class="flex-center" style="flex-wrap: wrap;">
                  <h3 class="section-title">AI 面试综合评估报告</h3>
                  <span class="status-pill" :class="getRecommendationMeta(report.recommendation).tone">
                    <span class="status-dot" />
                    <span>{{ getRecommendationMeta(report.recommendation).label }}</span>
                  </span>
                </div>
                <p class="report-summary">{{ sanitizeAiSummary(report.summary) }}</p>
              </div>
            </div>
          </div>

          <div class="dim-grid">
            <div v-for="dim in reportDimensions" :key="dim.label" class="dim-item">
              <div class="flex-between text-xs">
                <span class="text-secondary">{{ dim.label }}</span>
                <strong class="td-num">{{ dim.value }} / 100</strong>
              </div>
              <div class="dim-track">
                <div class="dim-fill" :style="{ width: `${Math.min(100, dim.value)}%` }" />
              </div>
            </div>
          </div>

          <div v-if="report.highlights?.length || report.risks?.length" class="report-lists">
            <div v-if="report.highlights?.length" class="report-box ok">
              <div class="report-box-title">表现亮点</div>
              <ul>
                <li v-for="(h, i) in report.highlights" :key="i">{{ h }}</li>
              </ul>
            </div>
            <div v-if="report.risks?.length" class="report-box risk">
              <div class="report-box-title">待提升点</div>
              <ul>
                <li v-for="(r, i) in report.risks" :key="i">{{ r }}</li>
              </ul>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.interview-layout {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.embedded-head {
  margin-bottom: 14px;
}

.session-sidebar {
  overflow: hidden;
}

.sidebar-head {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.session-list {
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.session-item {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
}

.session-item:hover {
  background: var(--bg-subtle);
}

.session-item.active {
  background: var(--primary-soft);
  border-color: var(--primary-border);
}

.session-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-primary);
  margin-bottom: 6px;
}

.session-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.room-main {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.room-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.room-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}

.stepper {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
  margin-bottom: 14px;
}

.step-item {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 10px;
  border-radius: 7px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
  font-size: 12.5px;
  color: var(--text-muted);
}

.step-item.active {
  background: var(--primary-soft);
  border-color: var(--primary-border);
  color: var(--primary-hover);
  font-weight: 600;
}

.step-item.done {
  color: var(--success);
  border-color: var(--success-border);
  background: var(--success-bg);
}

.step-num {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--bg-card);
  border: 1px solid currentColor;
  font-size: 11px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.chat-box {
  height: 380px;
  overflow-y: auto;
  padding: 16px;
  border-radius: 10px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 14px;
}

.chat-empty {
  margin: auto;
  text-align: center;
  padding: 20px;
}

.msg-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  max-width: 88%;
}

.msg-row.me {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.msg-avatar {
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

.msg-avatar.ai {
  background: var(--primary-soft);
  color: var(--primary-hover);
  border: 1px solid var(--primary-border);
}

.msg-avatar.me {
  background: var(--primary);
  color: #FFFFFF;
}

.msg-bubble {
  padding: 10px 14px;
  border-radius: 10px;
  font-size: 13.5px;
  line-height: 1.6;
}

.msg-bubble.ai {
  background: var(--bg-card);
  border: 1px solid var(--border);
  color: var(--text-primary);
}

.msg-bubble.me {
  background: var(--primary);
  color: #FFFFFF;
}

.msg-meta {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  opacity: 0.8;
  margin-bottom: 4px;
}

.msg-score {
  padding: 0 6px;
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.2);
}

.msg-content {
  white-space: pre-wrap;
  word-break: break-word;
}

.start-bar {
  display: flex;
  justify-content: center;
}

.composer-foot {
  margin-top: 8px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
}

.warn-text {
  color: var(--warning);
}

.report-summary {
  margin: 6px 0 0;
  font-size: 13.5px;
  color: var(--text-secondary);
  line-height: 1.6;
}

.dim-grid {
  margin-top: 16px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px 20px;
}

.dim-track {
  height: 8px;
  background: var(--bg-hover);
  border-radius: 999px;
  overflow: hidden;
  margin-top: 5px;
}

.dim-fill {
  height: 100%;
  background: var(--primary);
  border-radius: 999px;
}

.report-lists {
  margin-top: 16px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.report-box {
  padding: 12px 14px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
}

.report-box.ok {
  background: var(--success-bg);
  border-color: var(--success-border);
}

.report-box.risk {
  background: var(--warning-bg);
  border-color: var(--warning-border);
}

.report-box-title {
  font-size: 13px;
  font-weight: 600;
  margin-bottom: 6px;
}

.report-box ul {
  margin: 0;
  padding-left: 18px;
  font-size: 12.5px;
  color: var(--text-secondary);
  line-height: 1.6;
}

@media (max-width: 900px) {
  .interview-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .stepper {
    grid-template-columns: repeat(2, 1fr);
  }
  .dim-grid,
  .report-lists {
    grid-template-columns: 1fr;
  }
  .msg-row {
    max-width: 96%;
  }
}
</style>
