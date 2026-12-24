<script setup lang="ts">
import { computed, ref } from 'vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { CompanyInfo } from '../types'

const store = useCandidateStore()
const keyword = ref('')
const cityFilter = ref('ALL')
const selectedCompany = ref<CompanyInfo | null>(null)
const drawerOpen = ref(false)

const cities = computed(() =>
  Array.from(new Set(store.companies.value.map((c) => c.city).filter(Boolean)))
)

const filteredCompanies = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.companies.value.filter((c) => {
    if (cityFilter.value !== 'ALL' && c.city !== cityFilter.value) return false
    if (kw) {
      const hay = `${c.name} ${c.industry} ${c.city} ${c.description || ''}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

function openJobsForCompany(companyId: number) {
  return store.allPublicJobs.value.filter((j) => j.companyId === companyId)
}

function openCompanyDrawer(c: CompanyInfo) {
  selectedCompany.value = c
  drawerOpen.value = true
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">热门认证企业</h1>
        <p class="page-subtitle">浏览已通过平台资质认证的科技与行业企业，直看企业详情与热招岗位。</p>
      </div>
      <div class="page-actions">
        <div class="input-with-icon" style="width: 240px;">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input v-model="keyword" class="input" type="text" placeholder="搜索企业名称或行业" style="height: 36px;" />
        </div>
        <select v-model="cityFilter" class="select" style="width: 120px; height: 36px;">
          <option value="ALL">全部城市</option>
          <option v-for="c in cities" :key="c" :value="c">{{ c }}</option>
        </select>
      </div>
    </div>

    <div v-if="store.loadingCompanies.value" class="co-grid">
      <div v-for="i in 3" :key="i" class="card card-padded">
        <div class="skeleton" style="height: 24px; width: 50%; margin-bottom: 10px;" />
        <div class="skeleton" style="height: 44px; width: 100%;" />
      </div>
    </div>

    <div v-else-if="!filteredCompanies.length" class="card empty-state">
      <Icon name="building" :size="32" />
      <div class="empty-state-title">暂无符合条件的企业</div>
      <p class="empty-state-desc">可重置筛选关键词查看全部认证企业。</p>
    </div>

    <div v-else class="co-grid">
      <article v-for="c in filteredCompanies" :key="c.id" class="card co-card" @click="openCompanyDrawer(c)">
        <div class="co-top">
          <div class="co-logo">
            <img v-if="c.logoUrl" :src="c.logoUrl" :alt="c.name" />
            <span v-else>{{ (c.shortName || c.name).slice(0, 2) }}</span>
          </div>
          <div style="min-width: 0; flex: 1;">
            <div class="co-name">{{ c.name }}</div>
            <div class="text-xs text-muted">{{ c.industry }} · {{ c.scale }} · {{ c.city }}</div>
          </div>
          <span class="tag tag-success">已认证</span>
        </div>

        <p class="co-desc">{{ c.description || '专注核心技术研发与数字化创新，欢迎优秀人才加入。' }}</p>

        <div class="co-foot">
          <span class="text-xs text-secondary td-num">
            在招职位 <strong style="color: var(--primary);">{{ openJobsForCompany(c.id).length }}</strong> 个
          </span>
          <button
            type="button"
            class="link-btn"
            style="padding: 2px 4px; font-size: 13px;"
            @click.stop="openCompanyDrawer(c)"
          >
            {{ openJobsForCompany(c.id).length > 0 ? '查看热招岗位 →' : '查看企业档案 →' }}
          </button>
        </div>
      </article>
    </div>

    <Drawer
      :open="drawerOpen"
      :width="560"
      :title="selectedCompany?.name || '企业详情'"
      :subtitle="selectedCompany ? `${selectedCompany.industry} · ${selectedCompany.scale} · ${selectedCompany.city}` : ''"
      @close="drawerOpen = false"
    >
      <template v-if="selectedCompany">
        <div class="kv-grid" style="margin-bottom: 18px;">
          <div>
            <div class="kv-label">所在城市</div>
            <div class="kv-value">{{ selectedCompany.city }}</div>
          </div>
          <div>
            <div class="kv-label">企业规模</div>
            <div class="kv-value">{{ selectedCompany.scale }}</div>
          </div>
          <div class="kv-item-full">
            <div class="kv-label">企业简介</div>
            <div class="kv-value text-secondary">{{ selectedCompany.description || '暂无详细介绍' }}</div>
          </div>
        </div>

        <div class="section-title" style="font-size: 15px; margin-bottom: 10px;">
          热招职位 ({{ openJobsForCompany(selectedCompany.id).length }})
        </div>
        <div v-if="!openJobsForCompany(selectedCompany.id).length" class="text-sm text-muted">
          该企业当前暂无公开在招职位。
        </div>
        <div v-else class="co-job-list">
          <button
            v-for="j in openJobsForCompany(selectedCompany.id)"
            :key="j.id"
            type="button"
            class="co-job-item"
            @click="drawerOpen = false; store.openJobDetail(j)"
          >
            <div class="flex-between">
              <strong>{{ j.title }}</strong>
              <span class="td-num" style="color: var(--salary); font-weight: 700;">{{ j.salaryMin }}-{{ j.salaryMax }}K</span>
            </div>
            <div class="text-xs text-muted" style="margin-top: 4px;">
              {{ j.city }} · {{ j.experienceYears }} · {{ j.education }}
            </div>
          </button>
        </div>
      </template>
    </Drawer>
  </div>
</template>

<style scoped>
.co-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.co-card {
  padding: 18px;
  display: flex;
  flex-direction: column;
  cursor: pointer;
  transition: border-color 0.14s ease, box-shadow 0.14s ease;
}

.co-card:hover {
  border-color: #93C5FD;
  box-shadow: var(--shadow-card-hover);
}

.co-top { display: flex; align-items: center; gap: 12px; }
.co-logo {
  width: 44px;
  height: 44px;
  border-radius: 10px;
  background: var(--primary-soft);
  color: var(--primary);
  border: 1px solid var(--primary-border);
  font-size: 14px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
}
.co-logo img { width: 100%; height: 100%; object-fit: cover; }
.co-name { font-size: 15px; font-weight: 600; color: var(--text-primary); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.co-desc {
  margin: 12px 0 0;
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
  flex: 1;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.co-foot {
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.co-job-list { display: flex; flex-direction: column; gap: 8px; }
.co-job-item {
  width: 100%;
  padding: 12px 14px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--bg-subtle);
  text-align: left;
  cursor: pointer;
}
.co-job-item:hover { border-color: var(--primary); background: var(--primary-soft); }

@media (max-width: 1024px) {
  .co-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
@media (max-width: 640px) {
  .co-grid { grid-template-columns: 1fr; }
}
</style>
