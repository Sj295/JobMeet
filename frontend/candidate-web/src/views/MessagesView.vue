<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import Icon from '../components/Icon.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import { formatDateTime, getApplicationStatusMeta, getNotificationCategoryLabel } from '../utils/format'

const store = useCandidateStore()

const activePanel = ref<'chat' | 'notifications'>('chat')
const searchKw = ref('')
const draftInput = ref('')
const chatBodyRef = ref<HTMLElement | null>(null)

const QUICK_REPLIES = [
  {
    label: '附简历打招呼',
    text: '您好，我对这个岗位很感兴趣，已附上我的在线简历请您查收。'
  },
  {
    label: '询问面试流程',
    text: '您好，请问该岗位目前的面试流程大约有几轮？'
  },
  {
    label: '确认可面试时间',
    text: '您好，我随时可以安排参加 AI 面试或技术复试。'
  }
]

const filteredThreads = computed(() => {
  const kw = searchKw.value.trim().toLowerCase()
  return [...store.chatThreads.value]
    .sort((a, b) => Number(Boolean(b.pinned)) - Number(Boolean(a.pinned)))
    .filter((t) => {
      if (!kw) return true
      return `${t.jobTitle} ${t.companyName} ${t.hrName}`.toLowerCase().includes(kw)
    })
})

const currentThread = computed(
  () => store.chatThreads.value.find((t) => t.id === store.activeThreadId.value) || store.chatThreads.value[0] || null
)

const currentJob = computed(() =>
  currentThread.value
    ? store.allPublicJobs.value.find((j) => j.id === currentThread.value!.jobId) || null
    : null
)

const currentApp = computed(() =>
  currentThread.value
    ? store.appliedJobMap.value[currentThread.value.jobId] || null
    : null
)

async function scrollChat() {
  await nextTick()
  if (chatBodyRef.value) {
    chatBodyRef.value.scrollTo({ top: chatBodyRef.value.scrollHeight, behavior: 'smooth' })
  }
}

async function sendMessage(text?: string) {
  const content = (text ?? draftInput.value).trim()
  if (!content || !currentThread.value) return
  store.appendChatMessage(currentThread.value.id, {
    sender: 'me',
    content
  })
  if (text === undefined) draftInput.value = ''
  await scrollChat()
}

async function sendResumeCard() {
  if (!currentThread.value) return
  const r = store.activeResume.value
  if (!r) {
    store.showToast('请先在个人中心完善在线简历', 'warning')
    store.navigate('profile', 'resume')
    return
  }
  store.appendChatMessage(currentThread.value.id, {
    sender: 'me',
    content: `已发送我的在线简历：${r.fullName} · ${r.targetRole}`,
    cardType: 'resume',
    cardTitle: `${r.fullName} · ${r.targetRole}`,
    cardSubtitle: `${r.city} · ${r.education} · ${r.experienceYears}年经验`
  })
  if (currentJob.value && !currentApp.value) {
    try {
      await store.applyJob(currentJob.value)
    } catch {
      // already applied or handled
    }
  }
  await scrollChat()
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">消息与在线沟通</h1>
        <p class="page-subtitle">与企业招聘负责人实时交流岗位细节，同步查看系统面试与 Offer 通知。</p>
      </div>
      <div class="page-actions">
        <div class="seg">
          <button type="button" class="seg-btn" :class="{ active: activePanel === 'chat' }" @click="activePanel = 'chat'">
            在线沟通 ({{ store.chatThreads.value.length }})
          </button>
          <button type="button" class="seg-btn" :class="{ active: activePanel === 'notifications' }" @click="activePanel = 'notifications'">
            <span>系统通知 ({{ store.notifications.value.length }})</span>
            <span
              v-if="store.notifications.value.filter((n) => !n.isRead).length > 0"
              class="seg-unread td-num"
            >
              {{ store.notifications.value.filter((n) => !n.isRead).length }} 未读
            </span>
          </button>
        </div>
      </div>
    </div>

    <div v-if="!store.loggedIn.value" class="card empty-state">
      <Icon name="message-circle" :size="34" />
      <div class="empty-state-title">登录后查看沟通记录与站内通知</div>
      <p class="empty-state-desc">与招聘经理在线交换简历、确认面试日程并接收最新进展提醒。</p>
      <button type="button" class="btn btn-primary" style="margin-top: 14px;" @click="store.openAuthModal('login')">
        立即登录
      </button>
    </div>

    <!-- 3-Column Online Chat Workbench -->
    <div v-else-if="activePanel === 'chat'" class="msg-grid">
      <!-- Left: Conversations -->
      <aside class="card msg-left">
        <div class="ml-search">
          <div class="input-with-icon">
            <span class="input-icon"><Icon name="search" :size="14" /></span>
            <input v-model="searchKw" class="input" type="text" placeholder="搜索职位或企业" style="height: 34px;" />
          </div>
        </div>

        <div class="ml-list">
          <div v-if="!filteredThreads.length" class="empty-state" style="padding: 36px 12px;">
            <div class="empty-state-title">暂无沟通会话</div>
            <p class="empty-state-desc">在职位卡片点击「立即沟通」即可发起对话。</p>
          </div>
          <button
            v-for="t in filteredThreads"
            :key="t.id"
            type="button"
            class="thread-item"
            :class="{ active: currentThread?.id === t.id }"
            @click="store.markThreadRead(t.id)"
          >
            <div class="flex-between">
              <strong class="th-hr">{{ t.hrName }} · {{ t.companyName }}</strong>
              <span class="text-xs text-muted">{{ t.updatedAt }}</span>
            </div>
            <div class="th-job">{{ t.jobTitle }}</div>
            <div class="th-last">{{ t.messages[t.messages.length - 1]?.content || '开始沟通' }}</div>
          </button>
        </div>
      </aside>

      <!-- Center: Chat Window -->
      <section class="card msg-center">
        <template v-if="currentThread">
          <div class="mc-head">
            <div>
              <div class="mc-title">{{ currentThread.hrName }} · {{ currentThread.companyName }}</div>
              <div class="text-xs text-muted">沟通职位：{{ currentThread.jobTitle }}</div>
            </div>
            <button
              v-if="currentJob"
              type="button"
              class="btn btn-sm"
              @click="store.openJobDetail(currentJob)"
            >
              查看职位详情
            </button>
          </div>

          <div ref="chatBodyRef" class="mc-body">
            <div v-for="m in currentThread.messages" :key="m.id" class="c-msg" :class="m.sender">
              <div v-if="m.sender === 'system'" class="c-sys">{{ m.content }}</div>
              <div v-else class="c-bubble" :class="m.sender">
                <div v-if="m.cardType" class="c-card">
                  <div class="text-xs" style="opacity: 0.85;">{{ m.cardType === 'resume' ? '在线简历卡片' : '职位卡片' }}</div>
                  <div style="font-weight: 600; margin-top: 2px;">{{ m.cardTitle }}</div>
                  <div class="text-xs" style="opacity: 0.85; margin-top: 2px;">{{ m.cardSubtitle }}</div>
                </div>
                <div v-else>{{ m.content }}</div>
                <div class="c-time">{{ m.time }}</div>
              </div>
            </div>
          </div>

          <div class="mc-foot">
            <div class="mc-tools">
              <button type="button" class="tool-chip" @click="sendResumeCard">发送在线简历</button>
              <button
                v-for="(qr, idx) in QUICK_REPLIES"
                :key="idx"
                type="button"
                class="tool-chip"
                :title="qr.text"
                @click="draftInput = qr.text"
              >
                {{ qr.label }}
              </button>
            </div>
            <form class="mc-input-row" @submit.prevent="sendMessage()">
              <input v-model="draftInput" class="input" type="text" placeholder="输入沟通内容，回车发送..." />
              <button type="submit" class="btn btn-primary" :disabled="!draftInput.trim()">发送</button>
            </form>
          </div>
        </template>

        <div v-else class="empty-state" style="margin: auto;">
          <Icon name="message-circle" :size="32" />
          <div class="empty-state-title">选择一个会话开始在线沟通</div>
        </div>
      </section>

      <!-- Right: Job & Application Context -->
      <aside class="card msg-right">
        <div class="mr-head">沟通岗位信息</div>
        <div v-if="currentThread" class="mr-body">
          <div class="mr-title">{{ currentThread.jobTitle }}</div>
          <div class="text-xs text-muted" style="margin-top: 3px;">{{ currentThread.companyName }}</div>
          <div v-if="currentJob" class="mr-sal td-num">{{ currentJob.salaryMin }}-{{ currentJob.salaryMax }}K</div>

          <div class="mr-sec">
            <div class="kv-label">当前投递状态</div>
            <span v-if="currentApp" class="status-pill" :class="getApplicationStatusMeta(currentApp.status).tone">
              <span class="status-dot" />
              <span>{{ getApplicationStatusMeta(currentApp.status).label }}</span>
            </span>
            <span v-else class="text-xs text-muted">尚未正式投递</span>
          </div>

          <div v-if="currentApp && (currentApp.status === 'INTERVIEW_INVITED' || currentApp.status === 'AI_INTERVIEWING')" class="mr-sec">
            <button
              type="button"
              class="btn btn-sm btn-primary"
              style="width: 100%;"
              @click="store.jumpToInterviewByAppId(currentApp.id)"
            >
              进入 AI 面试房间
            </button>
          </div>
        </div>
      </aside>
    </div>

    <!-- System Notifications List -->
    <div v-else class="card">
      <div class="card-header">
        <div>
          <h2 class="section-title">系统站内通知 ({{ store.notifications.value.length }})</h2>
          <p class="section-subtitle">包含简历筛选结果、AI 面试邀约、Offer 发放等重要实时提醒</p>
        </div>
        <button
          v-if="store.notifications.value.some((n) => !n.isRead)"
          type="button"
          class="btn btn-sm"
          @click="store.markAllNotificationsRead()"
        >
          全部标为已读
        </button>
      </div>

      <div v-if="!store.notifications.value.length" class="empty-state">
        <Icon name="bell" :size="30" />
        <div class="empty-state-title">暂无站内通知</div>
      </div>

      <div v-else class="notif-list">
        <div v-for="n in store.notifications.value" :key="n.id" class="n-row" :class="{ unread: !n.isRead }">
          <div style="min-width: 0; flex: 1;">
            <div class="flex-center" style="flex-wrap: wrap;">
              <span class="tag tag-primary">{{ getNotificationCategoryLabel(n.category) }}</span>
              <strong>{{ n.title }}</strong>
              <span class="text-xs text-muted td-num">{{ formatDateTime(n.createdAt, true) }}</span>
            </div>
            <p class="text-sm text-secondary" style="margin: 6px 0 0;">{{ n.content }}</p>
          </div>
          <button v-if="!n.isRead" type="button" class="btn btn-sm" @click="store.markNotificationRead(n)">标为已读</button>
          <span v-else class="text-xs text-muted">已读</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.seg {
  display: inline-flex;
  padding: 3px;
  border-radius: 8px;
  background: var(--bg-hover);
  gap: 3px;
}

.seg-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 14px;
  border: none;
  border-radius: 6px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}

.seg-unread {
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--danger-bg);
  color: var(--danger);
  font-size: 11px;
  font-weight: 600;
}

.seg-btn.active {
  background: #FFFFFF;
  color: var(--primary);
  box-shadow: 0 1px 2px rgba(23, 32, 51, 0.08);
}

.msg-grid {
  display: grid;
  grid-template-columns: 270px minmax(0, 1fr) 260px;
  gap: 16px;
  height: calc(100vh - var(--nav-height) - 135px);
  min-height: 520px;
}

.msg-left, .msg-center, .msg-right {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-height: 0;
}

.ml-search { padding: 12px; border-bottom: 1px solid var(--border-light); }
.ml-list { flex: 1; overflow-y: auto; padding: 6px; display: flex; flex-direction: column; gap: 4px; }

.thread-item {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
}
.thread-item:hover { background: var(--bg-subtle); }
.thread-item.active { background: var(--primary-soft); border-color: var(--primary-border); }
.th-hr { font-size: 13.5px; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.th-job { font-size: 12.5px; color: var(--primary); margin-top: 2px; }
.th-last { font-size: 12px; color: var(--text-muted); margin-top: 4px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }

.mc-head {
  padding: 14px 18px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.mc-title { font-size: 15px; font-weight: 600; }

.mc-body {
  flex: 1;
  overflow-y: auto;
  padding: 16px 18px;
  background: #FAFBFD;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.c-msg { display: flex; }
.c-msg.me { justify-content: flex-end; }
.c-msg.system { justify-content: center; }
.c-sys { font-size: 12px; color: var(--text-muted); background: var(--bg-hover); padding: 3px 12px; border-radius: 999px; }
.c-bubble { max-width: 78%; padding: 10px 14px; border-radius: 10px; font-size: 13.5px; line-height: 1.55; }
.c-bubble.hr { background: #FFFFFF; border: 1px solid var(--border); color: var(--text-primary); }
.c-bubble.me { background: var(--primary); color: #FFFFFF; }
.c-time { font-size: 11px; opacity: 0.65; margin-top: 4px; }
.c-card { padding: 4px 2px; }

.mc-foot { padding: 10px 16px 14px; border-top: 1px solid var(--border); background: #FFFFFF; }
.mc-tools { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.tool-chip {
  padding: 3px 10px;
  border-radius: 999px;
  border: 1px solid var(--border);
  background: var(--bg-subtle);
  font-size: 12px;
  color: var(--text-secondary);
  cursor: pointer;
}
.tool-chip:hover { border-color: var(--primary); color: var(--primary); background: var(--primary-soft); }
.mc-input-row { display: flex; gap: 8px; }

.mr-head { padding: 14px 16px; border-bottom: 1px solid var(--border-light); font-size: 14.5px; font-weight: 600; }
.mr-body { padding: 16px; }
.mr-title { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.mr-sal { margin-top: 6px; font-size: 17px; font-weight: 700; color: var(--salary); }
.mr-sec { margin-top: 16px; padding-top: 14px; border-top: 1px solid var(--border-light); }

.notif-list { display: flex; flex-direction: column; }
.n-row {
  padding: 16px 20px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}
.n-row.unread { background: #F8FBFF; }
.n-row:last-child { border-bottom: none; }

@media (max-width: 1040px) {
  .msg-grid { grid-template-columns: 240px minmax(0, 1fr); }
  .msg-right { display: none; }
}
@media (max-width: 768px) {
  .msg-grid { grid-template-columns: 1fr; height: auto; }
  .msg-left { max-height: 200px; }
  .mc-body { min-height: 320px; }
}
</style>
