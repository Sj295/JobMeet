<script setup lang="ts">
import { computed, ref } from 'vue'
import Icon from '../components/Icon.vue'
import { AGENT_CATALOG, useAdminStore } from '../composables/useAdminStore'

const store = useAdminStore()
const checking = ref(false)

async function handleRecheck() {
  checking.value = true
  try {
    const ok = await store.refreshAiOnly()
    if (ok) store.showToast('已完成智能体健康重新检测', 'success')
  } finally {
    checking.value = false
  }
}

const agentFallbacks = computed(() => {
  const map = store.aiMetrics.value.agents || {}
  const keys = Object.keys(AGENT_CATALOG)
  return keys.map((key) => {
    const stat = map[key] || { calls: 0, fallbacks: 0, avgLatencyMs: 0 }
    const rate = stat.calls > 0 ? ((stat.fallbacks / stat.calls) * 100).toFixed(1) : '0.0'
    return {
      key,
      label: AGENT_CATALOG[key].label,
      scene: AGENT_CATALOG[key].scene,
      calls: stat.calls,
      fallbacks: stat.fallbacks,
      rate: Number(rate),
      avgLatencyMs: stat.avgLatencyMs
    }
  })
})

const dailyFallbackRows = computed(() =>
  [...store.funnelDaily.value]
    .sort((a, b) => (b.metricDate || '').localeCompare(a.metricDate || ''))
    .map((d) => {
      const rate = d.aiCallsTotal > 0 ? Number(((d.aiFallbackCount / d.aiCallsTotal) * 100).toFixed(2)) : 0
      return { ...d, rate }
    })
)

const totalDailyFallbacks = computed(() =>
  store.funnelDaily.value.reduce((acc, d) => acc + (d.aiFallbackCount || 0), 0)
)
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">服务降级记录</h1>
        <p class="page-subtitle">追踪智能服务规则兜底触发记录与模型调用异常，保障主流程高可用。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn" @click="store.setMenu('system-settings')">
          <Icon name="settings" :size="15" />
          <span>告警阈值设置</span>
        </button>
        <button type="button" class="btn" @click="store.setMenu('ai-monitor')">
          <Icon name="cpu" :size="15" />
          <span>返回智能体监控</span>
        </button>
        <button type="button" class="btn btn-primary" :disabled="checking" @click="handleRecheck">
          <Icon name="refresh" :size="15" :class="{ spin: checking }" />
          <span>{{ checking ? '检测中...' : '重新检测' }}</span>
        </button>
      </div>
    </div>

    <div class="kpi-grid kpi-grid-3">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">当前服务模式</div>
          <div class="kpi-value-row">
            <span class="kpi-value" style="font-size: 22px;">
              {{ store.aiHealth.value.status !== 'UP' ? '服务离线' : store.aiHealth.value.mode === 'llm' ? '大模型推理' : '规则兜底' }}
            </span>
          </div>
          <div class="kpi-meta">
            <span>运行状态：{{ store.aiHealth.value.status === 'UP' ? '在线' : '需排查' }}</span>
          </div>
        </div>
        <div class="kpi-icon-box" :class="store.aiHealth.value.mode === 'llm' ? 'success' : 'warning'">
          <Icon name="shield" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">本次启动降级次数</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ store.aiMetrics.value.fallbackCalls }}</span>
            <span class="kpi-unit">次</span>
          </div>
          <div class="kpi-meta">
            <span>实时降级率 {{ ((store.aiMetrics.value.fallbackRate || 0) * 100).toFixed(1) }}%</span>
          </div>
        </div>
        <div class="kpi-icon-box warning"><Icon name="alert-triangle" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">周期历史降级总计</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ totalDailyFallbacks }}</span>
            <span class="kpi-unit">次</span>
          </div>
          <div class="kpi-meta">
            <span>统计周期 {{ store.funnelDaily.value.length }} 天 · 均已平滑兜底</span>
          </div>
        </div>
        <div class="kpi-icon-box info"><Icon name="activity" :size="18" /></div>
      </div>
    </div>

    <!-- 最近异常详情 -->
    <div class="card card-padded mb-20">
      <div class="flex-between">
        <div>
          <h2 class="section-title">最近模型异常诊断</h2>
          <div class="section-subtitle">当外部模型接口超时或返回异常时，系统自动切换至本地规则引擎并返回完整业务结果</div>
        </div>
        <span
          class="status-pill"
          :class="
            store.aiHealth.value.lastLlmError
              ? 'danger'
              : store.aiHealth.value.mode === 'llm'
              ? 'success'
              : 'warning'
          "
        >
          <span class="status-dot" />
          <span>
            {{
              store.aiHealth.value.status !== 'UP'
                ? 'AI 服务离线'
                : store.aiHealth.value.lastLlmError
                ? '存在模型异常记录'
                : store.aiHealth.value.mode === 'llm'
                ? '大模型通道正常'
                : '当前处于规则兜底模式'
            }}
          </span>
        </span>
      </div>

      <div v-if="store.aiHealth.value.status !== 'UP'" class="err-detail mt-12">
        Python AI 服务当前不可达，请检查 8200 端口运行状态及 Gateway 代理连通性。
      </div>
      <div v-else-if="store.aiHealth.value.lastLlmError" class="err-detail mt-12">
        {{ store.aiHealth.value.lastLlmError }}
      </div>
      <div v-else-if="store.aiHealth.value.mode !== 'llm'" class="warn-detail mt-12">
        当前未配置外部大模型 API Key 或主动运行于确定性规则兜底模式，所有智能体调用均平滑交由本地规则引擎处理，未发生未捕获异常错误栈。
      </div>
      <div v-else class="ok-detail mt-12">
        当前外部大模型通道通信正常，未捕获最近一次异常错误栈。
      </div>
    </div>

    <!-- 按智能体降级统计 & 按日降级台账 -->
    <div class="grid-2">
      <div class="card">
        <div class="card-section-header">
          <h2 class="section-title">各智能体实时降级明细</h2>
        </div>
        <div class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>智能体</th>
                <th>调用次数</th>
                <th>降级次数</th>
                <th>降级占比</th>
                <th>状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in agentFallbacks" :key="row.key">
                <td>
                  <div style="font-weight: 500;">{{ row.label }}</div>
                  <div class="text-xs text-muted">{{ row.scene }}</div>
                </td>
                <td class="td-num">{{ row.calls }}</td>
                <td class="td-num">{{ row.fallbacks }}</td>
                <td class="td-num">{{ row.rate.toFixed(1) }}%</td>
                <td>
                  <span
                    class="status-pill"
                    :class="
                      row.rate >= store.settings.value.fallbackAlertThreshold
                        ? 'danger'
                        : row.fallbacks > 0
                        ? 'warning'
                        : 'success'
                    "
                  >
                    <span class="status-dot" />
                    <span>{{ row.fallbacks > 0 ? '触发过兜底' : '无降级' }}</span>
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="card">
        <div class="card-section-header">
          <h2 class="section-title">按日降级汇总台账</h2>
        </div>
        <div v-if="!dailyFallbackRows.length" class="empty-state">
          <p class="empty-state-desc">暂无按日统计台账</p>
        </div>
        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>统计日期</th>
                <th>总调用量</th>
                <th>降级次数</th>
                <th>降级率</th>
                <th>健康评估</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="d in dailyFallbackRows" :key="d.metricDate">
                <td class="td-num">{{ d.metricDate }}</td>
                <td class="td-num">{{ d.aiCallsTotal }}</td>
                <td class="td-num">{{ d.aiFallbackCount }}</td>
                <td class="td-num">{{ d.rate }}%</td>
                <td>
                  <span
                    class="status-pill"
                    :class="d.rate >= store.settings.value.fallbackAlertThreshold ? 'danger' : d.rate > 2 ? 'warning' : 'success'"
                  >
                    <span class="status-dot" />
                    <span>{{ d.rate >= store.settings.value.fallbackAlertThreshold ? '超出阈值' : d.rate > 2 ? '轻微波动' : '稳定' }}</span>
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.err-detail {
  padding: 12px 14px;
  border-radius: 6px;
  background: var(--danger-bg);
  border: 1px solid var(--danger-border);
  color: var(--danger);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 12.5px;
  word-break: break-all;
}

.ok-detail {
  padding: 12px 14px;
  border-radius: 6px;
  background: var(--success-bg);
  border: 1px solid var(--success-border);
  color: #15803D;
  font-size: 13px;
}

.warn-detail {
  padding: 12px 14px;
  border-radius: 6px;
  background: var(--warning-bg);
  border: 1px solid var(--warning-border);
  color: #B45309;
  font-size: 13px;
  line-height: 1.55;
}
</style>
