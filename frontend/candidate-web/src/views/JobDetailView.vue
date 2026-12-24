<script setup lang="ts">
import { computed, ref } from 'vue'
import { parseJsonArray } from '../api'
import Icon from '../components/Icon.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import { formatDateTime, getApplicationStatusMeta } from '../utils/format'

const store = useCandidateStore()
const applying = ref(false)

const job = computed(() => store.viewingJob.value)
const skills = computed(() => (job.value ? parseJsonArray(job.value.skillsJson) : []))
const match = computed(() => (job.value ? store.computeJobMatchPreview(job.value) : null))
const existingApp = computed(() => (job.value ? store.appliedJobMap.value[job.value.id] : null))
const isFav = computed(() => (job.value ? store.favoriteJobIds.value.includes(job.value.id) : false))
const company = computed(() =>
  job.value ? store.companies.value.find((c) => c.id === job.value!.companyId) : null
)

const BENEFITS = ['五险一金', '年终奖金', '弹性办公', '带薪年假', '技术培训', '定期体检']

const similarJobs = computed(() => {
  if (!job.value) return []
  return store.allPublicJobs.value
    .filter((j) => j.id !== job.value!.id)
    .sort((a, b) => {
      const sameCatA = a.category === job.value!.category ? 1 : 0
      const sameCatB = b.category === job.value!.category ? 1 : 0
      return sameCatB - sameCatA
    })
    .slice(0, 4)
})

const hrName = computed(() => {
  if (!job.value) return '招聘经理'
  const surnames = ['李', '张', '王', '陈', '周', '刘']
  return `${surnames[job.value.id % surnames.length]}女士`
})

async function handleApply() {
  if (!job.value) return
  if (!store.loggedIn.value) {
    store.requireAuth(() => handleApply(), '请先登录求职者账号后投递职位')
    return
  }
  applying.value = true
  try {
    await store.applyJob(job.value)
  } catch (e: any) {
    store.showToast(`投递提示：${e.message}`, 'error')
  } finally {
    applying.value = false
  }
}
</script>

<template>
  <div>
    <!-- Breadcrumb -->
    <div class="detail-crumb">
      <button type="button" class="link-btn secondary" style="padding-left: 0;" @click="store.navigate('jobs')">
        <Icon name="chevron-left" :size="15" />
        <span>返回职位列表</span>
      </button>
      <span class="text-xs text-muted">/</span>
      <span class="text-xs text-muted">{{ job?.title || '职位详情' }}</span>
    </div>

    <div v-if="!job" class="card empty-state">
      <Icon name="briefcase" :size="32" />
      <div class="empty-state-title">未找到该职位信息</div>
      <p class="empty-state-desc">该职位可能已下线或不存在。</p>
      <button type="button" class="btn btn-sm btn-primary" style="margin-top: 12px;" @click="store.navigate('jobs')">
        返回找工作
      </button>
    </div>

    <!-- 70% / 30% Two-Column Layout -->
    <div v-else class="detail-grid">
      <!-- Left 70%: Core Job Details -->
      <div class="detail-main">
        <!-- Header Card -->
        <div class="card card-padded">
          <div class="dh-top">
            <div>
              <div class="flex-center" style="flex-wrap: wrap;">
                <h1 class="dh-title">{{ job.title }}</h1>
                <span v-if="existingApp" class="status-pill" :class="getApplicationStatusMeta(existingApp.status).tone">
                  <span class="status-dot" />
                  <span>{{ getApplicationStatusMeta(existingApp.status).label }}</span>
                </span>
              </div>
              <div class="dh-meta">
                <span><Icon name="map-pin" :size="14" /> {{ job.city }}</span>
                <span>｜</span>
                <span>{{ job.experienceYears }}</span>
                <span>｜</span>
                <span>{{ job.education }}</span>
                <span>｜</span>
                <span>招 {{ job.headcount || 1 }} 人</span>
                <span>｜</span>
                <span class="td-num">{{ job.viewCount || 0 }} 次浏览</span>
              </div>
            </div>
            <div class="dh-salary td-num">{{ job.salaryMin }}-{{ job.salaryMax }}K</div>
          </div>

          <div class="dh-tags">
            <span v-if="job.category" class="tag tag-primary">{{ job.category }}</span>
            <span v-for="sk in skills" :key="sk" class="tag">{{ sk }}</span>
          </div>

          <div class="dh-actions">
            <button type="button" class="btn" @click="store.toggleFavorite(job.id)">
              <Icon :name="isFav ? 'star-filled' : 'star'" :size="15" :style="{ color: isFav ? 'var(--warning)' : '' }" />
              <span>{{ isFav ? '已收藏' : '收藏职位' }}</span>
            </button>
            <button type="button" class="btn btn-soft" @click="store.startChatWithJob(job)">
              <Icon name="message-circle" :size="15" />
              <span>立即沟通</span>
            </button>
            <button
              v-if="existingApp"
              type="button"
              class="btn btn-primary"
              @click="store.navigate('profile', 'applications')"
            >
              查看投递进度
            </button>
            <button
              v-else
              type="button"
              class="btn btn-primary"
              :disabled="applying"
              @click="handleApply"
            >
              {{ applying ? '正在投递...' : '立即投递简历' }}
            </button>
          </div>
        </div>

        <!-- Description & Requirements -->
        <div class="card card-padded">
          <div class="d-section">
            <h2 class="d-sec-title">职位描述与岗位职责</h2>
            <p class="d-prose">{{ job.description }}</p>
          </div>

          <div class="d-section">
            <h2 class="d-sec-title">任职要求</h2>
            <p class="d-prose">{{ job.requirements || '具备扎实的专业基础与良好的团队协作能力。' }}</p>
          </div>

          <div class="d-section">
            <h2 class="d-sec-title">公司福利</h2>
            <div class="benefit-list">
              <span v-for="b in BENEFITS" :key="b" class="benefit-chip">{{ b }}</span>
            </div>
          </div>

          <div class="d-section">
            <h2 class="d-sec-title">工作地址</h2>
            <div class="map-box">
              <div class="flex-center">
                <Icon name="map-pin" :size="16" style="color: var(--primary);" />
                <strong>{{ company?.address || `${job.city}市高新技术产业园区研发中心` }}</strong>
              </div>
              <div class="text-xs text-muted" style="margin-top: 6px;">
                交通便利，支持面试前在线沟通确认具体楼栋与到达指引 · 发布于 {{ formatDateTime(job.createdAt, true) }}
              </div>
            </div>
          </div>

          <div class="d-section" style="margin-bottom: 0;">
            <h2 class="d-sec-title">公司介绍</h2>
            <p class="d-prose" style="margin-bottom: 0;">
              {{ company?.description || `${job.companyName}深耕 ${job.category || '互联网与人工智能'} 领域，致力于打造高可靠、智能化的产品与技术平台。` }}
            </p>
          </div>
        </div>

        <!-- Hiring Process Guide to Balance Left Column -->
        <div class="card card-padded">
          <h2 class="d-sec-title">投递与 AI 面试流程说明</h2>
          <div class="process-steps">
            <div class="ps-item">
              <span class="ps-num">1</span>
              <div>
                <div class="ps-title">一键投递与智能匹配</div>
                <div class="text-xs text-muted">系统自动结合岗位画像解析你的技能优势与项目契合度。</div>
              </div>
            </div>
            <div class="ps-item">
              <span class="ps-num">2</span>
              <div>
                <div class="ps-title">在线 AI 技术初面</div>
                <div class="text-xs text-muted">初筛通过后随时在线参与多轮问答，免去反复约面等待。</div>
              </div>
            </div>
            <div class="ps-item">
              <span class="ps-num">3</span>
              <div>
                <div class="ps-title">评估报告与快速 Offer</div>
                <div class="text-xs text-muted">面试结束后即时生成四维评估报告，HR 48 小时内推进复试或发 Offer。</div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- Right 30%: Recruiter, Company, Independent AI Match Analysis, Similar Jobs -->
      <aside class="detail-side">
        <!-- Recruiter Card -->
        <div class="card side-card">
          <div class="hr-card-head">
            <div class="hr-avatar">{{ hrName.slice(0, 1) }}</div>
            <div>
              <div class="hr-name">{{ hrName }}</div>
              <div class="text-xs text-muted">{{ job.companyName }} · 招聘经理</div>
            </div>
          </div>
          <button type="button" class="btn btn-sm btn-soft" style="width: 100%; margin-top: 12px;" @click="store.startChatWithJob(job)">
            发消息咨询岗位细节
          </button>
        </div>

        <!-- Enterprise Info Card -->
        <div class="card side-card">
          <div class="side-card-title">企业基本信息</div>
          <div class="co-row">
            <div class="co-badge">{{ job.companyName.slice(0, 2) }}</div>
            <div>
              <div class="co-name">{{ job.companyName }}</div>
              <div class="text-xs text-muted">{{ company?.industry || job.category }} · {{ company?.scale || '500-999人' }}</div>
            </div>
          </div>
          <div class="co-meta-rows">
            <div class="flex-between text-xs">
              <span class="text-muted">所在城市</span>
              <span>{{ company?.city || job.city }}</span>
            </div>
            <div class="flex-between text-xs">
              <span class="text-muted">资质认证</span>
              <span style="color: var(--success);">已通过企业认证</span>
            </div>
          </div>
        </div>

        <!-- Independent AI Job Match Analysis Module -->
        <div v-if="match" class="card side-card ai-match-card">
          <div class="flex-between">
            <span class="side-card-title" style="margin-bottom: 0;">AI 岗位匹配分析</span>
            <span class="text-xs text-muted">{{ store.loggedIn.value ? match.basisLabel : '需登录后分析' }}</span>
          </div>

          <div class="ai-overall-row" style="margin-top: 12px;">
            <span class="text-sm text-secondary">综合匹配度</span>
            <strong class="ai-overall-score td-num">
              {{ !store.loggedIn.value ? '登录后查看' : match.score > 0 ? `${match.score}%` : '待完善简历' }}
            </strong>
          </div>

          <table v-if="match.dimensions.length" class="match-table">
            <thead>
              <tr>
                <th>分析维度</th>
                <th>匹配情况</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="d in match.dimensions" :key="d.dimension">
                <td class="dim-col">{{ d.dimension }}</td>
                <td>
                  <span class="match-badge" :class="d.status">{{ d.label }}</span>
                </td>
              </tr>
            </tbody>
          </table>

          <div class="ai-match-actions">
            <button
              type="button"
              class="btn btn-sm"
              style="width: 100%;"
              @click="store.openAssistantWithAction('job-analysis', job)"
            >
              查看详细分析
            </button>
            <button
              type="button"
              class="btn btn-sm btn-soft"
              style="width: 100%;"
              @click="store.openAssistantWithAction('resume', job)"
            >
              针对此岗位优化简历
            </button>
            <button
              type="button"
              class="btn btn-sm btn-primary"
              style="width: 100%;"
              @click="store.openAssistantWithAction('mock-interview', job)"
            >
              生成模拟面试
            </button>
          </div>
        </div>

        <!-- Similar Jobs -->
        <div v-if="similarJobs.length" class="card side-card">
          <div class="side-card-title">相似职位推荐</div>
          <div class="sim-list">
            <button
              v-for="sj in similarJobs"
              :key="sj.id"
              type="button"
              class="sim-item"
              @click="store.openJobDetail(sj)"
            >
              <div class="sim-top">
                <span class="sim-title">{{ sj.title }}</span>
                <span class="sim-sal td-num">{{ sj.salaryMin }}-{{ sj.salaryMax }}K</span>
              </div>
              <div class="text-xs text-muted" style="margin-top: 4px;">{{ sj.companyName }} · {{ sj.city }}</div>
            </button>
          </div>
        </div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.detail-crumb {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
}

.detail-grid {
  display: grid;
  grid-template-columns: minmax(0, 7fr) minmax(290px, 3fr);
  gap: 20px;
  align-items: start;
}

.detail-main,
.detail-side {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.dh-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
}

.dh-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: var(--text-primary);
}

.dh-salary {
  font-size: 24px;
  font-weight: 700;
  color: var(--salary);
  white-space: nowrap;
}

.dh-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
  font-size: 13.5px;
  color: var(--text-secondary);
}

.dh-meta span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.dh-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 14px;
}

.dh-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--border-light);
}

.d-section {
  margin-bottom: 24px;
}

.d-sec-title {
  margin: 0 0 10px;
  font-size: 16px;
  font-weight: 600;
  color: var(--text-primary);
}

.d-prose {
  margin: 0;
  font-size: 14.5px;
  line-height: 1.8;
  color: var(--text-secondary);
  white-space: pre-line;
}

.benefit-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.benefit-chip {
  padding: 5px 12px;
  border-radius: 6px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
  font-size: 13px;
  color: var(--text-secondary);
}

.map-box {
  padding: 14px 16px;
  border-radius: 10px;
  background: #F8FAFF;
  border: 1px solid #E5EEFF;
}

.side-card {
  padding: 18px;
}

.side-card-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 12px;
}

.hr-card-head,
.co-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.hr-avatar,
.co-badge {
  width: 40px;
  height: 40px;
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
}

.hr-avatar {
  border-radius: 50%;
}

.hr-name,
.co-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text-primary);
}

.co-meta-rows {
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px solid var(--border-light);
  display: flex;
  flex-direction: column;
  gap: 7px;
}

/* AI Match Module */
.ai-match-card {
  border-color: #DBEAFE;
  background: linear-gradient(180deg, #F8FBFF 0%, #FFFFFF 40%);
}

.ai-overall-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  padding: 10px 12px;
  border-radius: 8px;
  background: #FFFFFF;
  border: 1px solid #E5EEFF;
  margin-bottom: 12px;
}

.ai-overall-score {
  font-size: 20px;
  color: var(--primary);
}

.match-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12.5px;
  margin-bottom: 14px;
}

.match-table th {
  text-align: left;
  padding: 7px 6px;
  color: var(--text-muted);
  font-weight: 500;
  border-bottom: 1px solid var(--border-light);
}

.match-table td {
  padding: 7px 6px;
  border-bottom: 1px solid var(--border-light);
}

.match-table tr:last-child td {
  border-bottom: none;
}

.dim-col {
  font-weight: 500;
  color: var(--text-primary);
}

.match-badge {
  display: inline-block;
  padding: 1px 7px;
  border-radius: 4px;
  font-size: 11.5px;
}

.match-badge.high {
  background: var(--success-bg);
  color: #15803D;
}

.match-badge.medium {
  background: var(--info-bg);
  color: var(--primary);
}

.match-badge.missing {
  background: var(--bg-hover);
  color: var(--text-muted);
}

.ai-match-actions {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sim-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sim-item {
  width: 100%;
  padding: 10px 12px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
  background: var(--bg-subtle);
  text-align: left;
  cursor: pointer;
}

.sim-item:hover {
  border-color: var(--primary-border);
  background: var(--primary-soft);
}

.sim-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 8px;
}

.sim-title {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-primary);
  min-width: 0;
  flex: 1;
}

.sim-sal {
  font-size: 13px;
  font-weight: 600;
  color: var(--salary);
  white-space: nowrap;
  flex-shrink: 0;
}

.process-steps {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.ps-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px;
  border-radius: 8px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
}

.ps-num {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--primary-soft);
  color: var(--primary);
  font-size: 12px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ps-title {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 3px;
}

@media (max-width: 960px) {
  .detail-grid {
    grid-template-columns: 1fr;
  }
  .process-steps {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .dh-top {
    flex-direction: column;
  }
  .dh-actions .btn {
    flex: 1;
  }
}
</style>
