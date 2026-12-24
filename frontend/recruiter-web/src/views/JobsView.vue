<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseJsonArray, parseJsonObject } from '../api'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { JobDraft, JobPersona, JobPosting } from '../types'
import { formatDateTime, getJobStatusMeta } from '../utils/format'

const store = useRecruiterStore()

const activeTab = ref<'OPEN' | 'PENDING_AUDIT' | 'DRAFT' | 'CLOSED'>('OPEN')
const keyword = ref('')
const busyJobId = ref<number | null>(null)
const detailOpen = ref(false)
const detailJob = ref<JobPosting | null>(null)

const counts = computed(() => ({
  OPEN: store.jobs.value.filter((j) => j.status === 'OPEN').length,
  PENDING_AUDIT: store.jobs.value.filter((j) => j.status === 'PENDING_AUDIT').length,
  DRAFT: store.jobDrafts.value.length,
  CLOSED: store.jobs.value.filter((j) => j.status === 'CLOSED' || j.status === 'REJECTED').length
}))

const filteredJobs = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.jobs.value.filter((j) => {
    if (activeTab.value === 'OPEN' && j.status !== 'OPEN') return false
    if (activeTab.value === 'PENDING_AUDIT' && j.status !== 'PENDING_AUDIT') return false
    if (activeTab.value === 'CLOSED' && j.status !== 'CLOSED' && j.status !== 'REJECTED') return false
    if (kw && !`${j.title} ${j.city} ${j.category} ${j.skillsJson || ''}`.toLowerCase().includes(kw)) return false
    return true
  })
})

const filteredDrafts = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.jobDrafts.value.filter(
    (d) => !kw || `${d.title} ${d.city} ${d.category} ${d.keywordsText}`.toLowerCase().includes(kw)
  )
})

function appCountForJob(jobId: number): number {
  return store.applications.value.filter((a) => a.jobId === jobId).length
}

function openDetail(job: JobPosting) {
  detailJob.value = job
  detailOpen.value = true
}

function editDraft(draft: JobDraft) {
  store.editingJob.value = null
  store.editingDraft.value = draft
  store.setMenu('job-publish')
}

function editPublishedJob(job: JobPosting) {
  detailOpen.value = false
  store.editingDraft.value = null
  store.editingJob.value = job
  store.setMenu('job-publish')
}

async function handleToggleStatus(job: JobPosting, next: 'OPEN' | 'CLOSED') {
  busyJobId.value = job.id
  try {
    const updated = await store.toggleJobStatus(job, next)
    if (detailJob.value?.id === job.id) detailJob.value = updated
  } catch (e: any) {
    store.showToast(`更新职位状态失败：${e.message}`, 'error')
  } finally {
    busyJobId.value = null
  }
}

function parsePersona(raw?: string | null): JobPersona | null {
  return parseJsonObject<JobPersona>(raw)
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">职位列表</h1>
        <p class="page-subtitle">管理本企业在招职位、草稿箱与已下线岗位，实时追踪每个职位的浏览与投递数。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-sm btn-primary" @click="store.editingJob.value = null; store.editingDraft.value = null; store.setMenu('job-publish')">
          <Icon name="plus" :size="14" />
          <span>发布新职位</span>
        </button>
      </div>
    </div>

    <div class="card">
      <div class="filter-bar">
        <div class="input-with-icon filter-field-search">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input v-model="keyword" class="input" type="text" placeholder="搜索职位名称、城市或技能" />
        </div>
        <div class="filter-actions">
          <span class="text-xs text-muted td-num">
            共 {{ store.jobs.value.length }} 个已发布职位 · 累计浏览 {{ store.funnel.value.jobViews }} 次
          </span>
        </div>
      </div>

      <div class="status-tabs">
        <button
          v-for="t in [
            { key: 'OPEN', label: '在招职位', count: counts.OPEN },
            { key: 'PENDING_AUDIT', label: '待审核', count: counts.PENDING_AUDIT },
            { key: 'DRAFT', label: '草稿箱', count: counts.DRAFT },
            { key: 'CLOSED', label: '已下线 / 驳回', count: counts.CLOSED }
          ]"
          :key="t.key"
          type="button"
          class="status-tab"
          :class="{ active: activeTab === t.key }"
          @click="activeTab = t.key as any"
        >
          <span>{{ t.label }}</span>
          <span class="status-tab-count">({{ t.count }})</span>
        </button>
      </div>

      <!-- Drafts Tab -->
      <template v-if="activeTab === 'DRAFT'">
        <div v-if="!filteredDrafts.length" class="empty-state">
          <Icon name="briefcase" :size="30" />
          <div class="empty-state-title">{{ store.jobDrafts.value.length ? '暂无匹配搜索条件的草稿' : '草稿箱为空' }}</div>
          <p class="empty-state-desc">在「发布职位」页点击「存为草稿」即可暂存未完成的 JD。</p>
        </div>
        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>草稿职位名称</th>
                <th>城市 / 薪资</th>
                <th>学历 / 经验</th>
                <th>保存时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="d in filteredDrafts" :key="d.draftId">
                <td style="font-weight: 500;">{{ d.title || '未命名职位草稿' }}</td>
                <td class="td-num">{{ d.city }} · {{ d.salaryMin }}-{{ d.salaryMax }}K</td>
                <td>{{ d.education }} · {{ d.experienceYears }}</td>
                <td class="text-xs text-muted">{{ d.updatedAt }}</td>
                <td>
                  <button type="button" class="link-btn" @click="editDraft(d)">继续编辑</button>
                  <button type="button" class="link-btn danger" @click="store.deleteJobDraft(d.draftId)">删除</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>

      <!-- Published Jobs Table -->
      <template v-else>
        <div v-if="!filteredJobs.length" class="empty-state">
          <Icon name="briefcase" :size="30" />
          <div class="empty-state-title">当前分类暂无职位</div>
        </div>
        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>职位名称与技能</th>
                <th>城市 / 薪资</th>
                <th>HC / 浏览 / 投递</th>
                <th>状态</th>
                <th>发布时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="job in filteredJobs" :key="job.id">
                <td>
                  <div style="font-weight: 500; cursor: pointer;" @click="openDetail(job)">{{ job.title }}</div>
                  <div style="display: flex; flex-wrap: wrap; gap: 4px; margin-top: 5px;">
                    <span class="tag tag-primary">{{ job.category }}</span>
                    <span v-for="s in parseJsonArray(job.skillsJson).slice(0, 3)" :key="s" class="tag">{{ s }}</span>
                  </div>
                </td>
                <td>
                  <div class="td-num">{{ job.city }} · {{ job.salaryMin }}-{{ job.salaryMax }}K</div>
                  <div class="text-xs text-muted">{{ job.experienceYears }} · {{ job.education }}</div>
                </td>
                <td class="td-num text-sm">
                  招 {{ job.headcount }} · 浏览 {{ job.viewCount ?? 0 }} ·
                  <strong style="color: var(--primary);">{{ appCountForJob(job.id) }} 投递</strong>
                </td>
                <td>
                  <span class="status-pill" :class="getJobStatusMeta(job.status).tone">
                    <span class="status-dot" />
                    <span>{{ getJobStatusMeta(job.status).label }}</span>
                  </span>
                </td>
                <td class="text-xs text-muted td-num">{{ formatDateTime(job.createdAt, true) }}</td>
                <td style="white-space: nowrap;">
                  <button type="button" class="link-btn" @click="openDetail(job)">详情</button>
                  <button type="button" class="link-btn" @click="editPublishedJob(job)">编辑</button>
                  <button
                    v-if="job.status === 'OPEN'"
                    type="button"
                    class="link-btn secondary"
                    :disabled="busyJobId === job.id"
                    @click="handleToggleStatus(job, 'CLOSED')"
                  >
                    下线
                  </button>
                  <button
                    v-if="job.status === 'CLOSED'"
                    type="button"
                    class="link-btn success"
                    :disabled="busyJobId === job.id"
                    @click="handleToggleStatus(job, 'OPEN')"
                  >
                    重新上架
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </div>

    <!-- Job Detail Drawer -->
    <Drawer
      :open="detailOpen"
      :width="560"
      :title="detailJob?.title || '职位详情'"
      :subtitle="detailJob ? `${detailJob.city} · ${detailJob.salaryMin}-${detailJob.salaryMax}K · ${getJobStatusMeta(detailJob.status).label}` : ''"
      @close="detailOpen = false"
    >
      <template v-if="detailJob">
        <div class="form-section">
          <h3 class="form-section-title">基本信息</h3>
          <div class="kv-grid">
            <div><div class="kv-label">类别 / 城市</div><div class="kv-value">{{ detailJob.category }} · {{ detailJob.city }}</div></div>
            <div><div class="kv-label">月薪 / 招聘人数</div><div class="kv-value td-num">{{ detailJob.salaryMin }}-{{ detailJob.salaryMax }}K · {{ detailJob.headcount }} 人</div></div>
            <div><div class="kv-label">经验 / 学历</div><div class="kv-value">{{ detailJob.experienceYears }} · {{ detailJob.education }}</div></div>
            <div><div class="kv-label">浏览 / 投递</div><div class="kv-value td-num">{{ detailJob.viewCount }} 浏览 · {{ appCountForJob(detailJob.id) }} 投递</div></div>
          </div>
        </div>

        <div v-if="parsePersona(detailJob.aiPersonaJson)" class="form-section">
          <h3 class="form-section-title">AI 岗位能力画像</h3>
          <div style="padding: 12px 14px; border-radius: 8px; background: var(--bg-subtle); border: 1px solid var(--border-light); font-size: 13px;">
            <div>
              技能 {{ Math.round((parsePersona(detailJob.aiPersonaJson)?.skillWeight || 0.5) * 100) }}% ·
              经验 {{ Math.round((parsePersona(detailJob.aiPersonaJson)?.experienceWeight || 0.25) * 100) }}% ·
              学历 {{ Math.round((parsePersona(detailJob.aiPersonaJson)?.educationWeight || 0.15) * 100) }}% ·
              领域 {{ Math.round((parsePersona(detailJob.aiPersonaJson)?.domainWeight || 0.1) * 100) }}%
            </div>
            <div v-if="parsePersona(detailJob.aiPersonaJson)?.idealProfile" class="text-xs text-muted" style="margin-top: 6px;">
              理想画像：{{ parsePersona(detailJob.aiPersonaJson)?.idealProfile }}
            </div>
          </div>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">岗位职责</h3>
          <p class="text-sm text-secondary" style="white-space: pre-line; margin: 0;">{{ detailJob.description }}</p>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">任职要求</h3>
          <p class="text-sm text-secondary" style="white-space: pre-line; margin: 0;">{{ detailJob.requirements }}</p>
        </div>
      </template>

      <template #footer>
        <button type="button" class="btn" @click="detailOpen = false">关闭</button>
        <button v-if="detailJob" type="button" class="btn" @click="editPublishedJob(detailJob)">编辑职位</button>
        <button
          v-if="detailJob?.status === 'OPEN'"
          type="button"
          class="btn btn-danger-outline"
          @click="handleToggleStatus(detailJob, 'CLOSED')"
        >
          下线职位
        </button>
        <button
          v-if="detailJob?.status === 'CLOSED'"
          type="button"
          class="btn btn-primary"
          @click="handleToggleStatus(detailJob, 'OPEN')"
        >
          重新上架
        </button>
      </template>
    </Drawer>
  </div>
</template>
