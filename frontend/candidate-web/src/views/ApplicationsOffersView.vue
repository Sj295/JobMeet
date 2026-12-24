<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseJsonObject } from '../api'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { ApplicationEventLog, JobApplication, JobOffer, MatchDetail } from '../types'
import {
  APPLICATION_PIPELINE_STEPS,
  formatDateTime,
  formatScore,
  getApplicationStatusMeta,
  getOfferStatusMeta,
  getRecommendationMeta,
  localizeOperator,
  sanitizeAiSummary
} from '../utils/format'

const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const store = useCandidateStore()

const activeFilter = ref<'ALL' | 'ACTIVE' | 'INTERVIEW' | 'OFFER' | 'CLOSED'>('ALL')
const respondingOfferId = ref<number | null>(null)
const declineConfirmOffer = ref<JobOffer | null>(null)

// Application detail drawer
const detailOpen = ref(false)
const detailApp = ref<JobApplication | null>(null)
const detailMatch = ref<MatchDetail | null>(null)
const detailLogs = ref<ApplicationEventLog[]>([])
const loadingLogs = ref(false)

const stats = computed(() => ({
  total: store.applications.value.length,
  interviewing: store.applications.value.filter(
    (a) => a.status === 'INTERVIEW_INVITED' || a.status === 'AI_INTERVIEWING'
  ).length,
  pendingOffers: store.offers.value.filter((o) => o.status === 'SENT').length,
  hired: store.applications.value.filter((a) => a.status === 'HIRED').length
}))

const filteredApps = computed(() =>
  store.applications.value.filter((app) => {
    if (activeFilter.value === 'ALL') return true
    if (activeFilter.value === 'INTERVIEW') {
      return app.status === 'INTERVIEW_INVITED' || app.status === 'AI_INTERVIEWING' || app.status === 'EVALUATED'
    }
    if (activeFilter.value === 'OFFER') {
      return app.status === 'OFFER_SENT' || app.status === 'HIRED'
    }
    if (activeFilter.value === 'CLOSED') {
      return app.status === 'HIRED' || app.status === 'REJECTED'
    }
    return app.status !== 'HIRED' && app.status !== 'REJECTED'
  })
)

async function openAppDetail(app: JobApplication) {
  const targetId = app.id
  detailApp.value = app
  detailMatch.value = parseJsonObject<MatchDetail>(app.matchDetailJson)
  detailLogs.value = []
  detailOpen.value = true
  loadingLogs.value = true
  try {
    const logs = await store.fetchApplicationLogs(app.id)
    if (detailApp.value?.id === targetId) detailLogs.value = logs
  } catch {
    if (detailApp.value?.id === targetId) detailLogs.value = []
  } finally {
    if (detailApp.value?.id === targetId) loadingLogs.value = false
  }
}

async function handleRespondOffer(offer: JobOffer, action: 'ACCEPT' | 'DECLINE') {
  respondingOfferId.value = offer.id
  try {
    await store.respondOffer(offer, action)
    declineConfirmOffer.value = null
  } catch (e: any) {
    store.showToast(`Offer 操作失败：${e.message}`, 'error')
  } finally {
    respondingOfferId.value = null
  }
}
</script>

<template>
  <div>
    <div v-if="!props.embedded" class="page-header">
      <div>
        <h1 class="page-title">投递进展与 Offer</h1>
        <p class="page-subtitle">实时追踪每一份投递的审核进度、AI 匹配归因、面试安排与 Offer 确认。</p>
      </div>
    </div>

    <div v-if="!store.loggedIn.value" class="card empty-state">
      <Icon name="briefcase" :size="34" />
      <div class="empty-state-title">登录后查看投递进展与收到的 Offer</div>
      <p class="empty-state-desc">随时掌握投递状态流转、AI 面试邀约与正式录用通知。</p>
      <button type="button" class="btn btn-primary" style="margin-top: 14px;" @click="store.openAuthModal('login')">
        立即登录 / 注册
      </button>
    </div>

    <template v-else>
      <!-- Summary KPI Strip (only when standalone, hidden when embedded under ProfileCenter stats) -->
      <div v-if="!props.embedded" class="kpi-strip">
        <div class="card kpi-mini">
          <div class="text-xs text-muted">累计投递</div>
          <div class="kpi-mini-val td-num">{{ stats.total }}</div>
        </div>
        <div class="card kpi-mini">
          <div class="text-xs text-muted">面试进行中</div>
          <div class="kpi-mini-val td-num" style="color: var(--warning);">{{ stats.interviewing }}</div>
        </div>
        <div class="card kpi-mini">
          <div class="text-xs text-muted">待确认 Offer</div>
          <div class="kpi-mini-val td-num" style="color: var(--primary);">{{ stats.pendingOffers }}</div>
        </div>
        <div class="card kpi-mini">
          <div class="text-xs text-muted">已确认入职</div>
          <div class="kpi-mini-val td-num" style="color: var(--success);">{{ stats.hired }}</div>
        </div>
      </div>

      <!-- Received Offers -->
      <div v-if="store.offers.value.length" class="card card-padded offer-section">
        <div class="flex-between" style="margin-bottom: 14px;">
          <div>
            <h2 class="section-title">收到的正式 Offer ({{ store.offers.value.length }})</h2>
            <p class="section-subtitle">请核对薪资方案与入职日期后及时确认</p>
          </div>
        </div>

        <div class="offer-list">
          <div v-for="of in store.offers.value" :key="of.id" class="offer-item">
            <div class="offer-top">
              <div>
                <div class="offer-title">{{ of.companyName }} · {{ of.jobTitle }}</div>
                <div class="offer-pkg td-num">
                  {{ of.salaryMonthlyK }}K × {{ of.monthsPerYear }} 薪 · 预计入职 {{ of.onboardDate }}
                </div>
              </div>
              <span class="status-pill" :class="getOfferStatusMeta(of.status).tone">
                <span class="status-dot" />
                <span>{{ getOfferStatusMeta(of.status).label }}</span>
              </span>
            </div>

            <p v-if="of.offerLetter" class="offer-letter">{{ of.offerLetter }}</p>

            <div v-if="of.status === 'SENT'" class="offer-actions">
              <button
                type="button"
                class="btn btn-sm btn-primary"
                :disabled="respondingOfferId === of.id"
                @click="handleRespondOffer(of, 'ACCEPT')"
              >
                <Icon name="check-circle" :size="14" />
                <span>{{ respondingOfferId === of.id ? '确认中...' : '接受 Offer 并入职' }}</span>
              </button>
              <button
                type="button"
                class="btn btn-sm btn-danger-outline"
                :disabled="respondingOfferId === of.id"
                @click="declineConfirmOffer = of"
              >
                婉拒该 Offer
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- Applications Card -->
      <div class="card">
        <div class="status-tabs" style="padding: 0 16px;">
          <button
            v-for="t in [
              { key: 'ALL', label: '全部投递' },
              { key: 'ACTIVE', label: '进行中' },
              { key: 'INTERVIEW', label: '面试阶段' },
              { key: 'OFFER', label: 'Offer / 入职' },
              { key: 'CLOSED', label: '已结束' }
            ]"
            :key="t.key"
            type="button"
            class="status-tab"
            :class="{ active: activeFilter === t.key }"
            @click="activeFilter = t.key as any"
          >
            {{ t.label }}
          </button>
        </div>

        <div v-if="!filteredApps.length" class="empty-state">
          <Icon name="inbox" :size="30" />
          <div class="empty-state-title">当前分类暂无投递记录</div>
          <p class="empty-state-desc">去职位搜索页发现心仪岗位并一键投递吧。</p>
          <button type="button" class="btn btn-sm btn-primary" style="margin-top: 12px;" @click="store.navigate('jobs')">
            去逛职位
          </button>
        </div>

        <div v-else class="app-list">
          <div v-for="app in filteredApps" :key="app.id" class="app-item">
            <div class="app-top">
              <div>
                <div class="app-title">{{ app.jobTitle }}</div>
                <div class="text-xs text-muted" style="margin-top: 3px;">
                  投递编号 #{{ app.id }} · 更新于 {{ formatDateTime(app.updatedAt || app.createdAt, true) }}
                </div>
              </div>
              <div class="app-badges">
                <span v-if="app.matchScore != null" class="tag tag-primary td-num">
                  AI 匹配度 {{ formatScore(app.matchScore) }} 分
                </span>
                <span class="status-pill" :class="getApplicationStatusMeta(app.status).tone">
                  <span class="status-dot" />
                  <span>{{ getApplicationStatusMeta(app.status).label }}</span>
                </span>
              </div>
            </div>

            <!-- Visual Progress Steps -->
            <div v-if="app.status !== 'REJECTED'" class="mini-steps">
              <div
                v-for="(s, idx) in APPLICATION_PIPELINE_STEPS"
                :key="s.key"
                class="mini-step"
                :class="{
                  done: idx <= (getApplicationStatusMeta(app.status).step ?? 0),
                  current: idx === (getApplicationStatusMeta(app.status).step ?? 0)
                }"
              >
                <span class="mini-dot" />
                <span class="mini-label">{{ s.label }}</span>
              </div>
            </div>

            <div class="app-actions">
              <button
                v-if="app.status === 'INTERVIEW_INVITED' || app.status === 'AI_INTERVIEWING'"
                type="button"
                class="btn btn-sm btn-primary"
                @click="store.jumpToInterviewByAppId(app.id)"
              >
                <Icon name="mic" :size="14" />
                <span>{{ app.status === 'INTERVIEW_INVITED' ? '进入 AI 面试' : '继续 AI 面试' }}</span>
              </button>
              <button type="button" class="btn btn-sm" @click="openAppDetail(app)">
                查看匹配详情与日志
              </button>
            </div>
          </div>
        </div>
      </div>
    </template>

    <!-- Application Detail Drawer -->
    <Drawer
      :open="detailOpen"
      :width="520"
      :title="detailApp?.jobTitle || '投递详情'"
      :subtitle="detailApp ? `投递编号 #${detailApp.id} · ${getApplicationStatusMeta(detailApp.status).label}` : ''"
      @close="detailOpen = false"
    >
      <template v-if="detailApp">
        <div v-if="detailMatch" class="detail-section">
          <div class="detail-title">AI 人岗匹配评估</div>
          <div class="match-card">
            <div class="flex-between">
              <div>
                <span class="match-score td-num">{{ formatScore(detailApp.matchScore ?? detailMatch.overallScore ?? 0) }}</span>
                <span class="text-xs text-muted"> / 100 分</span>
              </div>
              <span v-if="detailMatch.recommendation" class="status-pill" :class="getRecommendationMeta(detailMatch.recommendation).tone">
                <span class="status-dot" />
                <span>{{ getRecommendationMeta(detailMatch.recommendation).label }}</span>
              </span>
            </div>
            <p v-if="detailMatch.summary" class="text-sm text-secondary" style="margin: 8px 0 0;">
              {{ sanitizeAiSummary(detailMatch.summary) }}
            </p>
            <div v-if="detailMatch.matchedSkills?.length" class="skill-row">
              <span class="text-xs text-muted">命中技能：</span>
              <span v-for="s in detailMatch.matchedSkills" :key="s" class="tag tag-success">{{ s }}</span>
            </div>
            <div v-if="detailMatch.missingSkills?.length" class="skill-row">
              <span class="text-xs text-muted">待补充技能：</span>
              <span v-for="s in detailMatch.missingSkills" :key="s" class="tag tag-warning">{{ s }}</span>
            </div>
            <div v-if="detailMatch.strengths?.length" class="text-xs" style="color: var(--success); margin-top: 8px;">
              优势：{{ detailMatch.strengths.join('；') }}
            </div>
            <div v-if="detailMatch.gaps?.length" class="text-xs" style="color: var(--warning); margin-top: 4px;">
              差距：{{ detailMatch.gaps.join('；') }}
            </div>
          </div>
        </div>

        <div class="detail-section">
          <div class="detail-title">状态流转时间线</div>
          <div v-if="loadingLogs" class="text-xs text-muted">正在加载流转日志...</div>
          <div v-else-if="!detailLogs.length" class="text-xs text-muted">暂无详细状态日志</div>
          <div v-else class="timeline">
            <div v-for="lg in detailLogs" :key="lg.id" class="tl-item">
              <div class="tl-dot" />
              <div class="tl-body">
                <div class="tl-head">
                  <strong>{{ getApplicationStatusMeta(lg.toStatus).label }}</strong>
                  <span class="text-xs text-muted td-num">{{ formatDateTime(lg.createdAt, true) }}</span>
                </div>
                <div class="text-xs text-secondary" style="margin-top: 2px;">
                  {{ lg.remark || '状态已更新' }} · 操作方：{{ localizeOperator(lg.operator) }}
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>

      <template #footer>
        <button type="button" class="btn btn-primary" @click="detailOpen = false">关闭</button>
      </template>
    </Drawer>

    <!-- Decline Offer Confirmation -->
    <ConfirmDialog
      :open="Boolean(declineConfirmOffer)"
      title="确认婉拒该 Offer？"
      :message="declineConfirmOffer ? `婉拒「${declineConfirmOffer.companyName} · ${declineConfirmOffer.jobTitle}」的录用通知后，对应投递将流转为结束状态且无法撤回。` : ''"
      confirm-text="确认婉拒"
      danger
      :loading="Boolean(declineConfirmOffer && respondingOfferId === declineConfirmOffer.id)"
      @cancel="declineConfirmOffer = null"
      @confirm="declineConfirmOffer && handleRespondOffer(declineConfirmOffer, 'DECLINE')"
    />
  </div>
</template>

<style scoped>
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 16px;
}

.kpi-mini {
  padding: 14px 16px;
}

.kpi-mini-val {
  margin-top: 6px;
  font-size: 24px;
  font-weight: 700;
  color: var(--text-primary);
}

.offer-section {
  margin-bottom: 16px;
  border-color: var(--primary-border);
  background: linear-gradient(180deg, #F6FFFE 0%, #FFFFFF 100%);
}

.offer-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.offer-item {
  padding: 14px 16px;
  border-radius: 8px;
  background: var(--bg-card);
  border: 1px solid var(--border);
}

.offer-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.offer-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.offer-pkg {
  margin-top: 4px;
  font-size: 14px;
  font-weight: 600;
  color: var(--primary-hover);
}

.offer-letter {
  margin: 10px 0 0;
  padding: 10px 12px;
  border-radius: 6px;
  background: var(--bg-subtle);
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
}

.offer-actions {
  margin-top: 12px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.app-list {
  display: flex;
  flex-direction: column;
}

.app-item {
  padding: 16px 20px;
  border-bottom: 1px solid var(--border-light);
}

.app-item:last-child {
  border-bottom: none;
}

.app-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.app-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.app-badges {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.mini-steps {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 4px;
  margin-top: 14px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--bg-subtle);
}

.mini-step {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  color: var(--text-muted);
}

.mini-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #D1D5DB;
  flex-shrink: 0;
}

.mini-step.done {
  color: var(--primary-hover);
}

.mini-step.done .mini-dot {
  background: var(--primary);
}

.mini-step.current {
  font-weight: 600;
}

.app-actions {
  margin-top: 12px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.detail-section {
  margin-bottom: 20px;
}

.detail-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 10px;
}

.match-card {
  padding: 14px;
  border-radius: 8px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
}

.match-score {
  font-size: 24px;
  font-weight: 700;
  color: var(--primary-hover);
}

.skill-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-top: 8px;
}

.timeline {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.tl-item {
  display: flex;
  gap: 10px;
  align-items: flex-start;
}

.tl-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--primary);
  margin-top: 6px;
  flex-shrink: 0;
}

.tl-body {
  flex: 1;
  min-width: 0;
}

.tl-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 13.5px;
}

@media (max-width: 768px) {
  .kpi-strip {
    grid-template-columns: repeat(2, 1fr);
  }
  .app-item {
    padding: 14px;
  }
  .app-top {
    flex-direction: column;
  }
  .mini-steps {
    grid-template-columns: repeat(4, minmax(0, 1fr));
    row-gap: 6px;
  }
}
</style>
