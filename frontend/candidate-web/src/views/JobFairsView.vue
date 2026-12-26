<script setup lang="ts">
import { computed, ref } from 'vue'
import Icon from '../components/Icon.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { JobFair } from '../types'
import { formatDateTime, getFairModeLabel, getFairStatusMeta } from '../utils/format'

const store = useCandidateStore()
const modeFilter = ref<'ALL' | 'ONLINE' | 'OFFLINE' | 'HYBRID'>('ALL')
const registeringId = ref<number | null>(null)

const filteredFairs = computed(() =>
  store.jobfairs.value.filter((f) => modeFilter.value === 'ALL' || f.mode === modeFilter.value)
)

async function handleRegister(fair: JobFair) {
  if (!store.loggedIn.value) {
    store.requireAuth(() => handleRegister(fair), '请先登录求职者账号后再报名招聘会')
    return
  }
  registeringId.value = fair.id
  try {
    await store.registerJobFair(fair)
  } catch (e: any) {
    store.showToast(`报名失败：${e.message}`, 'error')
  } finally {
    registeringId.value = null
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">专场招聘会</h1>
        <p class="page-subtitle">汇聚优质企业与重点行业专场，支持线上直播直聊与线下双选会一键报名。</p>
      </div>
      <div class="page-actions">
        <select v-model="modeFilter" class="select" style="width: 140px; height: 34px; font-size: 13px;">
          <option value="ALL">全部举办形式</option>
          <option value="ONLINE">线上专场</option>
          <option value="OFFLINE">线下专场</option>
          <option value="HYBRID">线上 + 线下</option>
        </select>
      </div>
    </div>

    <div v-if="store.loadingJobFairs.value" class="fair-grid">
      <div v-for="i in 2" :key="i" class="card card-padded">
        <div class="skeleton" style="height: 22px; width: 55%; margin-bottom: 10px;" />
        <div class="skeleton" style="height: 44px; width: 100%;" />
      </div>
    </div>

    <div v-else-if="!filteredFairs.length" class="card empty-state">
      <Icon name="calendar" :size="32" />
      <div class="empty-state-title">暂无符合条件的专场招聘会</div>
      <p class="empty-state-desc">平台将定期发布行业专场活动，敬请关注。</p>
    </div>

    <div v-else class="fair-grid">
      <article v-for="f in filteredFairs" :key="f.id" class="card fair-card">
        <div class="fair-top">
          <div class="flex-center" style="flex-wrap: wrap;">
            <span class="tag tag-primary">{{ getFairModeLabel(f.mode) }}</span>
            <span class="status-pill" :class="getFairStatusMeta(f.status).tone">
              <span class="status-dot" />
              <span>{{ getFairStatusMeta(f.status).label }}</span>
            </span>
          </div>
          <span class="text-xs text-muted">{{ f.city }}</span>
        </div>

        <h2 class="fair-title">{{ f.title }}</h2>
        <div class="fair-theme">{{ f.theme }}</div>

        <div class="fair-time">
          <Icon name="clock" :size="14" />
          <span class="td-num">
            {{ formatDateTime(f.startTime, true) }} ~ {{ formatDateTime(f.endTime, true) }}
          </span>
        </div>

        <div v-if="f.address" class="fair-time">{{ f.address }}</div>
        <div v-if="f.registrationDeadline" class="fair-time">报名截止 {{ formatDateTime(f.registrationDeadline, true) }}</div>
        <p v-if="f.description" class="fair-desc">{{ f.description }}</p>

        <div class="fair-foot">
          <span v-if="store.registeredFairIdSet.value.has(f.id)" class="status-pill success">
            <Icon name="check" :size="13" />
            <span>已报名参加</span>
          </span>
          <button
            v-else
            type="button"
            class="btn btn-sm btn-primary"
            :disabled="registeringId === f.id || f.status === 'ENDED' || f.registrationClosed"
            @click="handleRegister(f)"
          >
            {{ f.status === 'ENDED' ? '活动已结束' : f.registrationClosed ? '报名已截止' : registeringId === f.id ? '报名中...' : '一键报名参加' }}
          </button>
        </div>
      </article>
    </div>
  </div>
</template>

<style scoped>
.fair-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.fair-card {
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
}

.fair-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.fair-title {
  margin: 12px 0 4px;
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}

.fair-theme {
  font-size: 13px;
  color: var(--primary-hover);
  font-weight: 500;
}

.fair-time {
  margin-top: 10px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--text-secondary);
}

.fair-desc {
  margin: 10px 0 0;
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
  flex: 1;
}

.fair-foot {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 768px) {
  .fair-grid {
    grid-template-columns: 1fr;
  }
  .fair-card {
    padding: 14px;
  }
}
</style>
