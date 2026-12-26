<script setup lang="ts">
import { nextTick, ref } from 'vue'
import { http, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import { formatNowTime } from '../utils/format'

const store = useRecruiterStore()
const input = ref('')
const sending = ref(false)
const scrollRef = ref<HTMLElement | null>(null)

const PRESETS = [
  'AI 面试评分怎么查看？',
  '如何用 AI 一键生成更合规的 JD？',
  '候选人状态机有哪些流转限制？',
  '如何提升当前职位的投递与初筛转化率？'
]

async function scrollBottom() {
  await nextTick()
  if (scrollRef.value) scrollRef.value.scrollTo({ top: scrollRef.value.scrollHeight, behavior: 'smooth' })
}

async function send(q?: string) {
  const text = (q ?? input.value).trim()
  if (!text || sending.value) return
  const messages = store.copilotMessages.value
  const history = messages.filter(m => m.id !== 'hr-welcome').slice(-6)
    .map(m => ({ role: m.role, content: m.content.slice(0, 1500) }))
  messages.push({
    id: `u-${Date.now()}`,
    role: 'user',
    content: text,
    time: formatNowTime()
  })
  if (q === undefined) input.value = ''
  sending.value = true
  await scrollBottom()
  try {
    const res = await unwrap<any>(
      http.post('/ai/qa/chat', {
        role: 'RECRUITER',
        question: text,
        history,
        context: {
          companyName: store.companyName.value,
          openJobsCount: store.jobs.value.filter((j) => j.status === 'OPEN').length,
          applicationsCount: store.applications.value.length,
          pendingScreenCount: store.pendingScreenCount.value,
          pendingOfferCount: store.pendingOfferCount.value
        }
      })
    )
    const body = res.data || res
    messages.push({
      id: `a-${Date.now()}`,
      role: 'assistant',
      content: body.answer || '暂时没有找到对应说明，建议换个问题试试。',
      engine: res.engine,
      citedSources: body.citedSources || [],
      suggestedActions: body.suggestedActions || [],
      time: formatNowTime()
    })
  } catch (e: any) {
    store.showToast(`智能问答调用失败：${e.message}`, 'error')
  } finally {
    sending.value = false
    await scrollBottom()
  }
}

function clickAction(act: string) {
  if (act.endsWith('？') || act.endsWith('?')) {
    send(act)
    return
  }
  if (act.includes('发布新职位')) {
    store.setMenu('job-publish')
    return
  }
  if (act.includes('评估报告')) {
    store.setMenu('interviews')
    return
  }
  if (act.includes('漏斗数据')) {
    store.setMenu('analytics')
    return
  }
  if (act.includes('候选人管道')) {
    store.setMenu('pipeline')
    return
  }
  send(act)
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">AI 招聘助手</h1>
        <p class="page-subtitle">结合平台业务知识库与智能体能力，实时解答 HR 招聘流程与工具使用疑问。</p>
      </div>
    </div>

    <div class="card copilot-box">
      <div class="preset-bar">
        <span class="text-xs text-muted">常用问题：</span>
        <button v-for="p in PRESETS" :key="p" type="button" class="p-chip" :disabled="sending" @click="send(p)">{{ p }}</button>
      </div>

      <div ref="scrollRef" class="msg-list">
        <div v-for="m in store.copilotMessages.value" :key="m.id" class="m-row" :class="m.role">
          <div class="m-av" :class="m.role">{{ m.role === 'assistant' ? 'AI' : 'HR' }}</div>
          <div class="m-bubble" :class="m.role">
            <div style="white-space: pre-wrap;">{{ m.content }}</div>
            <div v-if="m.citedSources?.length" class="text-xs text-muted" style="margin-top: 6px;">
              参考来源：{{ m.citedSources.join(' · ') }}
            </div>
            <div v-if="m.suggestedActions?.length" class="act-row">
              <button v-for="a in m.suggestedActions" :key="a" type="button" class="act-chip" @click="clickAction(a)">{{ a }}</button>
            </div>
            <div class="m-time">
              {{ m.time }}
              <span v-if="m.engine"> · {{ m.engine === 'llm' ? '大模型生成' : '规则兜底' }}</span>
            </div>
          </div>
        </div>
        <div v-if="sending" class="m-row assistant">
          <div class="m-av assistant">AI</div>
          <div class="m-bubble assistant text-xs text-muted">正在检索招聘知识库...</div>
        </div>
      </div>

      <form class="composer" @submit.prevent="send()">
        <input v-model="input" class="input" type="text" :disabled="sending" placeholder="输入问题，回车发送..." />
        <button type="submit" class="btn btn-primary" :disabled="sending || !input.trim()">
          <Icon name="send" :size="14" />
          <span>{{ sending ? '回复中...' : '发送' }}</span>
        </button>
      </form>
    </div>
  </div>
</template>

<style scoped>
.copilot-box { overflow: hidden; display: flex; flex-direction: column; }
.preset-bar { padding: 12px 16px; border-bottom: 1px solid var(--border-light); background: var(--bg-subtle); display: flex; flex-wrap: wrap; gap: 6px; align-items: center; }
.p-chip { padding: 4px 10px; border-radius: 999px; border: 1px solid var(--border); background: #FFFFFF; font-size: 12px; color: var(--text-secondary); cursor: pointer; }
.p-chip:hover { border-color: var(--primary); color: var(--primary); background: var(--primary-soft); }
.msg-list { height: 430px; overflow-y: auto; padding: 18px; background: #FAFBFD; display: flex; flex-direction: column; gap: 14px; }
.m-row { display: flex; gap: 10px; align-items: flex-start; max-width: 85%; }
.m-row.user { align-self: flex-end; flex-direction: row-reverse; }
.m-av { width: 30px; height: 30px; border-radius: 50%; font-size: 11px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; flex-shrink: 0; }
.m-av.assistant { background: var(--primary-soft); color: var(--primary); }
.m-av.user { background: var(--primary); color: #FFFFFF; }
.m-bubble { padding: 11px 14px; border-radius: 8px; font-size: 13.5px; line-height: 1.6; }
.m-bubble.assistant { background: #FFFFFF; border: 1px solid var(--border); }
.m-bubble.user { background: var(--primary); color: #FFFFFF; }
.act-row { display: flex; flex-wrap: wrap; gap: 6px; margin-top: 8px; }
.act-chip { padding: 3px 9px; border-radius: 5px; border: 1px solid var(--primary-border); background: var(--primary-soft); color: var(--primary); font-size: 12px; cursor: pointer; }
.m-time { margin-top: 5px; font-size: 11px; opacity: 0.65; }
.composer { padding: 12px 16px; border-top: 1px solid var(--border); display: flex; gap: 8px; }
</style>
