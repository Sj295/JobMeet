<script setup lang="ts">
import { computed, ref } from 'vue'

export interface ChartSeries {
  key: string
  label: string
  color: string
  values: number[]
}

const props = withDefaults(
  defineProps<{
    labels: string[]
    series: ChartSeries[]
    height?: number
    unit?: string
  }>(),
  {
    height: 220,
    unit: ''
  }
)

const hoveredIdx = ref<number | null>(null)

const padding = { top: 18, right: 18, bottom: 28, left: 42 }
const width = 640

const maxVal = computed(() => {
  const all = props.series.flatMap((s) => s.values)
  const rawMax = Math.max(1, ...all)
  const magnitude = Math.pow(10, Math.floor(Math.log10(rawMax)))
  return Math.ceil(rawMax / magnitude) * magnitude
})

const yTicks = computed(() => {
  const steps = 4
  return Array.from({ length: steps + 1 }, (_, i) => Math.round((maxVal.value / steps) * (steps - i)))
})

const hitWidth = computed(() => {
  const usable = width - padding.left - padding.right
  if (props.labels.length <= 1) return usable
  return Math.max(14, usable / props.labels.length)
})

const labelStride = computed(() => {
  if (props.labels.length <= 9) return 1
  return Math.ceil(props.labels.length / 8)
})

function xAt(index: number): number {
  const usable = width - padding.left - padding.right
  if (props.labels.length <= 1) return padding.left + usable / 2
  return padding.left + (usable * index) / (props.labels.length - 1)
}

function yAt(value: number): number {
  const usable = props.height - padding.top - padding.bottom
  return padding.top + usable - (value / maxVal.value) * usable
}

function polylineFor(values: number[]): string {
  return values.map((v, i) => `${xAt(i).toFixed(1)},${yAt(v).toFixed(1)}`).join(' ')
}

function areaFor(values: number[]): string {
  if (!values.length) return ''
  const baseline = props.height - padding.bottom
  const points = values.map((v, i) => `${xAt(i).toFixed(1)},${yAt(v).toFixed(1)}`).join(' L ')
  return `M ${xAt(0).toFixed(1)},${baseline} L ${points} L ${xAt(values.length - 1).toFixed(1)},${baseline} Z`
}
</script>

<template>
  <div class="chart-wrap">
    <div v-if="!labels.length" class="chart-empty">暂无趋势数据</div>
    <template v-else>
      <div class="chart-legend">
        <span v-for="s in series" :key="s.key" class="legend-item">
          <span class="legend-dot" :style="{ background: s.color }" />
          <span>{{ s.label }}</span>
        </span>
      </div>

      <div class="chart-svg-box">
        <svg :viewBox="`0 0 ${width} ${height}`" class="chart-svg" @mouseleave="hoveredIdx = null">
          <!-- Horizontal gridlines -->
          <g v-for="(tick, idx) in yTicks" :key="idx">
            <line
              :x1="padding.left"
              :x2="width - padding.right"
              :y1="yAt(tick)"
              :y2="yAt(tick)"
              stroke="#E5E6EB"
              stroke-dasharray="3 3"
              stroke-width="1"
            />
            <text
              :x="padding.left - 8"
              :y="yAt(tick) + 4"
              text-anchor="end"
              fill="#86909C"
              font-size="11"
            >
              {{ tick }}
            </text>
          </g>

          <!-- Subtle area for first series -->
          <path
            v-if="series.length"
            :d="areaFor(series[0].values)"
            :fill="series[0].color"
            fill-opacity="0.06"
          />

          <!-- Lines & data points -->
          <g v-for="s in series" :key="s.key">
            <polyline
              fill="none"
              :stroke="s.color"
              stroke-width="2"
              stroke-linejoin="round"
              stroke-linecap="round"
              :points="polylineFor(s.values)"
            />
            <circle
              v-for="(v, i) in s.values"
              :key="i"
              :cx="xAt(i)"
              :cy="yAt(v)"
              :r="hoveredIdx === i ? 4.5 : 3"
              fill="#FFFFFF"
              :stroke="s.color"
              stroke-width="2"
            />
          </g>

          <!-- Vertical guide on hover -->
          <line
            v-if="hoveredIdx !== null"
            :x1="xAt(hoveredIdx)"
            :x2="xAt(hoveredIdx)"
            :y1="padding.top"
            :y2="height - padding.bottom"
            stroke="#C9CDD4"
            stroke-width="1"
          />

          <!-- X labels (auto-thinned when many dates) -->
          <text
            v-for="(lbl, i) in labels"
            v-show="i % labelStride === 0 || i === labels.length - 1"
            :key="i"
            :x="xAt(i)"
            :y="height - 8"
            text-anchor="middle"
            fill="#86909C"
            font-size="11"
          >
            {{ lbl }}
          </text>

          <!-- Dynamic hit areas -->
          <rect
            v-for="(_, i) in labels"
            :key="'hit-' + i"
            :x="Math.max(padding.left, xAt(i) - hitWidth / 2)"
            :y="padding.top"
            :width="hitWidth"
            :height="height - padding.top - padding.bottom"
            fill="transparent"
            style="cursor: pointer;"
            @mouseenter="hoveredIdx = i"
          />
        </svg>

        <div
          v-if="hoveredIdx !== null"
          class="chart-tooltip"
          :style="{ left: `${Math.min(72, Math.max(8, (xAt(hoveredIdx) / width) * 100 - 10))}%` }"
        >
          <div class="tooltip-date">{{ labels[hoveredIdx] }}</div>
          <div v-for="s in series" :key="s.key" class="tooltip-row">
            <span class="tooltip-name">
              <span class="legend-dot" :style="{ background: s.color }" />
              {{ s.label }}
            </span>
            <span class="tooltip-val">{{ s.values[hoveredIdx] }}{{ unit }}</span>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.chart-wrap {
  width: 100%;
}

.chart-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  margin-bottom: 10px;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-secondary);
}

.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
}

.chart-svg-box {
  position: relative;
  width: 100%;
}

.chart-svg {
  width: 100%;
  height: auto;
  display: block;
}

.chart-tooltip {
  position: absolute;
  top: 8px;
  min-width: 140px;
  padding: 8px 10px;
  background: var(--bg-card);
  border: 1px solid var(--border);
  border-radius: 8px;
  box-shadow: var(--shadow-popover);
  pointer-events: none;
  font-size: 12px;
}

.tooltip-date {
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 4px;
}

.tooltip-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  line-height: 1.6;
}

.tooltip-name {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  color: var(--text-secondary);
}

.tooltip-val {
  font-weight: 600;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}

.chart-empty {
  padding: 40px 16px;
  text-align: center;
  font-size: 13px;
  color: var(--text-muted);
}
</style>
