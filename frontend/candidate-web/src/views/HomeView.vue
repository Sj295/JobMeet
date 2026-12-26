<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import Icon from '../components/Icon.vue'
import JobCard from '../components/JobCard.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import { formatDateTime, getFairModeLabel } from '../utils/format'

const props = withDefaults(
  defineProps<{
    mode?: 'home' | 'jobs' | 'campus'
  }>(),
  {
    mode: 'home'
  }
)

const store = useCandidateStore()

const CITIES = ['全国', '北京', '上海', '南京', '杭州', '深圳', '广州']
const HOT_TAGS = ['Java 后端', 'AI Agent', '大模型应用', '算法工程师', '产品经理']
const NL_SAMPLE = '我是计算机专业研一学生，想在南京找一份 Java 后端实习，最好涉及大模型应用开发，每周可以到岗四天'

const CATEGORIES = [
  { key: 'ALL', label: '全部职位', keywords: [] as string[] },
  { key: 'AI', label: '互联网 / AI', keywords: ['ai', '大模型', '智能体', 'agent', 'rag', 'llm', '算法', 'python'] },
  { key: 'DEV', label: '软件开发', keywords: ['java', '后端', '前端', '开发', '架构', '微服务', 'go', 'c++', '全栈'] },
  { key: 'HW', label: '电子 / 通信', keywords: ['嵌入式', '通信', '硬件', '物联网', '芯片'] },
  { key: 'FIN', label: '金融 / 咨询', keywords: ['金融', '量化', '咨询', '风控', '数据分析'] },
  { key: 'OPS', label: '运营 / 产品', keywords: ['产品', '运营', '增长', '设计', '市场'] }
]

const searchMode = ref<'keyword' | 'ai'>('keyword')
const selectedCategory = ref('ALL')
const expFilter = ref('ALL')
const eduFilter = ref('ALL')
const salaryFilter = ref('ALL')
const listTab = ref<'recommend' | 'latest' | 'high-match' | 'campus'>(props.mode === 'campus' ? 'campus' : 'recommend')
const pageSize = ref(6)

// Editable parsed filters derived from AI intent
const editableFilters = ref<{
  city: string | null
  salaryMin: number | null
  salaryMax: number | null
  skills: string[]
}>({
  city: null,
  salaryMin: null,
  salaryMax: null,
  skills: []
})

watch(
  () => props.mode,
  (m) => {
    listTab.value = m === 'campus' ? 'campus' : 'recommend'
    pageSize.value = 6
  }
)

watch(
  () => store.parsedIntent.value,
  (intent) => {
    if (!intent) {
      editableFilters.value = { city: null, salaryMin: null, salaryMax: null, skills: [] }
      return
    }
    editableFilters.value = {
      city: intent.city || null,
      salaryMin: intent.salaryMin ?? null,
      salaryMax: intent.salaryMax ?? null,
      skills: Array.isArray(intent.skills) ? [...intent.skills] : []
    }
  },
  { immediate: true }
)

async function triggerSearch(q?: string) {
  pageSize.value = 6
  await store.runIntentSearch(q, store.searchCity.value)
}

function useNlSample() {
  searchMode.value = 'ai'
  store.searchCity.value = '全国'
  triggerSearch(NL_SAMPLE)
}

function removeFilterChip(kind: 'city' | 'salaryMin' | 'salaryMax' | 'skill', val?: string) {
  if (kind === 'city') {
    editableFilters.value.city = null
    store.searchCity.value = '全国'
  }
  if (kind === 'salaryMin') editableFilters.value.salaryMin = null
  if (kind === 'salaryMax') editableFilters.value.salaryMax = null
  if (kind === 'skill' && val) {
    editableFilters.value.skills = editableFilters.value.skills.filter((s) => s !== val)
  }
  const parts: string[] = []
  if (editableFilters.value.city) parts.push(editableFilters.value.city)
  if (editableFilters.value.skills.length) parts.push(...editableFilters.value.skills)
  if (editableFilters.value.salaryMin && editableFilters.value.salaryMax) {
    parts.push(`${editableFilters.value.salaryMin}k-${editableFilters.value.salaryMax}k`)
  } else if (editableFilters.value.salaryMin) {
    parts.push(`${editableFilters.value.salaryMin}k以上`)
  } else if (editableFilters.value.salaryMax) {
    parts.push(`${editableFilters.value.salaryMax}k以下`)
  }
  if (!parts.length) {
    store.searchQuery.value = ''
    store.loadPublicJobs()
  } else {
    store.runIntentSearch(parts.join(' '), editableFilters.value.city || '全国')
  }
}

const filteredList = computed(() => {
  const cat = CATEGORIES.find((c) => c.key === selectedCategory.value)
  let items = store.searchResults.value.map((x) => x.job)

  if (cat && cat.keywords.length) {
    items = items.filter((j) => {
      const hay = `${j.title} ${j.category} ${j.skillsJson || ''} ${j.description}`.toLowerCase()
      return cat.keywords.some((kw) => hay.includes(kw))
    })
  }

  if (store.searchCity.value && store.searchCity.value !== '全国') {
    items = items.filter((j) => (j.city || '').includes(store.searchCity.value))
  }

  if (listTab.value === 'campus' || props.mode === 'campus') {
    items = items.filter((j) => {
      const hay = `${j.title} ${j.experienceYears} ${j.description}`.toLowerCase()
      return hay.includes('实习') || hay.includes('应届') || hay.includes('校招')
    })
  }

  if (expFilter.value !== 'ALL') {
    items = items.filter((j) => {
      const exp = (j.experienceYears || '').toLowerCase()
      if (expFilter.value === 'INTERN') return exp.includes('实习') || exp.includes('应届')
      return exp.includes(expFilter.value)
    })
  }

  if (eduFilter.value !== 'ALL') {
    items = items.filter((j) => (j.education || '').includes(eduFilter.value))
  }

  if (salaryFilter.value !== 'ALL') {
    items = items.filter((j) => {
      if (salaryFilter.value === 'UNDER_15') return j.salaryMin < 15
      if (salaryFilter.value === '15_25') return j.salaryMax >= 15 && j.salaryMin <= 25
      if (salaryFilter.value === '25_40') return j.salaryMax >= 25 && j.salaryMin <= 40
      if (salaryFilter.value === 'OVER_40') return j.salaryMax >= 40
      return true
    })
  }

  if (listTab.value === 'latest') {
    items = [...items].sort((a, b) => (b.createdAt || '').localeCompare(a.createdAt || ''))
  } else if (listTab.value === 'high-match') {
    items = [...items].sort(
      (a, b) => store.computeJobMatchPreview(b).score - store.computeJobMatchPreview(a).score
    )
  }

  return items
})

const visibleJobs = computed(() => filteredList.value.slice(0, pageSize.value))
const hasMore = computed(() => filteredList.value.length > pageSize.value)

const upcomingFairs = computed(() =>
  store.jobfairs.value.filter((f) => f.status !== 'ENDED').slice(0, 2)
)

const aiCareerTip = computed(() => {
  if (!store.loggedIn.value) {
    return '登录后完善技能标签与项目经历，即可在每个职位卡片上查看实时 AI 匹配依据与能力缺口。'
  }
  const diag = store.parseDiagnosis(store.activeResume.value)
  if (diag?.suggestions?.[0]) return diag.suggestions[0]
  if (store.resumeCompleteness.value < 80) {
    return '当前简历完整度有提升空间，建议补充核心技术栈与量化项目成果以提高初筛通过率。'
  }
  return '你的技术栈与平台在招 AI/后端岗位契合度较高，建议使用「AI 求职助手」进行针对性模拟面试。'
})
</script>

<template>
  <div>
    <!-- Search Banner Area (Light Blue + Subtle Illustration, 180-220px) -->
    <section class="search-banner">
      <div class="container banner-inner">
        <div class="banner-left">
          <div class="banner-mode-row">
            <button
              type="button"
              class="mode-pill"
              :class="{ active: searchMode === 'keyword' }"
              @click="searchMode = 'keyword'"
            >
              关键词搜索
            </button>
            <button
              type="button"
              class="mode-pill"
              :class="{ active: searchMode === 'ai' }"
              @click="searchMode = 'ai'"
            >
              <Icon name="sparkles" :size="13" />
              <span>AI 自然语言找工作</span>
            </button>
            <button
              v-if="searchMode === 'ai'"
              type="button"
              class="sample-link"
              @click="useNlSample"
            >
              试试示例：「研一找南京 Java + 大模型实习」
            </button>
          </div>

          <div class="search-box">
            <select v-model="store.searchCity.value" class="city-select" aria-label="选择城市">
              <option v-for="c in CITIES" :key="c" :value="c">{{ c }}</option>
            </select>
            <span class="box-divider" />
            <input
              v-model="store.searchQuery.value"
              class="box-input"
              type="text"
              :placeholder="
                searchMode === 'ai'
                  ? '描述你的背景与期望，例如：南京 Java + 大模型实习'
                  : '搜索职位、公司、技术方向（如 Java 后端 / AI Agent）'
              "
              @keyup.enter="triggerSearch()"
            />
            <button
              type="button"
              class="btn btn-primary box-submit"
              :disabled="store.loadingJobs.value"
              @click="triggerSearch()"
            >
              <Icon name="search" :size="15" />
              <span>{{ store.loadingJobs.value ? '搜索中' : '搜索' }}</span>
            </button>
          </div>

          <div class="hot-row">
            <span class="hot-label">热门搜索：</span>
            <button
              v-for="tag in HOT_TAGS"
              :key="tag"
              type="button"
              class="hot-link"
              @click="triggerSearch(tag)"
            >
              {{ tag }}
            </button>
            <button
              v-if="store.searchQuery.value || store.parsedIntent.value"
              type="button"
              class="hot-clear"
              @click="store.searchQuery.value = ''; store.searchCity.value = '全国'; store.loadPublicJobs()"
            >
              清空筛选
            </button>
          </div>

          <!-- Editable AI Parsed Filters -->
          <div
            v-if="store.parsedIntent.value && (editableFilters.city || editableFilters.salaryMin || editableFilters.salaryMax || editableFilters.skills.length)"
            class="parsed-bar"
          >
            <span class="parsed-title">
              <Icon name="sparkles" :size="13" />
              {{ store.parsedIntent.value.engine === 'llm' ? '大模型解析' : '规则解析' }} · 点击 × 调整筛选
            </span>
            <span v-if="editableFilters.city" class="parsed-chip">
              城市：{{ editableFilters.city }}
              <button type="button" @click="removeFilterChip('city')">×</button>
            </span>
            <span v-if="editableFilters.salaryMin" class="parsed-chip">
              薪资 ≥ {{ editableFilters.salaryMin }}K
              <button type="button" @click="removeFilterChip('salaryMin')">×</button>
            </span>
            <span v-if="editableFilters.salaryMax" class="parsed-chip">
              薪资 ≤ {{ editableFilters.salaryMax }}K
              <button type="button" @click="removeFilterChip('salaryMax')">×</button>
            </span>
            <span v-for="sk in editableFilters.skills" :key="sk" class="parsed-chip">
              {{ sk }}
              <button type="button" @click="removeFilterChip('skill', sk)">×</button>
            </span>
          </div>
        </div>

        <!-- Lightweight Minimalist Recruiting Illustration -->
        <div class="banner-illus" aria-hidden="true">
          <svg width="210" height="148" viewBox="0 0 210 148" fill="none">
            <rect x="16" y="18" width="178" height="112" rx="14" fill="#FFFFFF" stroke="#DBEAFE" stroke-width="1.5" />
            <rect x="30" y="34" width="66" height="10" rx="5" fill="#2563EB" fill-opacity="0.85" />
            <rect x="136" y="34" width="42" height="10" rx="5" fill="#FED7AA" />
            <rect x="30" y="54" width="110" height="7" rx="3.5" fill="#E2E8F0" />
            <rect x="30" y="69" width="38" height="18" rx="5" fill="#EFF6FF" />
            <rect x="74" y="69" width="44" height="18" rx="5" fill="#EFF6FF" />
            <rect x="124" y="69" width="34" height="18" rx="5" fill="#F1F5F9" />
            <line x1="30" y1="98" x2="180" y2="98" stroke="#EEF2F7" />
            <circle cx="40" cy="112" r="9" fill="#DBEAFE" />
            <rect x="56" y="108" width="68" height="8" rx="4" fill="#CBD5E1" />
            <rect x="142" y="104" width="38" height="16" rx="6" fill="#2563EB" />
            <circle cx="188" cy="24" r="14" fill="#EFF6FF" stroke="#BFDBFE" />
            <path d="M183 24l3.5 3.5L194 20" stroke="#2563EB" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" />
          </svg>
        </div>
      </div>
    </section>

    <!-- Main 3-Column Content Body (220px | 1fr | 280px) -->
    <section class="container main-body">
      <div v-if="mode === 'campus'" class="campus-strip card">
        <div class="flex-center">
          <span class="tag tag-primary">2027 届校园招聘 · 实习生专场</span>
          <span class="text-sm text-secondary">精选技术类实习与校招直通岗位，AI 辅助优化校园项目经历</span>
        </div>
        <button type="button" class="link-btn" @click="store.navigate('ai-assistant')">
          用 AI 优化校招简历 →
        </button>
      </div>

      <div v-if="mode === 'jobs'" class="jobs-filter-strip card">
        <div class="jf-row">
          <div class="jf-field">
            <label class="jf-label" for="jf-exp">经验要求</label>
            <select id="jf-exp" v-model="expFilter" class="select jf-select">
              <option value="ALL">不限经验</option>
              <option value="INTERN">实习 / 应届</option>
              <option value="1-3年">1-3年</option>
              <option value="3-5年">3-5年</option>
              <option value="5年以上">5年以上</option>
            </select>
          </div>
          <div class="jf-field">
            <label class="jf-label" for="jf-edu">学历要求</label>
            <select id="jf-edu" v-model="eduFilter" class="select jf-select">
              <option value="ALL">不限学历</option>
              <option value="本科">本科</option>
              <option value="硕士">硕士</option>
              <option value="博士">博士</option>
            </select>
          </div>
          <div class="jf-field">
            <label class="jf-label" for="jf-sal">月薪范围</label>
            <select id="jf-sal" v-model="salaryFilter" class="select jf-select">
              <option value="ALL">不限薪资</option>
              <option value="UNDER_15">15K 以下（含实习）</option>
              <option value="15_25">15-25K</option>
              <option value="25_40">25-40K</option>
              <option value="OVER_40">40K 以上</option>
            </select>
          </div>
          <button
            v-if="expFilter !== 'ALL' || eduFilter !== 'ALL' || salaryFilter !== 'ALL'"
            type="button"
            class="btn btn-sm"
            @click="expFilter = 'ALL'; eduFilter = 'ALL'; salaryFilter = 'ALL'"
          >
            重置条件
          </button>
        </div>
      </div>

      <div class="three-col">
        <!-- Left 220px: Job Categories -->
        <aside class="col-left">
          <div class="card cat-card">
            <div class="side-title">职位分类</div>
            <div class="cat-list">
              <button
                v-for="cat in CATEGORIES"
                :key="cat.key"
                type="button"
                class="cat-btn"
                :class="{ active: selectedCategory === cat.key }"
                @click="selectedCategory = cat.key; pageSize = 6"
              >
                <span>{{ cat.label }}</span>
                <Icon name="chevron-right" :size="14" class="cat-arrow" />
              </button>
            </div>
          </div>

          <div class="card side-box ai-shortcut-box">
            <div class="side-title">AI 求职工作台</div>
            <p class="text-xs text-secondary" style="margin: 6px 0 12px; line-height: 1.6;">
              用自然语言让 AI 帮你筛岗、改简历、对比 JD 差距或开启模拟面试。
            </p>
            <button type="button" class="btn btn-sm btn-soft" style="width: 100%;" @click="store.navigate('ai-assistant')">
              <Icon name="sparkles" :size="14" />
              <span>进入 AI 求职助手</span>
            </button>
          </div>
        </aside>

        <!-- Center Flexible: Tabs + Job Cards -->
        <div class="col-center">
          <div class="list-toolbar card">
            <div class="status-tabs" style="border-bottom: none; padding: 0 8px;">
              <button
                v-for="tab in [
                  { key: 'recommend', label: '推荐职位' },
                  { key: 'latest', label: '最新职位' },
                  { key: 'high-match', label: '高匹配职位' },
                  { key: 'campus', label: '校招 / 实习' }
                ]"
                :key="tab.key"
                type="button"
                class="status-tab"
                :class="{ active: listTab === tab.key }"
                @click="listTab = tab.key as any; pageSize = 6"
              >
                {{ tab.label }}
              </button>
            </div>
            <span class="text-xs text-muted td-num" style="padding-right: 16px;">
              共 {{ filteredList.length }} 个岗位
            </span>
          </div>

          <!-- Skeleton Loading -->
          <div v-if="store.loadingJobs.value" class="cards-stack">
            <div v-for="i in 3" :key="i" class="card card-padded">
              <div class="skeleton" style="height: 22px; width: 46%; margin-bottom: 12px;" />
              <div class="skeleton" style="height: 16px; width: 70%; margin-bottom: 12px;" />
              <div class="skeleton" style="height: 36px; width: 100%;" />
            </div>
          </div>

          <!-- Empty -->
          <div v-else-if="!visibleJobs.length" class="card empty-state">
            <Icon name="search" :size="32" />
            <div class="empty-state-title">未检索到符合条件的职位</div>
            <p class="empty-state-desc">建议尝试切换分类、清空城市限制或使用「AI 求职助手」拓展关键词。</p>
            <button
              type="button"
              class="btn btn-sm btn-primary"
              style="margin-top: 14px;"
              @click="selectedCategory = 'ALL'; expFilter = 'ALL'; eduFilter = 'ALL'; salaryFilter = 'ALL'; listTab = 'recommend'; store.searchQuery.value = ''; store.searchCity.value = '全国'; store.navigate('jobs'); store.loadPublicJobs()"
            >
              重置并浏览全部职位
            </button>
          </div>

          <!-- Job Cards -->
          <div v-else class="cards-stack">
            <JobCard v-for="job in visibleJobs" :key="job.id" :job="job" />

            <div v-if="hasMore" class="load-more-wrap">
              <button type="button" class="btn" @click="pageSize += 6">
                加载更多职位（剩余 {{ filteredList.length - visibleJobs.length }} 个）
              </button>
            </div>
          </div>
        </div>

        <!-- Right 280px: Profile, AI Tip, Upcoming Fairs, Recent Views -->
        <aside class="col-right">
          <!-- Personal Info Card -->
          <div class="card side-box">
            <template v-if="store.loggedIn.value">
              <div class="profile-head">
                <div class="p-avatar">
                  {{ (store.user.value?.realName || store.user.value?.username || '我').slice(0, 1) }}
                </div>
                <div style="min-width: 0;">
                  <div class="p-name">{{ store.user.value?.realName || store.user.value?.username }}</div>
                  <div class="text-xs text-muted ellipsis">
                    {{ store.activeResume.value?.targetRole || '暂未设置目标岗位' }}
                  </div>
                </div>
              </div>

              <div class="completeness-row">
                <div class="flex-between text-xs">
                  <span class="text-secondary">在线简历完整度</span>
                  <strong class="td-num" style="color: var(--primary);">{{ store.resumeCompleteness.value }}%</strong>
                </div>
                <div class="comp-track">
                  <div class="comp-fill" :style="{ width: `${store.resumeCompleteness.value}%` }" />
                </div>
              </div>

              <div class="mini-stats">
                <button type="button" class="ms-item" @click="store.navigate('profile', 'applications')">
                  <strong class="td-num">{{ store.applications.value.length }}</strong>
                  <span>已投递</span>
                </button>
                <button type="button" class="ms-item" @click="store.navigate('profile', 'interviews')">
                  <strong class="td-num">{{ store.interviews.value.length }}</strong>
                  <span>面试</span>
                </button>
                <button type="button" class="ms-item" @click="store.navigate('profile', 'offers')">
                  <strong class="td-num">{{ store.offers.value.length }}</strong>
                  <span>Offer</span>
                </button>
              </div>

              <div class="profile-btns">
                <button type="button" class="btn btn-sm btn-primary" style="flex: 1;" @click="store.navigate('profile', 'resume')">
                  完善简历
                </button>
                <button type="button" class="btn btn-sm" style="flex: 1;" @click="store.navigate('profile', 'applications')">
                  求职进度
                </button>
              </div>
            </template>

            <template v-else>
              <div class="side-title">登录开启智能求职</div>
              <p class="text-xs text-secondary" style="margin: 8px 0 14px; line-height: 1.6;">
                登录后解锁实时岗位匹配度分析、在线简历诊断、AI 模拟面试与一键投递进度追踪。
              </p>
              <div class="profile-btns">
                <button type="button" class="btn btn-sm btn-primary" style="flex: 1;" @click="store.openAuthModal('login')">
                  登录
                </button>
                <button type="button" class="btn btn-sm" style="flex: 1;" @click="store.openAuthModal('register')">
                  免费注册
                </button>
              </div>
            </template>
          </div>

          <!-- AI Career Suggestion -->
          <div class="card side-box">
            <div class="flex-between" style="margin-bottom: 8px;">
              <span class="side-title">AI 求职建议</span>
              <span class="tag tag-primary" style="height: 20px; font-size: 11px;">智能洞察</span>
            </div>
            <p class="text-xs text-secondary" style="margin: 0; line-height: 1.65;">
              {{ aiCareerTip }}
            </p>
          </div>

          <!-- Upcoming Job Fairs -->
          <div class="card side-box">
            <div class="flex-between" style="margin-bottom: 10px;">
              <span class="side-title">即将开始的招聘会</span>
              <button type="button" class="link-btn" style="padding: 2px 4px; font-size: 12px;" @click="store.navigate('jobfairs')">
                全部
              </button>
            </div>
            <div v-if="!upcomingFairs.length" class="text-xs text-muted">暂无近期招聘会</div>
            <div v-else class="fair-mini-list">
              <button
                v-for="f in upcomingFairs"
                :key="f.id"
                type="button"
                class="fair-mini-item"
                @click="store.navigate('jobfairs')"
              >
                <div class="fair-mini-title">{{ f.title }}</div>
                <div class="text-xs text-muted">
                  {{ formatDateTime(f.startTime, true) }} · {{ getFairModeLabel(f.mode) }}
                </div>
              </button>
            </div>
          </div>

          <!-- Recent Views -->
          <div v-if="store.recentViewedJobs.value.length" class="card side-box">
            <div class="side-title" style="margin-bottom: 10px;">最近浏览</div>
            <div class="recent-list">
              <button
                v-for="rj in store.recentViewedJobs.value.slice(0, 4)"
                :key="rj.id"
                type="button"
                class="recent-item"
                @click="store.openJobDetail(rj)"
              >
                <div class="flex-between">
                  <span class="recent-title">{{ rj.title }}</span>
                  <span class="recent-sal td-num">{{ rj.salaryMin }}-{{ rj.salaryMax }}K</span>
                </div>
                <div class="text-xs text-muted">{{ rj.companyName }} · {{ rj.city }}</div>
              </button>
            </div>
          </div>
        </aside>
      </div>
    </section>
  </div>
</template>

<style scoped>
.search-banner {
  background: linear-gradient(180deg, #EDF4FF 0%, #F6F8FC 100%);
  border-bottom: 1px solid var(--border);
  padding: 24px 0 22px;
}

.banner-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 32px;
}

.banner-left {
  flex: 1;
  min-width: 0;
  max-width: 860px;
}

.banner-mode-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.mode-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 34px;
  padding: 0 12px;
  border-radius: 999px;
  border: 1px solid transparent;
  background: rgba(255, 255, 255, 0.72);
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}

.mode-pill.active {
  background: #FFFFFF;
  color: var(--primary);
  border-color: var(--primary-border);
  box-shadow: 0 1px 3px rgba(37, 99, 235, 0.1);
}

.sample-link {
  border: none;
  background: transparent;
  color: var(--primary);
  font-size: 12.5px;
  cursor: pointer;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.search-box {
  display: flex;
  align-items: center;
  background: #FFFFFF;
  border: 1.5px solid #BFDBFE;
  border-radius: 12px;
  padding: 4px 5px 4px 12px;
  box-shadow: 0 4px 14px rgba(37, 99, 235, 0.08);
}

.search-box:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px rgba(37, 99, 235, 0.12);
}

.city-select {
  border: none;
  background: transparent;
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
  padding: 0 8px 0 2px;
  outline: none;
  cursor: pointer;
  flex-shrink: 0;
}

.box-divider {
  width: 1px;
  height: 20px;
  background: var(--border);
  margin: 0 10px;
  flex-shrink: 0;
}

.box-input {
  flex: 1;
  min-width: 0;
  height: 40px;
  border: none;
  outline: none;
  font-size: 14.5px;
  background: transparent;
}

.box-submit {
  height: 40px;
  padding: 0 22px;
  border-radius: 9px;
}

.hot-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
  font-size: 13px;
}

.hot-label {
  color: var(--text-muted);
}

.hot-link {
  border: none;
  background: transparent;
  padding: 4px 6px;
  border-radius: 6px;
  color: var(--text-secondary);
  cursor: pointer;
  font-size: 13px;
  line-height: 1.4;
}

.hot-link:hover {
  color: var(--primary);
  background: rgba(37, 99, 235, 0.06);
}

.hot-clear {
  margin-left: auto;
  border: none;
  background: transparent;
  color: var(--primary);
  font-size: 12.5px;
  cursor: pointer;
}

.parsed-bar {
  margin-top: 12px;
  padding: 8px 12px;
  border-radius: 8px;
  background: #FFFFFF;
  border: 1px solid #DBEAFE;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.parsed-title {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  font-weight: 500;
  color: var(--primary);
}

.parsed-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--primary-soft);
  color: var(--primary-hover);
  font-size: 12px;
}

.parsed-chip button {
  border: none;
  background: transparent;
  color: inherit;
  cursor: pointer;
  padding: 0;
  font-size: 14px;
  line-height: 1;
}

.banner-illus {
  flex-shrink: 0;
}

/* Main 3-Column Body */
.main-body {
  padding-top: 22px;
  padding-bottom: 44px;
}

.campus-strip {
  padding: 12px 18px;
  margin-bottom: 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  background: #F8FAFF;
  border-color: #DBEAFE;
}

.jobs-filter-strip {
  padding: 12px 18px;
  margin-bottom: 18px;
}

.jf-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
}

.jf-field {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.jf-label {
  font-size: 13px;
  color: var(--text-secondary);
  white-space: nowrap;
}

.jf-select {
  width: 152px;
  height: 34px;
  font-size: 13px;
}

.three-col {
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr) 280px;
  gap: 20px;
  align-items: start;
}

.col-left,
.col-center,
.col-right {
  min-width: 0;
}

.col-left,
.col-right {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.cat-card {
  padding: 14px 10px;
  min-width: 0;
  overflow: hidden;
}

.side-title {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text-primary);
}

.cat-card .side-title {
  padding: 0 8px 10px;
}

.cat-list {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.cat-btn {
  width: 100%;
  height: 38px;
  padding: 0 10px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--text-secondary);
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  cursor: pointer;
  text-align: left;
}

.cat-btn:hover {
  background: var(--bg-subtle);
  color: var(--text-primary);
}

.cat-btn.active {
  background: var(--primary-soft);
  color: var(--primary);
  font-weight: 600;
}

.cat-arrow {
  opacity: 0.45;
}

.side-box {
  padding: 16px;
}

.list-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
  min-width: 0;
  overflow: hidden;
}

.list-toolbar .status-tabs {
  flex: 1;
  min-width: 0;
}

.cards-stack {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.load-more-wrap {
  text-align: center;
  padding-top: 6px;
}

/* Right Column Cards */
.profile-head {
  display: flex;
  align-items: center;
  gap: 10px;
}

.p-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: var(--primary-soft);
  color: var(--primary);
  border: 1px solid var(--primary-border);
  font-size: 16px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.p-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.completeness-row {
  margin-top: 14px;
}

.comp-track {
  height: 6px;
  border-radius: 999px;
  background: var(--bg-hover);
  overflow: hidden;
  margin-top: 5px;
}

.comp-fill {
  height: 100%;
  background: var(--primary);
  border-radius: 999px;
}

.mini-stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  margin: 14px 0;
  padding: 10px 0;
  border-top: 1px solid var(--border-light);
  border-bottom: 1px solid var(--border-light);
}

.ms-item {
  border: none;
  background: transparent;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  cursor: pointer;
  padding: 4px;
  border-radius: 6px;
}

.ms-item:hover {
  background: var(--bg-subtle);
}

.ms-item strong {
  font-size: 17px;
  color: var(--text-primary);
}

.ms-item span {
  font-size: 11.5px;
  color: var(--text-muted);
}

.profile-btns {
  display: flex;
  gap: 8px;
}

.fair-mini-list,
.recent-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.fair-mini-item,
.recent-item {
  width: 100%;
  padding: 9px 10px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
  background: var(--bg-subtle);
  text-align: left;
  cursor: pointer;
}

.fair-mini-item:hover,
.recent-item:hover {
  border-color: var(--primary-border);
  background: var(--primary-soft);
}

.fair-mini-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-bottom: 4px;
}

.recent-title {
  font-size: 13px;
  font-weight: 500;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-sal {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--salary);
  flex-shrink: 0;
  margin-left: 6px;
}

@media (max-width: 1120px) {
  .three-col {
    grid-template-columns: 200px minmax(0, 1fr);
  }
  .col-right {
    grid-column: 1 / -1;
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .banner-illus {
    display: none;
  }
}

@media (max-width: 768px) {
  .search-banner {
    padding: 16px 0 14px;
  }
  .three-col {
    grid-template-columns: minmax(0, 1fr);
  }
  .col-left .cat-list {
    flex-direction: row;
    overflow-x: auto;
    gap: 6px;
    max-width: 100%;
    scrollbar-width: none;
  }
  .col-left .cat-list::-webkit-scrollbar {
    display: none;
  }
  .cat-btn {
    width: auto;
    flex-shrink: 0;
    white-space: nowrap;
    height: 38px;
  }
  .cat-arrow,
  .ai-shortcut-box {
    display: none;
  }
  .col-right {
    grid-template-columns: minmax(0, 1fr);
  }
  .search-box {
    flex-wrap: wrap;
    padding: 6px;
    gap: 6px;
  }
  .box-divider {
    display: none;
  }
  .box-input {
    min-width: 0;
    flex: 1 1 140px;
  }
  .list-toolbar {
    flex-direction: column;
    align-items: stretch;
    gap: 0;
  }
  .list-toolbar .status-tabs {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    padding: 4px !important;
    gap: 2px;
    mask-image: none;
    -webkit-mask-image: none;
  }
  .list-toolbar .status-tab {
    justify-content: center;
    padding: 9px 4px;
    font-size: 12.5px;
  }
  .list-toolbar > span {
    padding: 0 12px 8px !important;
    text-align: right;
  }
  .box-submit {
    width: 100%;
  }
}
</style>
