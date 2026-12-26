<script setup lang="ts">
import { computed, ref } from 'vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { JobFair } from '../types'
import { formatDateTime, getFairModeLabel, getFairStatusMeta } from '../utils/format'

const store = useRecruiterStore()
const tab = ref<'available' | 'joined'>('available')
const registeringId = ref<number | null>(null)
const detailOpen = ref(false)
const detailFair = ref<JobFair | null>(null)

function openDetail(fair: JobFair) {
  detailFair.value = fair
  detailOpen.value = true
}

const displayedFairs = computed(() =>
  store.jobfairs.value.filter((f) => {
    const joined = Boolean(store.myFairRegMap.value[f.id])
    return tab.value === 'joined' ? joined : true
  })
)

async function handleJoin(fair: JobFair) {
  registeringId.value = fair.id
  try {
    await store.registerCompanyForFair(fair)
  } catch (e: any) {
    store.showToast(`参展报名失败：${e.message}`, 'error')
  } finally {
    registeringId.value = null
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">招聘会参展</h1>
        <p class="page-subtitle">申请参加线上或线下招聘会。需要审核的场次将在审核通过后分配展位。</p>
      </div>
    </div>

    <div class="card">
      <div class="status-tabs" style="border-top: none;">
        <button type="button" class="status-tab" :class="{ active: tab === 'available' }" @click="tab = 'available'">
          全部专场活动 ({{ store.jobfairs.value.length }})
        </button>
        <button type="button" class="status-tab" :class="{ active: tab === 'joined' }" @click="tab = 'joined'">
          已参展活动 ({{ store.myFairRegistrations.value.length }})
        </button>
      </div>

      <div v-if="!displayedFairs.length" class="empty-state">
        <Icon name="calendar" :size="32" />
        <div class="empty-state-title">{{ tab === 'joined' ? '暂未报名任何招聘会' : '暂无开放中的招聘会' }}</div>
      </div>

      <div v-else class="fair-grid">
        <article v-for="f in displayedFairs" :key="f.id" class="fair-card">
          <div class="flex-between">
            <div class="flex-center">
              <span class="tag tag-primary">{{ getFairModeLabel(f.mode) }}</span>
              <span class="status-pill" :class="getFairStatusMeta(f.status).tone">
                <span class="status-dot" />
                <span>{{ getFairStatusMeta(f.status).label }}</span>
              </span>
            </div>
            <span class="text-xs text-muted">{{ f.city }}</span>
          </div>

          <h3 style="margin: 10px 0 4px; font-size: 15.5px;">{{ f.title }}</h3>
          <div class="text-xs" style="color: var(--primary); font-weight: 500;">{{ f.theme }}</div>
          <div class="text-xs text-muted td-num" style="margin-top: 8px;">
            时间：{{ formatDateTime(f.startTime) }} ~ {{ formatDateTime(f.endTime) }}
          </div>
          <p v-if="f.description" class="text-xs text-secondary" style="margin: 8px 0 0; line-height: 1.6; flex: 1;">
            {{ f.description }}
          </p>

          <div class="fair-foot">
            <button type="button" class="link-btn secondary" @click="openDetail(f)">活动详情</button>
            <template v-if="store.myFairRegMap.value[f.id]">
              <span class="status-pill success">
                <span class="status-dot" />
                <span v-if="store.myFairRegMap.value[f.id].reviewStatus === 'PENDING'">待审核</span>
                <span v-else-if="store.myFairRegMap.value[f.id].reviewStatus === 'REJECTED'">已驳回</span>
                <span v-else>已参展{{ store.myFairRegMap.value[f.id].boothNo ? ` · 展位 ${store.myFairRegMap.value[f.id].boothNo}` : '' }}</span>
              </span>
            </template>
            <button
              v-else
              type="button"
              class="btn btn-sm btn-primary"
              :disabled="registeringId === f.id || f.status === 'ENDED' || f.registrationClosed"
              @click="handleJoin(f)"
            >
              {{ f.status === 'ENDED' ? '已结束' : f.registrationClosed ? '报名已截止' : registeringId === f.id ? '申请中...' : '申请企业参展' }}
            </button>
          </div>
        </article>
      </div>
    </div>

    <Drawer
      :open="detailOpen"
      :width="500"
      :title="detailFair?.title || '招聘会详情'"
      :subtitle="detailFair ? `${getFairModeLabel(detailFair.mode)} · ${detailFair.city}` : ''"
      @close="detailOpen = false"
    >
      <template v-if="detailFair">
        <div class="kv-grid mb-16">
          <div><div class="kv-label">活动主题</div><div class="kv-value">{{ detailFair.theme }}</div></div>
          <div>
            <div class="kv-label">活动状态</div>
            <div class="kv-value">
              <span class="status-pill" :class="getFairStatusMeta(detailFair.status).tone">
                <span class="status-dot" />
                <span>{{ getFairStatusMeta(detailFair.status).label }}</span>
              </span>
            </div>
          </div>
          <div v-if="detailFair.address" class="kv-item-full">{{ detailFair.address }}</div>
          <div v-if="detailFair.registrationDeadline" class="kv-item-full">报名截止 {{ formatDateTime(detailFair.registrationDeadline) }}</div>
          <div class="kv-item-full">
            <div class="kv-label">举办时间</div>
            <div class="kv-value td-num">{{ formatDateTime(detailFair.startTime) }} ~ {{ formatDateTime(detailFair.endTime) }}</div>
          </div>
          <div class="kv-item-full">
            <div class="kv-label">活动介绍</div>
            <div class="kv-value text-secondary">{{ detailFair.description || '暂无详细介绍' }}</div>
          </div>
        </div>
      </template>
      <template #footer>
        <button type="button" class="btn" @click="detailOpen = false">关闭</button>
        <button
          v-if="detailFair && !store.myFairRegMap.value[detailFair.id] && detailFair.status !== 'ENDED' && !detailFair.registrationClosed"
          type="button"
          class="btn btn-primary"
          :disabled="registeringId === detailFair.id"
          @click="handleJoin(detailFair)"
        >
          申请企业参展
        </button>
      </template>
    </Drawer>
  </div>
</template>

<style scoped>
.fair-grid { padding: 18px 20px; display: grid; grid-template-columns: repeat(auto-fill, minmax(320px, 1fr)); gap: 14px; }
.fair-card { padding: 16px; border: 1px solid var(--border); border-radius: 8px; display: flex; flex-direction: column; }
.fair-foot { margin-top: 14px; padding-top: 10px; border-top: 1px solid var(--border-light); display: flex; align-items: center; justify-content: space-between; }
</style>
