<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import { http, parseJsonObject, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { CandidateResume, MatchDetail } from '../types'
import { formatScore, getApplicationStatusMeta, sanitizeAiSummary } from '../utils/format'

const store = useRecruiterStore()

const searchKw = ref('')
const draft = ref('')
const generatingReply = ref(false)
const quickReplyOpen = ref(false)
const bodyRef = ref<HTMLElement | null>(null)
const currentResume = ref<CandidateResume | null>(null)

const QUICK_REPLIES = [
  {
    label: '邀约 AI 技术初面',
    text: '您好，已收到您的简历，您的项目经验与我们岗位非常匹配，方便近期安排一次在线 AI 技术初面吗？'
  },
  {
    label: '提醒进入 AI 面试',
    text: '您好，我们的 AI 面试已为您发送至应聘端「面试日程」，您可以在方便的时间直接进入完成。'
  },
  {
    label: '同步面试后续进展',
    text: '您好，感谢您的参加！面试评估已完成，我们将在 1-2 个工作日内与您同步后续进展。'
  }
]

function applyQuickReply(text: string) {
  draft.value = draft.value.trim() ? `${draft.value.trim()}\n${text}` : text
  quickReplyOpen.value = false
}

const filteredThreads = computed(() => {
  const kw = searchKw.value.trim().toLowerCase()
  return [...store.chatThreads.value]
    .sort((a, b) => Number(Boolean(b.pinned)) - Number(Boolean(a.pinned)))
    .filter((t) => !kw || `${t.candidateName} ${t.jobTitle}`.toLowerCase().includes(kw))
})

const currentThread = computed(
  () => store.chatThreads.value.find((t) => t.id === store.activeThreadId.value) || store.chatThreads.value[0] || null
)

const currentApp = computed(() =>
  currentThread.value
    ? store.applications.value.find((a) => a.id === currentThread.value!.applicationId) || null
    : null
)

const currentMatch = computed<MatchDetail | null>(() =>
  currentApp.value ? parseJsonObject<MatchDetail>(currentApp.value.matchDetailJson) : null
)

watch(
  () => currentApp.value?.resumeId,
  async (rid) => {
    if (!rid) {
      currentResume.value = null
      return
    }
    try {
      currentResume.value = await store.fetchCandidateResume(rid)
    } catch {
      currentResume.value = null
    }
  },
  { immediate: true }
)

async function scrollBottom() {
  await nextTick()
  if (bodyRef.value) bodyRef.value.scrollTo({ top: bodyRef.value.scrollHeight, behavior: 'smooth' })
}

async function handleSend() {
  const text = draft.value.trim()
  if (!text || !currentThread.value) return
  store.appendHrChatMessage(currentThread.value.id, { sender: 'hr', content: text })
  draft.value = ''
  await scrollBottom()
}

async function handleInviteInChat() {
  if (!currentApp.value || !currentThread.value) return
  try {
    const iv = await store.inviteAiInterview(currentApp.value)
    store.appendHrChatMessage(currentThread.value.id, {
      sender: 'hr',
      content: `已发送 AI 面试邀请卡片（会话 #${iv.id}）`,
      cardType: 'interview',
      cardTitle: `AI 技术面试邀约 · ${currentApp.value.jobTitle}`,
      cardSubtitle: `会话 #${iv.id} · 共 ${iv.maxRounds} 轮`
    })
    await scrollBottom()
  } catch (e: any) {
    store.showToast(`邀请失败：${e.message}`, 'error')
  }
}

async function sendJobCard() {
  if (!currentThread.value) return
  const job = store.jobs.value.find((j) => j.id === currentThread.value!.jobId)
  store.appendHrChatMessage(currentThread.value.id, {
    sender: 'hr',
    content: `向候选人发送职位卡片：${currentThread.value.jobTitle}`,
    cardType: 'job',
    cardTitle: currentThread.value.jobTitle,
    cardSubtitle: job ? `${job.city} · ${job.salaryMin}-${job.salaryMax}K · ${job.education}` : store.companyName.value
  })
  await scrollBottom()
}

// AI-assisted reply fills the input box first for HR confirmation before sending!
async function handleAiDraftReply() {
  if (!currentThread.value || generatingReply.value) return
  const thread = currentThread.value
  const originalDraft = draft.value
  generatingReply.value = true
  try {
    const lastCandMsg = [...currentThread.value.messages].reverse().find((m) => m.sender === 'candidate')?.content || ''
    const res = await unwrap<any>(
      http.post('/ai/qa/chat', {
        role: 'RECRUITER',
        question: `请以专业温和的 HR 语气，草拟一段给应聘「${thread.jobTitle}」的候选人的回复。对方最近消息：${lastCandMsg}`
      })
    )
    const body = res.data || res
    if (currentThread.value?.id !== thread.id || draft.value !== originalDraft) return
    if (res.engine !== 'llm' || !body.answer?.trim()) {
      store.showToast('模型暂时无法生成回复，已保留原草稿', 'warning')
      return
    }
    draft.value = body.answer
    store.showToast('AI 已生成建议回复并填入输入框，请确认后发送', 'info')
  } catch (e: any) {
    store.showToast(`生成回复失败，已保留原草稿。 ${e.message}`, 'warning')
  } finally {
    generatingReply.value = false
  }
}
</script>

<template>
  <div>
    <div class="page-header" style="margin-bottom: 14px;">
      <div>
        <h1 class="page-title">消息中心 · 在线沟通</h1>
        <p class="page-subtitle">三栏式候选人即时沟通工作台，支持发送面试邀约卡片、快捷回复与 AI 辅助草拟回复。</p>
      </div>
    </div>

    <div class="chat-grid">
      <!-- Left: Conversations -->
      <aside class="card c-left">
        <div class="cl-search">
          <div class="input-with-icon" style="width: 100%;">
            <span class="input-icon"><Icon name="search" :size="14" /></span>
            <input v-model="searchKw" class="input" type="text" placeholder="搜索候选人或职位" style="height: 32px;" />
          </div>
        </div>
        <div class="cl-list">
          <div v-if="!filteredThreads.length" class="empty-state" style="padding: 36px 12px;">
            <div class="empty-state-title">暂无候选人会话</div>
          </div>
          <button
            v-for="t in filteredThreads"
            :key="t.id"
            type="button"
            class="th-row"
            :class="{ active: currentThread?.id === t.id }"
            @click="store.markThreadRead(t.id); quickReplyOpen = false"
          >
            <div class="flex-between">
              <div class="flex-center" style="gap: 6px; min-width: 0;">
                <strong class="th-name">{{ t.candidateName }}</strong>
                <span v-if="t.unread > 0" class="th-unread td-num">{{ t.unread }}</span>
              </div>
              <span class="text-xs text-muted td-num" style="flex-shrink: 0;">{{ t.updatedAt }}</span>
            </div>
            <div class="th-job">{{ t.jobTitle }}</div>
            <div class="th-preview">{{ t.messages[t.messages.length - 1]?.content }}</div>
          </button>
        </div>
      </aside>

      <!-- Center: Chat Window -->
      <section class="card c-center">
        <template v-if="currentThread">
          <div class="cc-head">
            <div>
              <strong>{{ currentThread.candidateName }}</strong>
              <span class="text-xs text-muted" style="margin-left: 8px;">应聘：{{ currentThread.jobTitle }}</span>
            </div>
            <button type="button" class="btn btn-sm" @click="store.toggleThreadPin(currentThread.id)">
              {{ currentThread.pinned ? '取消置顶' : '置顶会话' }}
            </button>
          </div>

          <div ref="bodyRef" class="cc-body">
            <div v-for="m in currentThread.messages" :key="m.id" class="msg-line" :class="m.sender">
              <div v-if="m.sender === 'system'" class="sys-pill">{{ m.content }}</div>
              <div v-else class="bubble" :class="m.sender">
                <div v-if="m.cardType" class="msg-card">
                  <div class="text-xs" style="opacity: 0.8;">
                    {{ m.cardType === 'interview' ? 'AI 面试邀请卡片' : '职位卡片' }}
                  </div>
                  <div style="font-weight: 600; margin-top: 2px;">{{ m.cardTitle }}</div>
                  <div class="text-xs" style="opacity: 0.85; margin-top: 2px;">{{ m.cardSubtitle }}</div>
                </div>
                <div v-else>{{ m.content }}</div>
                <div class="msg-time">{{ m.time }}</div>
              </div>
            </div>
          </div>

          <!-- Input Toolbar per spec -->
          <div class="cc-foot">
            <div class="tool-bar">
              <button type="button" class="tool-btn" @click="store.openResumeScreenForApp(currentApp ? currentApp.id : 0)">查看完整简历</button>
              <button
                v-if="currentApp && ['SUBMITTED', 'MATCHING', 'SCREENED'].includes(currentApp.status)"
                type="button"
                class="tool-btn"
                @click="handleInviteInChat"
              >
                邀请 AI 面试
              </button>
              <button type="button" class="tool-btn" @click="sendJobCard">发送职位</button>
              <div class="qr-wrap">
                <button type="button" class="tool-btn" @click="quickReplyOpen = !quickReplyOpen">
                  <span>快捷回复</span>
                  <Icon name="chevron-down" :size="12" />
                </button>
                <div v-if="quickReplyOpen" class="qr-popover">
                  <button
                    v-for="(qr, idx) in QUICK_REPLIES"
                    :key="idx"
                    type="button"
                    class="qr-item"
                    @click="applyQuickReply(qr.text)"
                  >
                    <div class="qr-title">{{ qr.label }}</div>
                    <div class="qr-desc">{{ qr.text }}</div>
                  </button>
                </div>
              </div>
              <button type="button" class="tool-btn ai-tool" :disabled="generatingReply" @click="handleAiDraftReply">
                <Icon name="sparkles" :size="12" />
                <span>{{ generatingReply ? '草拟中...' : 'AI 辅助回复' }}</span>
              </button>
            </div>
            <form class="input-row" @submit.prevent="handleSend">
              <textarea
                v-model="draft"
                class="textarea"
                rows="2"
                style="min-height: 54px;"
                placeholder="输入消息（AI 辅助回复会先填入此处，确认后再发送）..."
                @keydown.ctrl.enter.prevent="handleSend"
                @keydown.meta.enter.prevent="handleSend"
              />
              <button type="submit" class="btn btn-primary" style="height: 54px;" :disabled="!draft.trim()">发送</button>
            </form>
          </div>
        </template>

        <div v-else class="empty-state" style="margin: auto;">
          <Icon name="message-circle" :size="32" />
          <div class="empty-state-title">选择左侧候选人开始在线沟通</div>
        </div>
      </section>

      <!-- Right: Candidate Context Panel -->
      <aside class="card c-right">
        <div class="cr-head">候选人信息</div>
        <div v-if="currentApp" class="cr-body">
          <div style="font-size: 15px; font-weight: 600;">{{ currentApp.candidateName }}</div>
          <div class="text-xs text-muted" style="margin-top: 2px;">{{ currentApp.jobTitle }}</div>

          <div class="cr-sec">
            <div class="kv-label">当前招聘阶段</div>
            <span class="status-pill" :class="getApplicationStatusMeta(currentApp.status).tone">
              <span class="status-dot" />
              <span>{{ getApplicationStatusMeta(currentApp.status).label }}</span>
            </span>
          </div>

          <div class="cr-sec">
            <div class="kv-label">AI 匹配分析</div>
            <div class="td-num" style="font-size: 18px; font-weight: 700; color: var(--primary);">
              {{ currentApp.matchScore != null ? `${formatScore(currentApp.matchScore)} 分` : '-' }}
            </div>
            <p v-if="currentMatch?.summary" class="text-xs text-secondary" style="margin: 6px 0 0; line-height: 1.55;">
              {{ sanitizeAiSummary(currentMatch.summary) }}
            </p>
          </div>

          <div v-if="currentResume" class="cr-sec">
            <div class="kv-label">简历速览</div>
            <div class="text-xs text-secondary" style="line-height: 1.6;">
              {{ currentResume.city }} · {{ currentResume.education }} · {{ currentResume.experienceYears }} 年经验<br />
              期望薪资：{{ currentResume.expectedSalaryMin ?? 15 }}-{{ currentResume.expectedSalaryMax ?? 25 }}K
            </div>
          </div>
        </div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.chat-grid {
  display: grid;
  grid-template-columns: 260px minmax(0, 1fr) 260px;
  gap: 14px;
  height: calc(100vh - var(--topbar-height) - 135px);
  min-height: 520px;
}
.c-left, .c-center, .c-right { display: flex; flex-direction: column; overflow: hidden; min-height: 0; }
.cl-search { padding: 10px; border-bottom: 1px solid var(--border-light); }
.cl-list { flex: 1; overflow-y: auto; padding: 6px; display: flex; flex-direction: column; gap: 4px; }
.th-row {
  width: 100%; padding: 10px; border: 1px solid transparent; border-radius: 7px;
  background: transparent; text-align: left; cursor: pointer;
}
.th-row:hover { background: var(--bg-subtle); }
.th-row.active { background: var(--primary-soft); border-color: var(--primary-border); }
.th-name { font-size: 13.5px; color: var(--text-primary); }
.th-unread {
  min-width: 17px; height: 17px; padding: 0 5px; border-radius: 999px;
  background: var(--danger); color: #FFFFFF; font-size: 10.5px; font-weight: 600;
  display: inline-flex; align-items: center; justify-content: center;
}
.qr-wrap { position: relative; display: inline-block; }
.qr-popover {
  position: absolute; bottom: calc(100% + 6px); left: 0; width: 320px; padding: 6px;
  background: #FFFFFF; border: 1px solid var(--border); border-radius: 8px;
  box-shadow: var(--shadow-popover); z-index: 400; display: flex; flex-direction: column; gap: 4px;
}
.qr-item {
  width: 100%; padding: 8px 10px; border: none; border-radius: 6px;
  background: transparent; text-align: left; cursor: pointer;
}
.qr-item:hover { background: var(--primary-soft); }
.qr-title { font-size: 12.5px; font-weight: 600; color: var(--text-primary); }
.qr-desc { font-size: 11.5px; color: var(--text-muted); margin-top: 2px; line-height: 1.45; }
.th-job { font-size: 12px; color: var(--primary); margin-top: 2px; }
.th-preview { font-size: 12px; color: var(--text-muted); margin-top: 3px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.cc-head { padding: 13px 18px; border-bottom: 1px solid var(--border-light); display: flex; align-items: center; justify-content: space-between; }
.cc-body { flex: 1; overflow-y: auto; padding: 16px; background: #FAFBFD; display: flex; flex-direction: column; gap: 10px; }
.msg-line { display: flex; }
.msg-line.hr { justify-content: flex-end; }
.msg-line.system { justify-content: center; }
.sys-pill { font-size: 12px; color: var(--text-muted); background: var(--bg-hover); padding: 2px 12px; border-radius: 999px; }
.bubble { max-width: 78%; padding: 10px 14px; border-radius: 9px; font-size: 13.5px; line-height: 1.55; }
.bubble.candidate { background: #FFFFFF; border: 1px solid var(--border); color: var(--text-primary); }
.bubble.hr { background: var(--primary); color: #FFFFFF; }
.msg-time { font-size: 11px; opacity: 0.65; margin-top: 4px; }

.cc-foot { padding: 10px 14px 14px; border-top: 1px solid var(--border); background: #FFFFFF; }
.tool-bar { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.tool-btn {
  display: inline-flex; align-items: center; gap: 4px; padding: 3px 10px; border-radius: 6px;
  border: 1px solid var(--border); background: var(--bg-subtle); color: var(--text-secondary);
  font-size: 12px; cursor: pointer;
}
.tool-btn:hover { border-color: var(--primary); color: var(--primary); background: var(--primary-soft); }
.tool-btn.ai-tool { border-color: var(--primary-border); background: var(--primary-soft); color: var(--primary); }
.input-row { display: flex; gap: 8px; align-items: flex-end; }

.cr-head { padding: 13px 16px; border-bottom: 1px solid var(--border-light); font-size: 14px; font-weight: 600; }
.cr-body { padding: 14px 16px; overflow-y: auto; }
.cr-sec { margin-top: 14px; padding-top: 12px; border-top: 1px solid var(--border-light); }

@media (max-width: 1080px) {
  .chat-grid { grid-template-columns: 230px minmax(0, 1fr); }
  .c-right { display: none; }
}
@media (max-width: 768px) {
  .chat-grid { grid-template-columns: 1fr; height: auto; }
}
</style>
