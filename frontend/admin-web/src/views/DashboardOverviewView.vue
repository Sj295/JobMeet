<script setup lang="ts">
import { computed, ref } from 'vue'
import { http, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import TrendChart from '../components/TrendChart.vue'
import { formatDateTime, useAdminStore } from '../composables/useAdminStore'

const store = useAdminStore()

const chartMode = ref<'traffic' | 'conversion' | 'ai'>('traffic')
const forecastLoading = ref(false)
const forecastResult = ref<any>(null)
const forecastEngine = ref('')

const openJobsCount = computed(() => store.jobs.value.filter((j) => j.status === 'OPEN').length)
const approvedCompaniesCount = computed(() => store.companies.value.filter((c) => c.auditStatus === 'APPROVED').length)
const totalJobViews = computed(() => store.jobs.value.reduce((acc, j) => acc + (j.viewCount || 0), 0))

const aiSuccessRate = computed(() => {
  const m = store.aiMetrics.value
  if (!m.totalCalls) {
    const f = store.platformFunnel.value
    if (f.aiCallsTotal && f.aiCallsTotal > 0) {
      return (((f.aiCallsTotal - (f.aiFallbackCount || 0)) / f.aiCallsTotal) * 100).toFixed(1)
    }
    return store.aiHealth.value.status === 'UP' ? '100.0' : '0.0'
  }
  const ok = Math.max(0, m.totalCalls - (m.errorCalls || 0))
  return ((ok / m.totalCalls) * 100).toFixed(1)
})

const chartLabels = computed(() =>
  store.funnelDaily.value.map((d) => (d.metricDate ? d.metricDate.slice(5) : ''))
)

const chartSeries = computed(() => {
  const daily = store.funnelDaily.value
  if (chartMode.value === 'traffic') {
    return [
      { key: 'views', label: '职位浏览', color: '#2563EB', values: daily.map((d) => d.jobViews) },
      { key: 'apps', label: '简历投递', color: '#0EA5E9', values: daily.map((d) => d.applicationsCount) }
    ]
  }
  if (chartMode.value === 'conversion') {
    return [
      { key: 'screened', label: '智能初筛', color: '#2563EB', values: daily.map((d) => d.screenedCount) },
      { key: 'interviews', label: '在线面试', color: '#16A34A', values: daily.map((d) => d.interviewsCount) },
      { key: 'offers', label: 'Offer 发放', color: '#F59E0B', values: daily.map((d) => d.offersCount) }
    ]
  }
  return [
    { key: 'aiCalls', label: '智能服务调用', color: '#2563EB', values: daily.map((d) => d.aiCallsTotal) },
    { key: 'fallbacks', label: '降级次数', color: '#F59E0B', values: daily.map((d) => d.aiFallbackCount) }
  ]
})

const funnelStages = computed(() => {
  const f = store.platformFunnel.value
  const base = Math.max(1, f.jobViews)
  const items = [
    { label: '职位浏览', value: f.jobViews },
    { label: '累计投递', value: f.applicationsCount },
    { label: 'AI 初筛', value: f.screenedCount },
    { label: 'AI 面试', value: f.interviewsCount },
    { label: 'Offer 发放', value: f.offersCount },
    { label: '成功入职', value: f.hiredCount }
  ]
  return items.map((item, idx) => {
    const prev = idx === 0 ? item.value : items[idx - 1].value
    const stepRate = idx === 0 ? (item.value > 0 ? '100%' : '0%') : prev > 0 ? `${((item.value / prev) * 100).toFixed(1)}%` : '0%'
    const barPct = item.value <= 0 ? 0 : Math.max(4, Math.min(100, Math.round((item.value / base) * 100)))
    return { ...item, stepRate, barPct }
  })
})

const todoQuickList = computed(() =>
  store.todoTasks.value.slice(0, 5).map((t) => ({
    id: t.id,
    title: t.title,
    desc: t.detail,
    tag: t.priority === 'HIGH' ? '高优先' : t.priority === 'MEDIUM' ? '待审核' : '常规',
    tone: t.priority === 'HIGH' ? 'tag-danger' : t.priority === 'MEDIUM' ? 'tag-warning' : 'tag-info',
    target: t.targetMenu
  }))
)

const aiModeTone = computed(() => {
  if (store.aiHealth.value.status !== 'UP') return { box: 'danger', text: '服务离线', cls: 'kpi-trend-down' }
  if (store.aiHealth.value.mode === 'llm') return { box: 'success', text: '大模型直出', cls: 'kpi-trend-up' }
  return { box: 'warning', text: '规则兜底模式', cls: 'kpi-trend-warn' }
})

const recentActivities = computed(() => store.allOperationLogs.value.slice(0, 6))

async function runForecast() {
  forecastLoading.value = true
  try {
    const res = await unwrap<any>(
      http.post('/analytics/ai-forecast', {
        companyId: 0,
        companyName: '职遇 JobMeet 全平台',
        openHeadcount: Math.max(1, store.jobs.value.reduce((acc, j) => acc + (j.headcount || 1), 0)),
        funnel: store.platformFunnel.value
      })
    )
    forecastEngine.value = res?.engine || ''
    forecastResult.value = res?.data || res
    store.showToast(
      res?.engine === 'llm'
        ? 'AI 大模型已完成最新平台招聘漏斗诊断'
        : '已完成平台招聘漏斗诊断（当前为规则兜底）',
      res?.engine === 'llm' ? 'success' : 'warning'
    )
  } catch (e: any) {
    store.showToast(`诊断失败：${e.message}`, 'error')
  } finally {
    forecastLoading.value = false
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">数据概览</h1>
        <p class="page-subtitle">全平台企业入驻、职位转化、招聘会运营与智能服务运行总览。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn" :disabled="forecastLoading" @click="runForecast">
          <Icon name="trending-up" :size="15" />
          <span>{{ forecastLoading ? '分析中...' : '生成转化诊断' }}</span>
        </button>
        <button type="button" class="btn btn-primary" @click="store.setMenu('business-jobfairs')">
          <Icon name="calendar" :size="15" />
          <span>招聘会管理</span>
        </button>
      </div>
    </div>

    <!-- 核心指标卡 -->
    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">入驻企业总数</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.companies.value.length }}</span>
            <span class="kpi-unit">家</span>
          </div>
          <div class="kpi-meta">
            <span>已认证 {{ approvedCompaniesCount }} 家</span>
            <span v-if="store.pendingCompaniesCount.value > 0" class="kpi-trend-warn">
              · 待审核 {{ store.pendingCompaniesCount.value }} 家
            </span>
          </div>
        </div>
        <div class="kpi-icon-box primary">
          <Icon name="building" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">在招职位</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ openJobsCount }}</span>
            <span class="kpi-unit">/ {{ store.jobs.value.length }} 个</span>
          </div>
          <div class="kpi-meta">
            <span>累计浏览 {{ totalJobViews.toLocaleString() }} 次</span>
          </div>
        </div>
        <div class="kpi-icon-box info">
          <Icon name="briefcase" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">周期累计投递</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.platformFunnel.value.applicationsCount.toLocaleString() }}</span>
            <span class="kpi-unit">人次</span>
          </div>
          <div class="kpi-meta">
            <span class="kpi-trend-up">初筛通过 {{ store.platformFunnel.value.screenedCount }}</span>
            <span>· 入职 {{ store.platformFunnel.value.hiredCount }} 人</span>
          </div>
        </div>
        <div class="kpi-icon-box success">
          <Icon name="users" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">智能体服务可用率</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ aiSuccessRate }}</span>
            <span class="kpi-unit">%</span>
          </div>
          <div class="kpi-meta">
            <span :class="aiModeTone.cls" style="white-space: nowrap;">{{ aiModeTone.text }}</span>
            <span style="white-space: nowrap;">· {{ store.aiHealth.value.agents?.length || 7 }} 智能体</span>
            <span style="white-space: nowrap;">· 调用 {{ store.platformFunnel.value.aiCallsTotal || store.aiMetrics.value.totalCalls }}</span>
          </div>
        </div>
        <div class="kpi-icon-box" :class="aiModeTone.box">
          <Icon name="cpu" :size="18" />
        </div>
      </div>
    </div>

    <!-- 可选：AI 转化诊断结果面板 -->
    <div v-if="forecastResult" class="card card-padded mb-20">
      <div class="flex-between mb-16">
        <div>
          <div class="flex-center" style="gap: 8px;">
            <h2 class="section-title">平台招聘转化诊断建议</h2>
            <span v-if="forecastEngine" class="tag" :class="forecastEngine === 'llm' ? 'tag-primary' : 'tag-warning'">
              {{ forecastEngine === 'llm' ? '真实 AI 大模型' : '规则兜底' }}
            </span>
          </div>
          <div class="section-subtitle">{{ forecastResult.executiveSummary }}</div>
        </div>
        <button type="button" class="btn-icon" @click="forecastResult = null">
          <Icon name="x" :size="16" />
        </button>
      </div>
      <div class="forecast-grid">
        <div class="forecast-box">
          <div class="text-xs text-muted">预计招满周期</div>
          <div class="forecast-num">{{ forecastResult.predictedFillDays || '-' }} 天</div>
        </div>
        <div class="forecast-box">
          <div class="text-xs text-muted">转化瓶颈</div>
          <ul class="forecast-list">
            <li v-for="(b, idx) in (forecastResult.bottlenecks || [])" :key="idx">{{ b }}</li>
          </ul>
        </div>
        <div class="forecast-box">
          <div class="text-xs text-muted">优化建议</div>
          <ul class="forecast-list">
            <li v-for="(r, idx) in (forecastResult.recommendations || [])" :key="idx">{{ r }}</li>
          </ul>
        </div>
      </div>
    </div>

    <!-- 主内容双栏：左侧趋势与漏斗，右侧待办与动态 -->
    <div class="grid-2-1">
      <div class="left-stack">
        <!-- 趋势折线图 -->
        <div class="card">
          <div class="card-section-header">
            <div>
              <h2 class="section-title">平台运营趋势</h2>
              <div class="section-subtitle">按日统计招聘浏览、投递转化与智能服务调用走势</div>
            </div>
            <div class="segmented">
              <button
                type="button"
                class="segmented-item"
                :class="{ active: chartMode === 'traffic' }"
                @click="chartMode = 'traffic'"
              >
                浏览与投递
              </button>
              <button
                type="button"
                class="segmented-item"
                :class="{ active: chartMode === 'conversion' }"
                @click="chartMode = 'conversion'"
              >
                面试转化
              </button>
              <button
                type="button"
                class="segmented-item"
                :class="{ active: chartMode === 'ai' }"
                @click="chartMode = 'ai'"
              >
                智能调用
              </button>
            </div>
          </div>
          <div class="card-padded">
            <TrendChart :labels="chartLabels" :series="chartSeries" :height="230" />
          </div>
        </div>

        <!-- 招聘转化漏斗 -->
        <div class="card mt-16">
          <div class="card-section-header">
            <div>
              <h2 class="section-title">全平台招聘转化漏斗</h2>
              <div class="section-subtitle">各环节总量及相对上一环节的转化率</div>
            </div>
            <span class="text-xs text-muted">平均匹配分 {{ store.platformFunnel.value.avgMatchScore || 0 }}</span>
          </div>
          <div class="card-padded">
            <div class="funnel-list">
              <div v-for="stage in funnelStages" :key="stage.label" class="funnel-row">
                <div class="funnel-label">{{ stage.label }}</div>
                <div class="funnel-track">
                  <div class="funnel-fill" :style="{ width: `${stage.barPct}%` }" />
                </div>
                <div class="funnel-val td-num">{{ stage.value.toLocaleString() }}</div>
                <div class="funnel-rate">{{ stage.stepRate }}</div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="right-stack">
        <!-- 待办事项 -->
        <div class="card">
          <div class="card-section-header">
            <h2 class="section-title">待办事项</h2>
            <button type="button" class="link-btn" @click="store.setMenu('dashboard-todos')">查看全部</button>
          </div>
          <div v-if="!todoQuickList.length" class="empty-state" style="padding: 28px 16px;">
            <Icon name="check-circle" :size="24" style="color: var(--success);" />
            <div class="empty-state-title">当前暂无高优先级待办</div>
            <p class="empty-state-desc">所有待审核企业与职位均已处理完成。</p>
          </div>
          <div v-else class="todo-list">
            <button
              v-for="item in todoQuickList"
              :key="item.id"
              type="button"
              class="todo-row"
              @click="store.setMenu(item.target)"
            >
              <div class="todo-main">
                <div class="todo-title">{{ item.title }}</div>
                <div class="todo-desc">{{ item.desc }}</div>
              </div>
              <span class="tag" :class="item.tone">{{ item.tag }}</span>
            </button>
          </div>
        </div>

        <!-- 近期动态 -->
        <div class="card mt-16">
          <div class="card-section-header">
            <h2 class="section-title">近期动态</h2>
            <button type="button" class="link-btn secondary" @click="store.setMenu('system-logs')">操作日志</button>
          </div>
          <div v-if="!recentActivities.length" class="empty-state" style="padding: 28px 16px;">
            <p class="empty-state-desc">暂无近期动态记录</p>
          </div>
          <div v-else class="activity-list">
            <div v-for="log in recentActivities" :key="log.id" class="activity-row">
              <div class="activity-dot" />
              <div class="activity-body">
                <div class="activity-title">
                  <span class="activity-action">{{ log.action }}</span>
                  <span class="activity-target">{{ log.target }}</span>
                </div>
                <div class="activity-meta">
                  <span>{{ log.module }}</span>
                  <span>·</span>
                  <span>{{ formatDateTime(log.time, true) }}</span>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.funnel-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.funnel-row {
  display: grid;
  grid-template-columns: 78px 1fr 72px 58px;
  align-items: center;
  gap: 12px;
}

.funnel-label {
  font-size: 13px;
  color: var(--text-secondary);
}

.funnel-track {
  height: 10px;
  background: var(--bg-hover);
  border-radius: 5px;
  overflow: hidden;
}

.funnel-fill {
  height: 100%;
  background: var(--primary);
  border-radius: 5px;
  transition: width 0.25s ease;
}

.funnel-val {
  text-align: right;
  font-size: 13px;
  color: var(--text-primary);
}

.funnel-rate {
  text-align: right;
  font-size: 12px;
  color: var(--text-muted);
  font-variant-numeric: tabular-nums;
}

.todo-list {
  display: flex;
  flex-direction: column;
}

.todo-row {
  width: 100%;
  border: none;
  border-bottom: 1px solid var(--border-light);
  background: transparent;
  padding: 13px 20px;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.12s ease;
}

.todo-row:last-child {
  border-bottom: none;
}

.todo-row:hover {
  background: var(--bg-subtle);
}

.todo-main {
  min-width: 0;
}

.todo-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-primary);
  line-height: 20px;
}

.todo-desc {
  margin-top: 3px;
  font-size: 12px;
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.activity-list {
  padding: 14px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.activity-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.activity-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--primary);
  margin-top: 7px;
  flex-shrink: 0;
}

.activity-body {
  min-width: 0;
}

.activity-title {
  font-size: 13px;
  color: var(--text-primary);
  line-height: 20px;
}

.activity-action {
  font-weight: 500;
  margin-right: 6px;
}

.activity-target {
  color: var(--text-secondary);
}

.activity-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}

.forecast-grid {
  display: grid;
  grid-template-columns: 160px 1fr 1fr;
  gap: 14px;
}

.forecast-box {
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
}

.forecast-num {
  margin-top: 8px;
  font-size: 24px;
  font-weight: 600;
  color: var(--primary);
}

.forecast-list {
  margin: 6px 0 0;
  padding-left: 16px;
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
}

@media (max-width: 860px) {
  .forecast-grid {
    grid-template-columns: 1fr;
  }
}
</style>
