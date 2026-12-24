<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { parseJsonArray } from '../api'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { COMPLIANCE_RULES, formatDateTime, scanJobCompliance, useAdminStore } from '../composables/useAdminStore'
import type { JobPosting } from '../types'

const store = useAdminStore()

const filter = reactive({
  keyword: '',
  status: 'ALL',
  city: 'ALL',
  compliance: 'ALL'
})

const selectedIds = ref<number[]>([])
const busyId = ref<number | null>(null)
const batchBusy = ref(false)

const detailDrawerOpen = ref(false)
const detailJob = ref<JobPosting | null>(null)
const auditRemark = ref('')

const confirmReject = ref<{
  mode: 'single' | 'batch'
  job?: JobPosting
  fromDrawer?: boolean
} | null>(null)

const cities = computed(() => Array.from(new Set(store.jobs.value.map((j) => j.city).filter(Boolean))))

// Precompute compliance scan map once per jobs/settings update instead of calling repeatedly in template
const complianceMap = computed(() => {
  const auto = store.settings.value.autoComplianceScan
  const map: Record<number, ReturnType<typeof scanJobCompliance>> = {}
  for (const j of store.jobs.value) {
    map[j.id] = scanJobCompliance(j, auto)
  }
  return map
})

function complianceOf(job: JobPosting) {
  return complianceMap.value[job.id] || { level: 'OK' as const, tags: ['合规正常'], reasons: [] }
}

const counts = computed(() => {
  const list = store.jobs.value
  return {
    ALL: list.length,
    PENDING_AUDIT: list.filter((j) => j.status === 'PENDING_AUDIT').length,
    OPEN: list.filter((j) => j.status === 'OPEN').length,
    CLOSED: list.filter((j) => j.status === 'CLOSED').length,
    REJECTED: list.filter((j) => j.status === 'REJECTED').length,
    FLAGGED: list.filter((j) => complianceOf(j).level !== 'OK').length
  }
})

const filteredJobs = computed(() => {
  const kw = filter.keyword.trim().toLowerCase()
  return store.jobs.value.filter((j) => {
    if (filter.status !== 'ALL' && j.status !== filter.status) return false
    if (filter.city !== 'ALL' && j.city !== filter.city) return false
    if (filter.compliance !== 'ALL') {
      const scan = complianceOf(j)
      if (filter.compliance === 'FLAGGED' && scan.level === 'OK') return false
      if (filter.compliance === 'OK' && scan.level !== 'OK') return false
    }
    if (kw) {
      const hay = `${j.title} ${j.companyName} ${j.category} ${j.city} ${j.skillsJson || ''}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const allVisibleSelected = computed(
  () => filteredJobs.value.length > 0 && filteredJobs.value.every((j) => selectedIds.value.includes(j.id))
)

watch(
  () => [filter.status, filter.city, filter.compliance, filter.keyword],
  () => {
    const visible = new Set(filteredJobs.value.map((j) => j.id))
    selectedIds.value = selectedIds.value.filter((id) => visible.has(id))
  }
)

function toggleSelectAll() {
  if (allVisibleSelected.value) {
    selectedIds.value = []
  } else {
    selectedIds.value = filteredJobs.value.map((j) => j.id)
  }
}

function toggleSelectOne(id: number) {
  if (selectedIds.value.includes(id)) {
    selectedIds.value = selectedIds.value.filter((x) => x !== id)
  } else {
    selectedIds.value = [...selectedIds.value, id]
  }
}

function statusMeta(status: string) {
  switch (status) {
    case 'OPEN':
      return { label: '招聘中', cls: 'success' }
    case 'PENDING_AUDIT':
      return { label: '待审核', cls: 'warning' }
    case 'CLOSED':
      return { label: '已关闭', cls: 'neutral' }
    case 'REJECTED':
      return { label: '已驳回', cls: 'danger' }
    default:
      return { label: status, cls: 'neutral' }
  }
}

function openDetail(job: JobPosting) {
  detailJob.value = job
  auditRemark.value = job.auditRemark || ''
  detailDrawerOpen.value = true
}

function splitHighlightedSegments(text: string): { text: string; hit: boolean }[] {
  if (!text) return []
  const keywords = COMPLIANCE_RULES.map((r) => r.keyword)
  const regex = new RegExp(`(${keywords.join('|')})`, 'g')
  return text.split(regex).filter(Boolean).map((part) => ({
    text: part,
    hit: keywords.includes(part)
  }))
}

async function handleSingleAudit(job: JobPosting, status: 'OPEN' | 'CLOSED' | 'REJECTED', fromDrawer = false) {
  busyId.value = job.id
  try {
    await store.auditJob(job, status, fromDrawer ? auditRemark.value : undefined)
    const label = status === 'OPEN' ? '已上架' : status === 'CLOSED' ? '已关闭' : '已驳回'
    store.showToast(`职位「${job.title}」状态已更新为${label}`, 'success')
    if (fromDrawer) detailDrawerOpen.value = false
  } catch (e: any) {
    store.showToast(`操作失败：${e.message}`, 'error')
  } finally {
    busyId.value = null
  }
}

async function handleBatchAudit(status: 'OPEN' | 'CLOSED' | 'REJECTED') {
  if (!selectedIds.value.length) return
  batchBusy.value = true
  const targets = store.jobs.value.filter((j) => selectedIds.value.includes(j.id))
  let ok = 0
  let fail = 0
  for (const job of targets) {
    try {
      await store.auditJob(job, status)
      ok += 1
    } catch {
      fail += 1
    }
  }
  batchBusy.value = false
  selectedIds.value = []
  const label = status === 'OPEN' ? '上架' : status === 'CLOSED' ? '关闭' : '驳回'
  store.showToast(
    fail ? `批量${label}完成：成功 ${ok} 个，失败 ${fail} 个` : `已批量${label} ${ok} 个职位`,
    fail ? 'warning' : 'success'
  )
}

function requestRejectSingle(job: JobPosting, fromDrawer = false) {
  confirmReject.value = { mode: 'single', job, fromDrawer }
}

function requestRejectBatch() {
  if (!selectedIds.value.length) return
  confirmReject.value = { mode: 'batch' }
}

async function executeConfirmedReject() {
  if (!confirmReject.value) return
  const payload = confirmReject.value
  confirmReject.value = null
  if (payload.mode === 'single' && payload.job) {
    await handleSingleAudit(payload.job, 'REJECTED', Boolean(payload.fromDrawer))
  } else {
    await handleBatchAudit('REJECTED')
  }
}
function resetFilters() {
  filter.keyword = ''
  filter.status = 'ALL'
  filter.city = 'ALL'
  filter.compliance = 'ALL'
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">职位合规审核</h1>
        <p class="page-subtitle">检测岗位描述合规风险，高亮异常原因并支持批量上下架处理。</p>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">全平台职位数</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.ALL }}</span>
            <span class="kpi-unit">个</span>
          </div>
          <div class="kpi-meta"><span>在招 {{ counts.OPEN }} 个 · 已关闭 {{ counts.CLOSED }} 个</span></div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="briefcase" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">待合规复核</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.PENDING_AUDIT }}</span>
            <span class="kpi-unit">个</span>
          </div>
          <div class="kpi-meta"><span>需审核后方可对外展示</span></div>
        </div>
        <div class="kpi-icon-box warning"><Icon name="clock" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">触发风险检测</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.FLAGGED }}</span>
            <span class="kpi-unit">个</span>
          </div>
          <div class="kpi-meta">
            <span :class="counts.FLAGGED > 0 ? 'kpi-trend-down' : 'kpi-trend-up'">
              {{ counts.FLAGGED > 0 ? '存在疑似违规或异常条目' : '全部职位合规检测通过' }}
            </span>
          </div>
        </div>
        <div class="kpi-icon-box" :class="counts.FLAGGED > 0 ? 'danger' : 'success'">
          <Icon name="shield" :size="18" />
        </div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">已驳回职位</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.REJECTED }}</span>
            <span class="kpi-unit">个</span>
          </div>
          <div class="kpi-meta"><span>已通知对应企业招聘方整改</span></div>
        </div>
        <div class="kpi-icon-box info"><Icon name="alert-triangle" :size="18" /></div>
      </div>
    </div>

    <div class="card">
      <div class="filter-bar">
        <div class="input-with-icon filter-field-search">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input
            v-model="filter.keyword"
            class="input"
            type="text"
            placeholder="搜索职位名称、企业或技能标签"
          />
        </div>

        <select v-model="filter.city" class="select filter-field" style="width: 130px;">
          <option value="ALL">全部城市</option>
          <option v-for="c in cities" :key="c" :value="c">{{ c }}</option>
        </select>

        <select v-model="filter.compliance" class="select filter-field" style="width: 145px;">
          <option value="ALL">全部合规状态</option>
          <option value="FLAGGED">存在风险提示</option>
          <option value="OK">合规正常</option>
        </select>

        <div class="filter-actions">
          <button type="button" class="btn btn-sm" @click="resetFilters">重置</button>
        </div>
      </div>

      <div class="status-tabs">
        <button
          v-for="tab in [
            { key: 'ALL', label: '全部', count: counts.ALL },
            { key: 'PENDING_AUDIT', label: '待审核', count: counts.PENDING_AUDIT },
            { key: 'OPEN', label: '招聘中', count: counts.OPEN },
            { key: 'CLOSED', label: '已关闭', count: counts.CLOSED },
            { key: 'REJECTED', label: '已驳回', count: counts.REJECTED }
          ]"
          :key="tab.key"
          type="button"
          class="status-tab"
          :class="{ active: filter.status === tab.key }"
          @click="filter.status = tab.key"
        >
          <span>{{ tab.label }}</span>
          <span class="status-tab-count">({{ tab.count }})</span>
        </button>
      </div>

      <!-- 批量操作栏 -->
      <div v-if="selectedIds.length > 0" class="batch-bar">
        <span class="text-sm">已选中 <strong>{{ selectedIds.length }}</strong> 个职位</span>
        <div class="flex-center">
          <button type="button" class="btn btn-sm" :disabled="batchBusy" @click="handleBatchAudit('OPEN')">
            批量上架
          </button>
          <button type="button" class="btn btn-sm" :disabled="batchBusy" @click="handleBatchAudit('CLOSED')">
            批量关闭
          </button>
          <button
            type="button"
            class="btn btn-sm btn-danger-outline"
            :disabled="batchBusy"
            @click="requestRejectBatch"
          >
            批量驳回
          </button>
          <button type="button" class="link-btn secondary" @click="selectedIds = []">取消选择</button>
        </div>
      </div>

      <div v-if="!filteredJobs.length" class="empty-state">
        <Icon name="briefcase" :size="32" />
        <div class="empty-state-title">暂无符合条件的职位</div>
        <p class="empty-state-desc">调整筛选条件查看其他状态的职位记录。</p>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th style="width: 38px;">
                <input type="checkbox" :checked="allVisibleSelected" aria-label="全选职位" @change="toggleSelectAll" />
              </th>
              <th style="min-width: 210px;">职位信息</th>
              <th style="min-width: 170px;">所属企业</th>
              <th style="min-width: 128px;">城市 / 薪资</th>
              <th style="min-width: 116px;">合规与风险</th>
              <th style="min-width: 88px;">状态</th>
              <th style="min-width: 162px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="job in filteredJobs" :key="job.id">
              <td>
                <input
                  type="checkbox"
                  :checked="selectedIds.includes(job.id)"
                  @change="toggleSelectOne(job.id)"
                />
              </td>
              <td>
                <div class="job-title" @click="openDetail(job)">{{ job.title }}</div>
                <div class="job-tags">
                  <span class="tag">{{ job.category }}</span>
                  <span v-for="sk in parseJsonArray(job.skillsJson).slice(0, 3)" :key="sk" class="tag">{{ sk }}</span>
                </div>
              </td>
              <td>
                <div class="co-name-ellipsis" :title="job.companyName">{{ job.companyName }}</div>
                <div class="text-xs text-muted">招聘 {{ job.headcount }} 人 · 浏览 {{ job.viewCount }}</div>
              </td>
              <td>
                <div class="td-num">{{ job.city }} · {{ job.salaryMin }}K-{{ job.salaryMax }}K</div>
                <div class="text-xs text-muted">{{ job.experienceYears }} · {{ job.education }}</div>
              </td>
              <td>
                <div class="risk-tags">
                  <span
                    v-for="tag in complianceOf(job).tags"
                    :key="tag"
                    class="tag"
                    :class="
                      complianceOf(job).level === 'RISK'
                        ? 'tag-danger'
                        : complianceOf(job).level === 'WARN'
                        ? 'tag-warning'
                        : 'tag-success'
                    "
                  >
                    {{ tag }}
                  </span>
                </div>
                <div v-if="complianceOf(job).reasons.length" class="violation-reason">
                  {{ complianceOf(job).reasons[0] }}
                </div>
              </td>
              <td>
                <span class="status-pill" :class="statusMeta(job.status).cls">
                  <span class="status-dot" />
                  <span>{{ statusMeta(job.status).label }}</span>
                </span>
              </td>
              <td>
                <div class="row-actions">
                  <button type="button" class="link-btn" @click="openDetail(job)">详情</button>
                  <button
                    type="button"
                    class="link-btn success"
                    :disabled="busyId === job.id || job.status === 'OPEN'"
                    @click="handleSingleAudit(job, 'OPEN')"
                  >
                    上架
                  </button>
                  <button
                    type="button"
                    class="link-btn secondary"
                    :disabled="busyId === job.id || job.status === 'CLOSED'"
                    @click="handleSingleAudit(job, 'CLOSED')"
                  >
                    关闭
                  </button>
                  <button
                    type="button"
                    class="link-btn danger"
                    :disabled="busyId === job.id || job.status === 'REJECTED'"
                    @click="requestRejectSingle(job)"
                  >
                    驳回
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div class="table-footer">
        <span>共 {{ filteredJobs.length }} 个职位</span>
        <span class="text-xs">勾选多行可使用顶部批量审核工具栏</span>
      </div>
    </div>

    <!-- 职位合规详情抽屉 -->
    <Drawer
      :open="detailDrawerOpen"
      :width="540"
      :title="detailJob?.title || '职位合规详情'"
      :subtitle="detailJob ? `${detailJob.companyName} · ${detailJob.city} · ${detailJob.salaryMin}K-${detailJob.salaryMax}K` : ''"
      @close="detailDrawerOpen = false"
    >
      <template v-if="detailJob">
        <div
          v-if="complianceOf(detailJob).reasons.length"
          class="compliance-alert mb-16"
          :class="complianceOf(detailJob).level === 'RISK' ? 'danger' : 'warning'"
        >
          <div class="compliance-alert-title">合规风险提示</div>
          <ul class="compliance-alert-list">
            <li v-for="(r, idx) in complianceOf(detailJob).reasons" :key="idx">{{ r }}</li>
          </ul>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">职位基本信息</h3>
          <div class="kv-grid">
            <div>
              <div class="kv-label">当前状态</div>
              <div class="kv-value">
                <span class="status-pill" :class="statusMeta(detailJob.status).cls">
                  <span class="status-dot" />
                  <span>{{ statusMeta(detailJob.status).label }}</span>
                </span>
              </div>
            </div>
            <div>
              <div class="kv-label">经验与学历要求</div>
              <div class="kv-value">{{ detailJob.experienceYears }} · {{ detailJob.education }}</div>
            </div>
            <div>
              <div class="kv-label">招聘人数 / 浏览量</div>
              <div class="kv-value">{{ detailJob.headcount }} 人 / {{ detailJob.viewCount }} 次</div>
            </div>
            <div>
              <div class="kv-label">发布时间</div>
              <div class="kv-value">{{ formatDateTime(detailJob.createdAt) }}</div>
            </div>
            <div class="kv-item-full">
              <div class="kv-label">核心技能标签</div>
              <div class="job-tags" style="margin-top: 4px;">
                <span v-for="sk in parseJsonArray(detailJob.skillsJson)" :key="sk" class="tag tag-primary">
                  {{ sk }}
                </span>
              </div>
            </div>
          </div>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">职位描述与任职要求</h3>
          <div class="jd-block">
            <div class="kv-label">岗位职责</div>
            <p class="jd-text">
              <template v-for="(seg, i) in splitHighlightedSegments(detailJob.description)" :key="i">
                <mark v-if="seg.hit" class="risk-mark">{{ seg.text }}</mark>
                <span v-else>{{ seg.text }}</span>
              </template>
            </p>
          </div>
          <div class="jd-block mt-12">
            <div class="kv-label">任职要求</div>
            <p class="jd-text" style="white-space: pre-line;">
              <template v-for="(seg, i) in splitHighlightedSegments(detailJob.requirements)" :key="i">
                <mark v-if="seg.hit" class="risk-mark">{{ seg.text }}</mark>
                <span v-else>{{ seg.text }}</span>
              </template>
            </p>
          </div>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">审核备注</h3>
          <textarea
            v-model="auditRemark"
            class="textarea"
            rows="3"
            placeholder="填写合规核验结论、下架说明或驳回修改意见"
          />
        </div>
      </template>

      <template #footer>
        <button type="button" class="btn" @click="detailDrawerOpen = false">取消</button>
        <button
          v-if="detailJob"
          type="button"
          class="btn btn-danger-outline"
          :disabled="busyId === detailJob.id || detailJob.status === 'REJECTED'"
          @click="requestRejectSingle(detailJob, true)"
        >
          {{ detailJob.status === 'REJECTED' ? '已驳回' : '驳回职位' }}
        </button>
        <button
          v-if="detailJob"
          type="button"
          class="btn"
          :disabled="busyId === detailJob.id || detailJob.status === 'CLOSED'"
          @click="handleSingleAudit(detailJob, 'CLOSED', true)"
        >
          {{ detailJob.status === 'CLOSED' ? '已关闭' : '下架关闭' }}
        </button>
        <button
          v-if="detailJob"
          type="button"
          class="btn btn-primary"
          :disabled="busyId === detailJob.id || detailJob.status === 'OPEN'"
          @click="handleSingleAudit(detailJob, 'OPEN', true)"
        >
          {{ detailJob.status === 'OPEN' ? '已上架招聘中' : '审核上架' }}
        </button>
      </template>
    </Drawer>

    <ConfirmDialog
      :open="Boolean(confirmReject)"
      :title="confirmReject?.mode === 'batch' ? `确认批量驳回 ${selectedIds.length} 个职位？` : '确认驳回该职位？'"
      :message="
        confirmReject?.mode === 'batch'
          ? '批量驳回后所选职位将立即从应聘端下架，企业整改后可重新申请上架。'
          : `确认驳回职位「${confirmReject?.job?.title || ''}」？驳回后将从应聘端下架。`
      "
      confirm-text="确认驳回"
      danger
      :loading="batchBusy || Boolean(confirmReject?.job && busyId === confirmReject.job.id)"
      @cancel="confirmReject = null"
      @confirm="executeConfirmedReject"
    />
  </div>
</template>

<style scoped>
.batch-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 20px;
  background: var(--info-bg);
  border-bottom: 1px solid var(--info-border);
  color: var(--text-primary);
}

.job-title {
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
  cursor: pointer;
}

.job-title:hover {
  color: var(--primary);
}

.co-name-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 185px;
}

.job-tags,
.risk-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
  margin-top: 5px;
}

.violation-reason {
  margin-top: 5px;
  font-size: 12px;
  color: var(--danger);
  background: var(--danger-bg);
  padding: 3px 7px;
  border-radius: 4px;
  display: inline-block;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 2px;
}

.compliance-alert {
  padding: 12px 14px;
  border-radius: 8px;
  border: 1px solid var(--warning-border);
  background: var(--warning-bg);
}

.compliance-alert.danger {
  border-color: var(--danger-border);
  background: var(--danger-bg);
}

.compliance-alert-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--danger);
}

.compliance-alert-list {
  margin: 6px 0 0;
  padding-left: 18px;
  font-size: 13px;
  color: var(--text-primary);
}

.jd-block {
  padding: 12px 14px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
  border-radius: 8px;
}

.jd-text {
  margin: 6px 0 0;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--text-secondary);
}

.risk-mark {
  background: #FEE2E2;
  color: #B91C1C;
  padding: 1px 4px;
  border-radius: 3px;
  font-weight: 500;
}
</style>
