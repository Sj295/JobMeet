<script setup lang="ts">
import { computed, ref } from 'vue'
import { http, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import TrendChart from '../components/TrendChart.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'

const store = useRecruiterStore()
const forecasting = ref(false)
const forecast = ref<any>(null)
const forecastEngine = ref<string>('')

const labels = computed(() => store.funnelDaily.value.map((d) => (d.metricDate ? d.metricDate.slice(5) : '')))
const series = computed(() => [
  { key: 'views', label: '职位浏览', color: '#2563EB', values: store.funnelDaily.value.map((d) => d.jobViews) },
  { key: 'apps', label: '收到投递', color: '#16A34A', values: store.funnelDaily.value.map((d) => d.applicationsCount) },
  { key: 'offers', label: 'Offer 发放', color: '#D97706', values: store.funnelDaily.value.map((d) => d.offersCount) }
])

const funnelStages = computed(() => {
  const f = store.funnel.value
  const base = Math.max(1, f.jobViews)
  const items = [
    { label: '职位浏览', value: f.jobViews },
    { label: '累计投递', value: f.applicationsCount },
    { label: '初筛通过', value: f.screenedCount },
    { label: 'AI 面试', value: f.interviewsCount },
    { label: 'Offer 发放', value: f.offersCount },
    { label: '成功入职', value: f.hiredCount }
  ]
  return items.map((item, idx) => {
    const prev = idx === 0 ? item.value : items[idx - 1].value
    const rate = idx === 0 ? (item.value > 0 ? '100%' : '0%') : prev > 0 ? `${((item.value / prev) * 100).toFixed(1)}%` : '0%'
    const pct = item.value <= 0 ? 0 : Math.max(4, Math.min(100, Math.round((item.value / base) * 100)))
    return { ...item, rate, pct }
  })
})

const jobPerformance = computed(() =>
  store.jobs.value.map((j) => {
    const apps = store.applications.value.filter((a) => a.jobId === j.id)
    const avgScore = apps.length
      ? Math.round(apps.reduce((acc, a) => acc + (a.matchScore || 0), 0) / apps.length)
      : 0
    const hired = apps.filter((a) => a.status === 'HIRED').length
    return { job: j, appsCount: apps.length, avgScore, hired }
  })
)

async function runForecast() {
  if (forecasting.value) return
  forecasting.value = true
  try {
    const openHeadcount = Math.max(
      1,
      store.jobs.value.filter((j) => j.status === 'OPEN').reduce((acc, j) => acc + (j.headcount || 1), 0)
    )
    const res = await unwrap<any>(
      http.post('/analytics/ai-forecast', {
        companyId: store.currentUser.value?.companyId || 1,
        companyName: store.companyName.value,
        openHeadcount,
        funnel: store.funnel.value
      })
    )
    forecastEngine.value = res.engine || ''
    forecast.value = res.data || res
    store.showToast(
      res.engine === 'llm'
        ? 'AI 大模型招聘漏斗诊断与招满周期预测已完成'
        : '招聘漏斗诊断与招满周期预测已完成（当前为规则兜底）',
      res.engine === 'llm' ? 'success' : 'warning'
    )
  } catch (e: any) {
    store.showToast(`调用分析智能体失败：${e.message}`, 'error')
  } finally {
    forecasting.value = false
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">数据分析与 AI 预测</h1>
        <p class="page-subtitle">洞察招聘转化漏斗、职位表现与招满周期预测，辅助制定人才招聘策略。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-sm btn-primary" :disabled="forecasting" @click="runForecast">
          <Icon name="sparkles" :size="14" />
          <span>{{ forecasting ? 'AI 预测中...' : '运行 AI 漏斗诊断与预测' }}</span>
        </button>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">累计职位浏览</div>
          <div class="kpi-value-row"><span class="kpi-value">{{ store.funnel.value.jobViews.toLocaleString() }}</span><span class="kpi-unit">次</span></div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="trending-up" :size="18" /></div>
      </div>
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">累计简历投递</div>
          <div class="kpi-value-row"><span class="kpi-value">{{ store.funnel.value.applicationsCount }}</span><span class="kpi-unit">份</span></div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="users" :size="18" /></div>
      </div>
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">AI 初筛通过</div>
          <div class="kpi-value-row"><span class="kpi-value">{{ store.funnel.value.screenedCount }}</span><span class="kpi-unit">人</span></div>
        </div>
        <div class="kpi-icon-box warning"><Icon name="file-text" :size="18" /></div>
      </div>
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">成功确认入职</div>
          <div class="kpi-value-row"><span class="kpi-value" style="color: var(--success);">{{ store.funnel.value.hiredCount }}</span><span class="kpi-unit">人</span></div>
        </div>
        <div class="kpi-icon-box success"><Icon name="check-circle" :size="18" /></div>
      </div>
    </div>

    <!-- AI Forecast Result -->
    <div v-if="forecast" class="card card-padded mb-20" style="border-color: #BFDBFE; background: #F8FBFF;">
      <div class="flex-between mb-16">
        <div>
          <div class="flex-center" style="gap: 8px;">
            <h2 class="section-title">AI 招聘周期预测与瓶颈诊断</h2>
            <span v-if="forecastEngine" class="tag" :class="forecastEngine === 'llm' ? 'tag-primary' : 'tag-warning'">
              {{ forecastEngine === 'llm' ? '真实 AI 大模型' : '规则兜底' }}
            </span>
          </div>
          <p class="section-subtitle">{{ forecast.executiveSummary }}</p>
        </div>
        <button type="button" class="btn-icon" aria-label="关闭预测面板" @click="forecast = null"><Icon name="x" :size="16" /></button>
      </div>
      <div class="fc-grid">
        <div class="fc-box">
          <div class="text-xs text-muted">预计招满周期</div>
          <div class="td-num" style="font-size: 26px; font-weight: 700; color: var(--primary); margin-top: 6px;">
            {{ forecast.predictedFillDays }} 天
          </div>
          <div class="text-xs text-muted" style="margin-top: 4px;">
            初筛通过率 {{ forecast.screenPassRate ?? 0 }}%
          </div>
        </div>
        <div class="fc-box">
          <div class="text-xs text-muted">转化瓶颈识别</div>
          <ul class="fc-list"><li v-for="(b, i) in (forecast.bottlenecks || [])" :key="i">{{ b }}</li></ul>
        </div>
        <div class="fc-box">
          <div class="text-xs text-muted">优化行动建议</div>
          <ul class="fc-list"><li v-for="(r, i) in (forecast.recommendations || [])" :key="i">{{ r }}</li></ul>
        </div>
      </div>
    </div>

    <div class="grid-2 mb-20">
      <div class="card">
        <div class="card-section-header">
          <div>
            <h2 class="section-title">招聘流量与投递趋势</h2>
            <div class="section-subtitle">每日职位浏览、简历投递与 Offer 走势</div>
          </div>
        </div>
        <div class="card-padded">
          <TrendChart :labels="labels" :series="series" :height="220" />
        </div>
      </div>

      <div class="card">
        <div class="card-section-header">
          <div>
            <h2 class="section-title">全流程转化漏斗</h2>
            <div class="section-subtitle">各环节人数与环比转化率</div>
          </div>
        </div>
        <div class="card-padded funnel-list">
          <div v-for="s in funnelStages" :key="s.label" class="f-row">
            <span class="f-lbl">{{ s.label }}</span>
            <div class="f-track"><div class="f-fill" :style="{ width: `${s.pct}%` }" /></div>
            <span class="f-val td-num">{{ s.value }}</span>
            <span class="f-rate td-num">{{ s.rate }}</span>
          </div>
        </div>
      </div>
    </div>

    <!-- Job Performance Table -->
    <div class="card">
      <div class="card-section-header">
        <h2 class="section-title">职位招聘表现明细</h2>
      </div>
      <div class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>职位名称</th>
              <th>目标 HC</th>
              <th>累计浏览</th>
              <th>收到投递</th>
              <th>平均匹配度</th>
              <th>已录用</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in jobPerformance" :key="row.job.id">
              <td style="font-weight: 500;">{{ row.job.title }}</td>
              <td class="td-num">{{ row.job.headcount }}</td>
              <td class="td-num">{{ row.job.viewCount }}</td>
              <td class="td-num">{{ row.appsCount }}</td>
              <td class="td-num" style="color: var(--primary);">{{ row.avgScore ? `${row.avgScore} 分` : '-' }}</td>
              <td class="td-num" style="color: var(--success);">{{ row.hired }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>
</template>

<style scoped>
.fc-grid { display: grid; grid-template-columns: 160px 1fr 1fr; gap: 14px; }
.fc-box { padding: 12px 14px; border-radius: 8px; background: #FFFFFF; border: 1px solid var(--border-light); }
.fc-list { margin: 6px 0 0; padding-left: 16px; font-size: 13px; color: var(--text-secondary); line-height: 1.6; }

.funnel-list { display: flex; flex-direction: column; gap: 12px; }
.f-row { display: grid; grid-template-columns: 74px 1fr 56px 56px; align-items: center; gap: 10px; font-size: 13px; }
.f-lbl { color: var(--text-secondary); }
.f-track { height: 9px; border-radius: 5px; background: var(--bg-hover); overflow: hidden; }
.f-fill { height: 100%; border-radius: 5px; background: var(--primary); }
.f-val { text-align: right; }
.f-rate { text-align: right; font-size: 12px; color: var(--text-muted); }

@media (max-width: 860px) {
  .fc-grid { grid-template-columns: 1fr; }
}
</style>
