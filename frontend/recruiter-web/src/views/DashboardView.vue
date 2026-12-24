<script setup lang="ts">
import { computed } from 'vue'
import Icon from '../components/Icon.vue'
import TrendChart from '../components/TrendChart.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import { formatDateTime, formatScore, getApplicationStatusMeta, getInterviewStatusMeta } from '../utils/format'

const store = useRecruiterStore()

const openJobsCount = computed(() => store.jobs.value.filter((j) => j.status === 'OPEN').length)
const pendingScreenApps = computed(() =>
  store.applications.value.filter((a) => a.status === 'SUBMITTED' || a.status === 'MATCHING' || a.status === 'SCREENED')
)
const activeInterviews = computed(() =>
  store.interviews.value.filter((i) => i.status !== 'CANCELLED').slice(0, 6)
)
const pendingOfferApps = computed(() =>
  store.applications.value.filter((a) => a.status === 'EVALUATED')
)

const trendLabels = computed(() =>
  store.funnelDaily.value.map((d) => (d.metricDate ? d.metricDate.slice(5) : ''))
)
const trendSeries = computed(() => [
  { key: 'apps', label: '收到投递', color: '#2563EB', values: store.funnelDaily.value.map((d) => d.applicationsCount) },
  { key: 'screened', label: '初筛通过', color: '#16A34A', values: store.funnelDaily.value.map((d) => d.screenedCount) },
  { key: 'interviews', label: 'AI 面试', color: '#D97706', values: store.funnelDaily.value.map((d) => d.interviewsCount) }
])

const funnelStages = computed(() => {
  const f = store.funnel.value
  const base = Math.max(1, f.jobViews)
  const items = [
    { label: '职位浏览', val: f.jobViews },
    { label: '收到投递', val: f.applicationsCount },
    { label: '初筛通过', val: f.screenedCount },
    { label: 'AI 面试', val: f.interviewsCount },
    { label: '发放 Offer', val: f.offersCount },
    { label: '确认入职', val: f.hiredCount }
  ]
  return items.map((item, idx) => {
    const prev = idx === 0 ? item.val : items[idx - 1].val
    const rate = idx === 0 ? (item.val > 0 ? '100%' : '0%') : prev > 0 ? `${((item.val / prev) * 100).toFixed(1)}%` : '0%'
    const pct = item.val <= 0 ? 0 : Math.max(4, Math.min(100, Math.round((item.val / base) * 100)))
    return { ...item, rate, pct }
  })
})

const aiSuggestions = computed(() => {
  const tips: { title: string; detail: string; actionLabel: string; target: any }[] = []
  const byJob = new Map<string, { total: number; unhandled: number }>()
  for (const app of store.applications.value) {
    const cur = byJob.get(app.jobTitle) || { total: 0, unhandled: 0 }
    cur.total += 1
    if (app.status === 'SUBMITTED' || app.status === 'MATCHING' || app.status === 'SCREENED') cur.unhandled += 1
    byJob.set(app.jobTitle, cur)
  }
  for (const [title, info] of byJob.entries()) {
    if (info.unhandled > 0) {
      tips.push({
        title: `「${title}」存在待推进候选人`,
        detail: `该岗位累计收到 ${info.total} 份投递，其中 ${info.unhandled} 份尚待初筛或发起 AI 面试，建议优先处理以避免优质人才流失。`,
        actionLabel: '前往筛选',
        target: 'resume-screen'
      })
    }
  }
  if (pendingOfferApps.value.length > 0) {
    tips.push({
      title: `${pendingOfferApps.value.length} 位候选人已完成评估待发 Offer`,
      detail: `候选人 ${pendingOfferApps.value.map((a) => a.candidateName).slice(0, 3).join('、')} 已完成 AI 面试评估，可前往候选人看板核对评估报告并决定是否录用。`,
      actionLabel: '前往看板',
      target: 'pipeline'
    })
  }
  if (!tips.length) {
    tips.push({
      title: '当前招聘流程运转健康',
      detail: `企业在招职位 ${openJobsCount.value} 个，平均人岗匹配分 ${Math.round(store.funnel.value.avgMatchScore || 0)} 分，可报名近期专场招聘会扩大候选人流量。`,
      actionLabel: '查看招聘会',
      target: 'jobfairs'
    })
  }
  return tips.slice(0, 3)
})
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">招聘概览</h1>
        <p class="page-subtitle">{{ store.companyName.value }} · 今日待办、面试安排、转化漏斗与 AI 招聘建议一览。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-sm" @click="store.setMenu('resume-screen')">
          <Icon name="file-text" :size="14" />
          <span>处理待筛简历</span>
        </button>
        <button type="button" class="btn btn-sm btn-primary" @click="store.editingJob.value = null; store.editingDraft.value = null; store.setMenu('job-publish')">
          <Icon name="plus" :size="14" />
          <span>发布新职位</span>
        </button>
      </div>
    </div>

    <!-- Top 5 Core KPI Cards -->
    <div class="kpi-5">
      <div class="kpi-card" style="cursor: pointer;" @click="store.setMenu('jobs')">
        <div class="kpi-body">
          <div class="kpi-label">在招职位</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ openJobsCount }}</span>
            <span class="kpi-unit">/ {{ store.jobs.value.length }}</span>
          </div>
          <div class="kpi-meta">草稿箱 {{ store.jobDrafts.value.length }} 个</div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="briefcase" :size="17" /></div>
      </div>

      <div class="kpi-card" style="cursor: pointer;" @click="store.setMenu('pipeline')">
        <div class="kpi-body">
          <div class="kpi-label">收到简历</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.applications.value.length }}</span>
            <span class="kpi-unit">份</span>
          </div>
          <div class="kpi-meta">平均匹配度 {{ formatScore(store.funnel.value.avgMatchScore) }} 分</div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="users" :size="17" /></div>
      </div>

      <div class="kpi-card" style="cursor: pointer;" @click="store.setMenu('resume-screen')">
        <div class="kpi-body">
          <div class="kpi-label">待筛选 / 待邀约</div>
          <div class="kpi-value-row">
            <span class="kpi-value" style="color: var(--warning);">{{ pendingScreenApps.length }}</span>
            <span class="kpi-unit">份</span>
          </div>
          <div class="kpi-meta">建议今日优先处理</div>
        </div>
        <div class="kpi-icon-box warning"><Icon name="file-text" :size="17" /></div>
      </div>

      <div class="kpi-card" style="cursor: pointer;" @click="store.setMenu('interviews')">
        <div class="kpi-body">
          <div class="kpi-label">AI 面试场次</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.interviews.value.length }}</span>
            <span class="kpi-unit">场</span>
          </div>
          <div class="kpi-meta">
            进行中 {{ store.interviews.value.filter((i) => i.status === 'INVITED' || i.status === 'IN_PROGRESS').length }} 场
          </div>
        </div>
        <div class="kpi-icon-box success"><Icon name="mic" :size="17" /></div>
      </div>

      <div class="kpi-card" style="cursor: pointer;" @click="store.setMenu('pipeline')">
        <div class="kpi-body">
          <div class="kpi-label">待发 Offer</div>
          <div class="kpi-value-row">
            <span class="kpi-value" style="color: var(--success);">{{ pendingOfferApps.length }}</span>
            <span class="kpi-unit">人</span>
          </div>
          <div class="kpi-meta">已发 Offer {{ store.offers.value.length }} 份</div>
        </div>
        <div class="kpi-icon-box success"><Icon name="check-circle" :size="17" /></div>
      </div>
    </div>

    <!-- Middle Row: Left Trend Chart + Right Interview Schedule -->
    <div class="mid-grid mb-20">
      <div class="card">
        <div class="card-section-header">
          <div>
            <h2 class="section-title">招聘趋势</h2>
            <div class="section-subtitle">按日追踪投递、初筛与 AI 面试活跃变化</div>
          </div>
          <button type="button" class="link-btn" @click="store.setMenu('analytics')">详细分析 →</button>
        </div>
        <div class="card-padded">
          <TrendChart :labels="trendLabels" :series="trendSeries" :height="220" />
        </div>
      </div>

      <div class="card">
        <div class="card-section-header">
          <div>
            <h2 class="section-title">近期面试日程</h2>
            <div class="section-subtitle">候选人 AI 面试进度与评分状态</div>
          </div>
          <button type="button" class="link-btn" @click="store.setMenu('interviews')">全部面试</button>
        </div>
        <div v-if="!activeInterviews.length" class="empty-state" style="padding: 36px 16px;">
          <p class="empty-state-desc">暂无面试日程，可在简历筛选或看板中发起 AI 面试。</p>
        </div>
        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>时间</th>
                <th>候选人</th>
                <th>应聘职位</th>
                <th>状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="iv in activeInterviews" :key="iv.id" style="cursor: pointer;" @click="store.setMenu('interviews')">
                <td class="text-xs text-muted td-num" style="white-space: nowrap;">{{ formatDateTime(iv.updatedAt || iv.createdAt, true) }}</td>
                <td style="font-weight: 500; white-space: nowrap;">{{ iv.candidateName }}</td>
                <td class="text-secondary text-sm">{{ iv.jobTitle }}</td>
                <td style="white-space: nowrap;">
                  <span class="status-pill" :class="getInterviewStatusMeta(iv.status).tone">
                    <span class="status-dot" />
                    <span>{{ getInterviewStatusMeta(iv.status).label }}</span>
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <!-- Bottom Row: Funnel + Pending Resumes + AI Suggestions -->
    <div class="bot-grid">
      <div class="card">
        <div class="card-section-header">
          <h2 class="section-title">招聘转化漏斗</h2>
          <span class="text-xs text-muted">环节转化率</span>
        </div>
        <div class="card-padded funnel-list">
          <div v-for="s in funnelStages" :key="s.label" class="f-row">
            <span class="f-lbl">{{ s.label }}</span>
            <div class="f-track"><div class="f-fill" :style="{ width: `${s.pct}%` }" /></div>
            <span class="f-val td-num">{{ s.val }}</span>
            <span class="f-rate td-num">{{ s.rate }}</span>
          </div>
        </div>
      </div>

      <div class="card">
        <div class="card-section-header">
          <h2 class="section-title">待处理简历</h2>
          <button type="button" class="link-btn" @click="store.setMenu('resume-screen')">进入筛选台</button>
        </div>
        <div v-if="!pendingScreenApps.length" class="empty-state" style="padding: 32px 16px;">
          <p class="empty-state-desc">当前待筛简历已全部处理完成</p>
        </div>
        <div v-else class="pending-list">
          <button
            v-for="app in pendingScreenApps.slice(0, 5)"
            :key="app.id"
            type="button"
            class="p-row"
            @click="store.openResumeScreenForApp(app.id)"
          >
            <div>
              <div style="font-weight: 500; font-size: 13.5px;">{{ app.candidateName }} · {{ app.jobTitle }}</div>
              <div class="text-xs text-muted">AI 匹配度 {{ app.matchScore != null ? `${formatScore(app.matchScore)} 分` : '评估中' }}</div>
            </div>
            <span class="status-pill" :class="getApplicationStatusMeta(app.status).tone">
              <span class="status-dot" />
              <span>{{ getApplicationStatusMeta(app.status).label }}</span>
            </span>
          </button>
        </div>
      </div>

      <div class="card">
        <div class="card-section-header">
          <h2 class="section-title">AI 招聘建议</h2>
          <span class="tag tag-primary">业务洞察</span>
        </div>
        <div class="card-padded sug-list">
          <div v-for="(tip, idx) in aiSuggestions" :key="idx" class="sug-box">
            <div class="sug-title">{{ tip.title }}</div>
            <p class="sug-desc">{{ tip.detail }}</p>
            <button type="button" class="link-btn" style="padding-left: 0;" @click="store.setMenu(tip.target)">
              {{ tip.actionLabel }} →
            </button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.kpi-5 {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 20px;
}

.mid-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(0, 1fr);
  gap: 16px;
}

.bot-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.funnel-list { display: flex; flex-direction: column; gap: 11px; }
.f-row { display: grid; grid-template-columns: 66px 1fr 48px 50px; align-items: center; gap: 10px; font-size: 13px; }
.f-lbl { color: var(--text-secondary); }
.f-track { height: 8px; border-radius: 4px; background: var(--bg-hover); overflow: hidden; }
.f-fill { height: 100%; border-radius: 4px; background: var(--primary); }
.f-val { text-align: right; color: var(--text-primary); }
.f-rate { text-align: right; font-size: 12px; color: var(--text-muted); }

.pending-list { display: flex; flex-direction: column; }
.p-row {
  width: 100%; padding: 12px 18px; border: none; border-bottom: 1px solid var(--border-light);
  background: transparent; display: flex; align-items: center; justify-content: space-between;
  gap: 10px; text-align: left; cursor: pointer;
}
.p-row:last-child { border-bottom: none; }
.p-row:hover { background: var(--bg-subtle); }

.sug-list { display: flex; flex-direction: column; gap: 12px; }
.sug-box { padding: 12px 14px; border-radius: 8px; background: var(--bg-subtle); border: 1px solid var(--border-light); }
.sug-title { font-size: 13.5px; font-weight: 600; color: var(--text-primary); }
.sug-desc { margin: 5px 0 4px; font-size: 12.5px; color: var(--text-secondary); line-height: 1.55; }

@media (max-width: 1120px) {
  .kpi-5 { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  .bot-grid { grid-template-columns: 1fr; }
}
@media (max-width: 1320px) {
  .kpi-5 :deep(.kpi-card) { padding: 14px 14px; }
  .kpi-5 :deep(.kpi-value) { font-size: 24px; }
}
@media (max-width: 960px) {
  .mid-grid { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .kpi-5 { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
