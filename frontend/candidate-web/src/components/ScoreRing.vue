<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    score: number
    size?: number
    label?: string
  }>(),
  {
    size: 88,
    label: '综合评分'
  }
)

const clamped = computed(() => Math.max(0, Math.min(100, Math.round((props.score || 0) * 10) / 10)))
const displayScore = computed(() =>
  Number.isInteger(clamped.value) ? String(clamped.value) : clamped.value.toFixed(1)
)
const radius = 36
const circumference = 2 * Math.PI * radius
const dashOffset = computed(() => circumference * (1 - clamped.value / 100))

const strokeColor = computed(() => {
  if (clamped.value >= 80) return '#2563EB'
  if (clamped.value >= 60) return '#D97706'
  return '#DC2626'
})
</script>

<template>
  <div class="score-ring" :style="{ width: `${size}px`, height: `${size}px` }">
    <svg viewBox="0 0 88 88" class="ring-svg">
      <circle cx="44" cy="44" :r="radius" fill="none" stroke="#E5E6EB" stroke-width="7" />
      <circle
        cx="44"
        cy="44"
        :r="radius"
        fill="none"
        :stroke="strokeColor"
        stroke-width="7"
        stroke-linecap="round"
        :stroke-dasharray="circumference"
        :stroke-dashoffset="dashOffset"
        transform="rotate(-90 44 44)"
      />
    </svg>
    <div class="ring-center">
      <div class="ring-num td-num" :style="{ color: strokeColor }">{{ displayScore }}</div>
      <div class="ring-lbl">{{ label }}</div>
    </div>
  </div>
</template>

<style scoped>
.score-ring {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ring-svg {
  width: 100%;
  height: 100%;
}

.ring-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}

.ring-num {
  font-size: 22px;
  font-weight: 700;
  line-height: 1.1;
}

.ring-lbl {
  font-size: 10.5px;
  color: var(--text-muted);
  margin-top: 2px;
}
</style>
