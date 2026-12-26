<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import TrendChart from '../components/TrendChart.vue'
import { AGENT_CATALOG, formatLatencyMs, useAdminStore } from '../composables/useAdminStore'

const store = useAdminStore()
const refreshingAi = ref(false)
let timer: number | null = null

const registeredAgents = computed(() => {
  const fromApi = store.aiHealth.value.agents || []
  return fromApi.length ? fromApi : Object.keys(AGENT_CATALOG)
})

const agentMatrix = computed(() => {
  const metricsMap = store.aiMetrics.value.agents || {}
  const serviceUp = store.aiHealth.value.status === 'UP'
  const warnMs = store.settings.value.latencyWarnMs

  return registeredAgents.value.map((key) => {
    const meta = AGENT_CATALOG[key] || { label: key, desc: '智能体推理服务', scene: '平台业务' }
    const stat = metricsMap[key] || { calls: 0, fallbacks: 0, avgLatencyMs: 0 }
    const directCalls = Math.max(0, stat.calls - stat.fallbacks)
    const directRate = stat.calls > 0 ? Math.round((directCalls / stat.calls) * 1000) / 10 : 100
    const fallbackRate = stat.calls > 0 ? Math.round((stat.fallbacks / stat.calls) * 1000) / 10 : 0

    let state: 'healthy' | 'degraded' | 'idle' | 'offline' = 'idle'
    let stateLabel = '就绪待命'
    if (!serviceUp) {
      state = 'offline'
      stateLabel = '服务离线'
    } else if (stat.calls === 0) {
      state = 'idle'
      stateLabel = '在线待命'
    } else if (fallbackRate >= store.settings.value.fallbackAlertThreshold || stat.avgLatencyMs >= warnMs) {
      state = 'degraded'
      stateLabel = fallbackRate >= store.settings.value.fallbackAlertThreshold ? '存在降级' : '延迟偏高'
    } else {
      state = 'healthy'
      stateLabel = '运行正常'
    }

    return {
      key,
      label: meta.label,
      desc: meta.desc,
      scene: meta.scene,
      calls: stat.calls,
      fallbacks: stat.fallbacks,
      directRate,
      fallbackRate,
      avgLatencyMs: stat.avgLatencyMs,
      state,
      stateLabel
    }
  })
})

const fallbackRatePct = computed(() => ((store.aiMetrics.value.fallbackRate || 0) * 100).toFixed(1))

const avgOverallLatency = computed(() => {
  const active = agentMatrix.value.filter((a) => a.calls > 0)
  if (!active.length) return 0
  const totalCalls = active.reduce((acc, a) => acc + a.calls, 0)
  const weighted = active.reduce((acc, a) => acc + a.avgLatencyMs * a.calls, 0)
  return Number((weighted / Math.max(1, totalCalls)).toFixed(1))
})

const engineBannerMeta = computed(() => {
  if (store.initialLoading.value) return { cls: 'strip-ok', pill: 'info', label: '正在检测智能引擎...' }
  const { tone, label } = store.aiStatus.value
  return { cls: tone === 'danger' ? 'strip-danger' : tone === 'warning' ? 'strip-warn' : 'strip-ok', pill: tone, label }
})

const maxLatencyMs = computed(() => Math.max(500, ...agentMatrix.value.map((a) => a.avgLatencyMs)))

const uptimeText = computed(() => {
  const sec = Math.floor(store.aiMetrics.value.uptimeSeconds || 0)
  if (!sec) return '-'
  const h = Math.floor(sec / 3600)
  const m = Math.floor((sec % 3600) / 60)
  if (h > 0) return `${h} 小时 ${m} 分钟`
  return `${Math.max(1, m)} 分钟`
})

const dailyLabels = computed(() => store.funnelDaily.value.map((d) => (d.metricDate ? d.metricDate.slice(5) : '')))
const dailySeries = computed(() => [
  { key: 'total', label: '日调用总量', color: '#2563EB', values: store.funnelDaily.value.map((d) => d.aiCallsTotal) },
  { key: 'fallback', label: '日降级次数', color: '#F59E0B', values: store.funnelDaily.value.map((d) => d.aiFallbackCount) }
])

async function manualRefresh() {
  refreshingAi.value = true
  try {
    const ok = await store.refreshAiOnly()
    if (ok) store.showToast('智能体监控指标已更新', 'success')
  } finally {
    refreshingAi.value = false
  }
}

function setupAutoRefresh() {
  if (timer !== null) {
    window.clearInterval(timer)
    timer = null
  }
  const sec = store.settings.value.monitorAutoRefreshSec
  if (sec > 0) {
    timer = window.setInterval(() => {
      store.refreshAiOnly()
    }, sec * 1000)
  }
}

watch(() => store.settings.value.monitorAutoRefreshSec, setupAutoRefresh)
onMounted(() => {
  store.refreshAiOnly()
  setupAutoRefresh()
})
onBeforeUnmount(() => {
  if (timer !== null) window.clearInterval(timer)
})
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">AI 智能体监控</h1>
        <p class="page-subtitle">实时监测 7 个业务智能体的运行状态、调用成功率、平均响应延迟与降级情况。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn" @click="store.setMenu('ai-degradation')">
          <Icon name="alert-triangle" :size="15" />
          <span>降级记录</span>
        </button>
        <button type="button" class="btn btn-primary" :disabled="refreshingAi" @click="manualRefresh">
          <Icon name="refresh" :size="15" :class="{ spin: refreshingAi }" />
          <span>刷新监控</span>
        </button>
      </div>
    </div>

    <!-- 运行状态条（纯白卡片，左侧语义细条） -->
    <div class="card status-strip mb-16" :class="engineBannerMeta.cls">
      <div class="strip-left">
        <span class="status-pill" :class="engineBannerMeta.pill">
          <span class="status-dot" />
          <span>{{ engineBannerMeta.label }}</span>
        </span>
        <span class="strip-meta">
          推理模式：<strong>{{ store.aiHealth.value.status !== 'UP' ? '服务离线' : store.aiHealth.value.mode === 'llm' ? '大模型推理模式' : '规则兜底模式' }}</strong>
        </span>
        <span v-if="store.aiHealth.value.llmModel" class="strip-meta">
          当前模型：<strong>{{ store.aiHealth.value.llmModel }}</strong>
        </span>
        <span class="strip-meta">连续运行时长：<strong>{{ uptimeText }}</strong></span>
      </div>
      <div class="strip-right">
        <span class="text-xs text-muted">自动刷新：</span>
        <select
          :value="store.settings.value.monitorAutoRefreshSec"
          class="select"
          style="width: 108px; height: 30px; font-size: 12.5px;"
          @change="store.updateSettings({ monitorAutoRefreshSec: Number(($event.target as HTMLSelectElement).value) })"
        >
          <option :value="0">已关闭</option>
          <option :value="15">每 15 秒</option>
          <option :value="30">每 30 秒</option>
          <option :value="60">每 60 秒</option>
        </select>
      </div>
    </div>

    <!-- 异常提醒条 -->
    <div v-if="store.aiHealth.value.lastLlmError || store.aiHealth.value.lastEmbeddingError" class="error-banner mb-16">
      <div class="flex-center">
        <Icon name="alert-triangle" :size="16" style="color: var(--danger);" />
        <strong>最近模型调用异常：</strong>
        <span v-if="store.aiHealth.value.lastLlmError">对话模型 {{ store.aiHealth.value.lastLlmError }}</span>
        <span v-if="store.aiHealth.value.lastEmbeddingError">向量模型 {{ store.aiHealth.value.lastEmbeddingError }}</span>
      </div>
      <button type="button" class="link-btn danger" @click="store.setMenu('ai-degradation')">查看详情</button>
    </div>

    <!-- 四张核心遥测 KPI -->
    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">在线智能体</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.aiHealth.value.status === 'UP' ? registeredAgents.length : 0 }}</span>
            <span class="kpi-unit">/ {{ registeredAgents.length }} 个</span>
          </div>
          <div class="kpi-meta"><span>全部核心能力均已注册就绪</span></div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="cpu" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">本次启动累计调用</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.aiMetrics.value.totalCalls.toLocaleString() }}</span>
            <span class="kpi-unit">次</span>
          </div>
          <div class="kpi-meta">
            <span>周期累计 {{ (store.platformFunnel.value.aiCallsTotal || 0).toLocaleString() }} 次</span>
          </div>
        </div>
        <div class="kpi-icon-box info"><Icon name="activity" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">大模型直出率</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.modelRate.value }}</span>
            <span v-if="store.aiMetrics.value.totalCalls" class="kpi-unit">%</span>
          </div>
          <div class="kpi-meta">
            <span class="kpi-trend-up" style="white-space: nowrap;">大模型直出 {{ store.aiMetrics.value.llmCalls }} 次</span>
            <span style="white-space: nowrap;">· 异常 {{ store.aiMetrics.value.errorCalls || 0 }} 次</span>
          </div>
        </div>
        <div class="kpi-icon-box success"><Icon name="check-circle" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">服务降级率 / 均耗</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ fallbackRatePct }}</span>
            <span class="kpi-unit">%</span>
          </div>
          <div class="kpi-meta">
            <span style="white-space: nowrap;">兜底 {{ store.aiMetrics.value.fallbackCalls }} 次</span>
            <span style="white-space: nowrap;">· 均耗 {{ formatLatencyMs(avgOverallLatency) }}</span>
          </div>
        </div>
        <div class="kpi-icon-box" :class="Number(fallbackRatePct) >= store.settings.value.fallbackAlertThreshold ? 'danger' : 'warning'">
          <Icon name="alert-triangle" :size="18" />
        </div>
      </div>
    </div>

    <!-- 7大智能体服务状态矩阵 -->
    <div class="card mb-20">
      <div class="card-section-header">
        <div>
          <h2 class="section-title">智能体服务状态矩阵</h2>
          <div class="section-subtitle">展示各业务智能体实时状态、调用次数、直出率及平均响应耗时</div>
        </div>
        <span class="text-xs text-muted">告警阈值：降级率 ≥ {{ store.settings.value.fallbackAlertThreshold }}% 或延迟 ≥ {{ store.settings.value.latencyWarnMs }}ms</span>
      </div>

      <div class="agent-matrix">
        <div v-for="agent in agentMatrix" :key="agent.key" class="agent-card">
          <div class="agent-head">
            <div>
              <div class="agent-name">{{ agent.label }}</div>
              <div class="agent-scene">{{ agent.scene }}</div>
            </div>
            <span
              class="status-pill"
              :class="
                agent.state === 'healthy'
                  ? 'success'
                  : agent.state === 'degraded'
                  ? 'warning'
                  : agent.state === 'offline'
                  ? 'danger'
                  : 'info'
              "
            >
              <span class="status-dot" />
              <span>{{ agent.stateLabel }}</span>
            </span>
          </div>

          <p class="agent-desc">{{ agent.desc }}</p>

          <div class="agent-metrics">
            <div>
              <div class="agent-m-label">调用次数</div>
              <div class="agent-m-val td-num">{{ agent.calls }}</div>
            </div>
            <div>
              <div class="agent-m-label">大模型直出</div>
              <div class="agent-m-val td-num">{{ agent.calls ? `${agent.directRate}%` : '-' }}</div>
            </div>
            <div>
              <div class="agent-m-label">降级次数</div>
              <div class="agent-m-val td-num" :style="{ color: agent.fallbacks > 0 ? 'var(--warning)' : '' }">
                {{ agent.fallbacks }}
              </div>
            </div>
            <div>
              <div class="agent-m-label">平均延迟</div>
              <div class="agent-m-val td-num">{{ agent.calls ? formatLatencyMs(agent.avgLatencyMs) : '-' }}</div>
            </div>
          </div>
        </div>

        <!-- 8th Summary Card to balance 2x4 / 3x3 grid cleanly -->
        <div class="agent-card summary-card">
          <div class="agent-head">
            <div>
              <div class="agent-name">引擎全局治理入口</div>
              <div class="agent-scene">高可用降级与告警策略</div>
            </div>
            <span class="status-pill" :class="engineBannerMeta.pill">
              <span class="status-dot" />
              <span>{{ store.aiHealth.value.mode === 'llm' ? 'LLM' : '兜底' }}</span>
            </span>
          </div>
          <p class="agent-desc">
            7 大智能体共享统一超时隔离与规则兜底引擎，保障全站招聘业务链路零中断。
          </p>
          <div class="flex-between" style="padding-top: 10px; border-top: 1px solid var(--border-light);">
            <button type="button" class="link-btn" @click="store.setMenu('ai-degradation')">查看降级台账 →</button>
            <button type="button" class="link-btn secondary" @click="store.setMenu('system-settings')">调整阈值</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 下方双栏：调用趋势 + 延迟对比 -->
    <div class="grid-2">
      <div class="card">
        <div class="card-section-header">
          <div>
            <h2 class="section-title">每日调用与降级趋势</h2>
            <div class="section-subtitle">基于平台每日汇总指标统计调用规模与兜底触发趋势</div>
          </div>
        </div>
        <div class="card-padded">
          <TrendChart :labels="dailyLabels" :series="dailySeries" :height="215" unit=" 次" />
        </div>
      </div>

      <div class="card">
        <div class="card-section-header">
          <div>
            <h2 class="section-title">各智能体响应延迟分布</h2>
            <div class="section-subtitle">实时统计各智能体单次请求平均响应时间 (ms)</div>
          </div>
        </div>
        <div class="card-padded">
          <div class="latency-list">
            <div v-for="agent in agentMatrix" :key="agent.key" class="latency-row">
              <div class="latency-name">{{ agent.label }}</div>
              <div class="latency-track">
                <div
                  class="latency-fill"
                  :class="
                    agent.avgLatencyMs >= store.settings.value.latencyWarnMs
                      ? 'high'
                      : agent.avgLatencyMs >= store.settings.value.latencyWarnMs * 0.6
                      ? 'mid'
                      : 'ok'
                  "
                  :style="{
                    width: agent.calls ? `${Math.max(4, Math.round((agent.avgLatencyMs / maxLatencyMs) * 100))}%` : '0%'
                  }"
                />
              </div>
              <div class="latency-val td-num">{{ agent.calls ? formatLatencyMs(agent.avgLatencyMs) : '暂无调用' }}</div>
            </div>
          </div>

          <div class="telemetry-note mt-16">
            <div>最近响应模型 {{ store.aiMetrics.value.lastResponseModel || '暂无响应' }}</div>
            <div>本次启动累计输入 {{ store.aiMetrics.value.inputTokens?.toLocaleString() ?? '—' }} Token · 输出 {{ store.aiMetrics.value.outputTokens?.toLocaleString() ?? '—' }} Token</div>
            <div>向量模型 {{ store.aiHealth.value.embeddingModel || '—' }} · 调用 {{ store.aiMetrics.value.embeddingCalls ?? '—' }} 次 · 降级 {{ store.aiMetrics.value.embeddingFallbacks ?? '—' }} 次</div>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.status-strip {
  padding: 14px 20px;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border-left: 3px solid var(--success);
}

.status-strip.strip-warn {
  border-left-color: var(--warning);
}

.status-strip.strip-danger {
  border-left-color: var(--danger);
}

.summary-card {
  background: #F8FAFF;
  border-style: dashed;
  border-color: #BFDBFE;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.strip-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 16px;
}

.strip-meta {
  font-size: 13px;
  color: var(--text-secondary);
}

.strip-meta strong {
  color: var(--text-primary);
  font-weight: 500;
}

.strip-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.error-banner {
  padding: 12px 16px;
  border-radius: 8px;
  background: var(--danger-bg);
  border: 1px solid var(--danger-border);
  color: var(--danger);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.agent-matrix {
  padding: 18px 20px;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(290px, 1fr));
  gap: 14px;
}

.agent-card {
  border: 1px solid var(--border);
  border-radius: 8px;
  padding: 14px 16px;
  background: var(--bg-card);
  transition: border-color 0.15s ease;
}

.agent-card:hover {
  border-color: #C9CDD4;
}

.agent-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.agent-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text-primary);
}

.agent-scene {
  font-size: 12px;
  color: var(--text-muted);
  margin-top: 2px;
}

.agent-desc {
  margin: 10px 0 12px;
  font-size: 12.5px;
  color: var(--text-secondary);
  line-height: 1.5;
  min-height: 36px;
}

.agent-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  padding-top: 10px;
  border-top: 1px solid var(--border-light);
}

.agent-m-label {
  font-size: 11px;
  color: var(--text-muted);
}

.agent-m-val {
  margin-top: 3px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--text-primary);
}

.latency-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.latency-row {
  display: grid;
  grid-template-columns: 98px 1fr 76px;
  align-items: center;
  gap: 12px;
}

.latency-name {
  font-size: 13px;
  color: var(--text-secondary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.latency-track {
  height: 8px;
  background: var(--bg-hover);
  border-radius: 4px;
  overflow: hidden;
}

.latency-fill {
  height: 100%;
  border-radius: 4px;
  background: var(--primary);
}

.latency-fill.mid {
  background: var(--warning);
}

.latency-fill.high {
  background: var(--danger);
}

.latency-val {
  text-align: right;
  font-size: 12.5px;
  color: var(--text-primary);
}

.telemetry-note {
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
  font-size: 12px;
  color: var(--text-muted);
  line-height: 1.55;
}
</style>
