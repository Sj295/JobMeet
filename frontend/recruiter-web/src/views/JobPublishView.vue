<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { http, parseJsonArray, parseJsonObject, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import type { JobPersona } from '../types'

const store = useRecruiterStore()

const previewMode = ref<'card' | 'detail'>('detail')
const generating = ref(false)
const publishing = ref(false)
const checkAlerts = ref<{ type: 'ok' | 'warn'; text: string }[]>([])

const isEditingPublished = computed(() => Boolean(store.editingJob.value))

const form = reactive({
  editingJobId: null as number | null,
  draftId: undefined as string | undefined,
  title: '',
  category: 'AI/大模型',
  city: '北京',
  salaryMin: 25,
  salaryMax: 40,
  experienceYears: '3-5年',
  education: '本科',
  headcount: 2,
  keywordsText: '',
  extraRequirements: '',
  description: '',
  requirements: '',
  persona: null as JobPersona | null,
  complianceNotes: [] as string[]
})

function fillSampleTemplate() {
  form.title = 'AI 智能体平台高级工程师'
  form.category = 'AI/大模型'
  form.city = '北京'
  form.salaryMin = 28
  form.salaryMax = 45
  form.experienceYears = '3-5年'
  form.education = '本科'
  form.headcount = 2
  form.keywordsText = 'Python, LangGraph, FastAPI, Kafka, Redis'
  form.extraRequirements = '具备高可用微服务协同与降级兜底设计经验'
  store.showToast('已填入示例岗位信息，可点击「AI 生成 JD」自动撰写职责与要求', 'info')
}

watch(
  () => store.editingJob.value,
  (j) => {
    if (!j) {
      form.editingJobId = null
      if (!store.editingDraft.value) {
        form.draftId = undefined
        form.title = ''
        form.category = 'AI/大模型'
        form.city = '北京'
        form.salaryMin = 25
        form.salaryMax = 40
        form.experienceYears = '3-5年'
        form.education = '本科'
        form.headcount = 2
        form.keywordsText = ''
        form.extraRequirements = ''
        form.description = ''
        form.requirements = ''
        form.persona = null
        form.complianceNotes = []
      }
      return
    }
    form.editingJobId = j.id
    form.draftId = undefined
    form.title = j.title
    form.category = j.category
    form.city = j.city
    form.salaryMin = j.salaryMin
    form.salaryMax = j.salaryMax
    form.experienceYears = j.experienceYears
    form.education = j.education
    form.headcount = j.headcount
    form.keywordsText = parseJsonArray(j.skillsJson).join(', ')
    form.extraRequirements = ''
    form.description = j.description
    form.requirements = j.requirements
    form.persona = parseJsonObject<JobPersona>(j.aiPersonaJson)
  },
  { immediate: true }
)

watch(
  () => store.editingDraft.value,
  (d) => {
    if (!d) return
    form.editingJobId = null
    form.draftId = d.draftId
    form.title = d.title
    form.category = d.category
    form.city = d.city
    form.salaryMin = d.salaryMin
    form.salaryMax = d.salaryMax
    form.experienceYears = d.experienceYears
    form.education = d.education
    form.headcount = d.headcount
    form.keywordsText = d.keywordsText
    form.extraRequirements = d.extraRequirements
    form.description = d.description
    form.requirements = d.requirements
    form.persona = d.persona
  },
  { immediate: true }
)

const parsedSkills = computed(() =>
  form.keywordsText
    .split(/[,，、]/)
    .map((s) => s.trim())
    .filter(Boolean)
)

const personaWeights = computed(() => {
  if (!form.persona) return []
  return [
    { label: '核心技能权重', pct: Math.round((form.persona.skillWeight ?? 0.5) * 100) },
    { label: '项目经验权重', pct: Math.round((form.persona.experienceWeight ?? 0.25) * 100) },
    { label: '学历背景权重', pct: Math.round((form.persona.educationWeight ?? 0.15) * 100) },
    { label: '行业领域权重', pct: Math.round((form.persona.domainWeight ?? 0.1) * 100) }
  ]
})

async function handleAiGenerate() {
  if (generating.value) return
  if (form.title.trim().length < 2) {
    store.showToast('请先填写至少 2 个字的职位名称', 'warning')
    return
  }
  if (!Number.isInteger(form.salaryMin) || !Number.isInteger(form.salaryMax)
    || form.salaryMin <= 0 || form.salaryMax < form.salaryMin) {
    store.showToast('薪资请填写正整数，上限不能低于下限', 'warning')
    return
  }
  generating.value = true
  try {
    const res = await unwrap<any>(
      http.post('/jobs/ai-generate', {
        title: form.title.trim(),
        companyName: store.companyName.value,
        city: form.city.trim(),
        experienceYears: form.experienceYears.trim() || '3-5年',
        education: form.education.trim() || '本科',
        salaryMin: form.salaryMin,
        salaryMax: form.salaryMax,
        keywords: parsedSkills.value,
        extraRequirements: form.extraRequirements
      })
    )
    const body = res.data || res
    form.description = body.description || ''
    form.requirements = body.requirements || ''
    form.persona = body.persona || null
    form.complianceNotes = body.complianceNotes || []
    if (Array.isArray(body.skills) && body.skills.length) {
      form.keywordsText = body.skills.join(', ')
    }
    store.showToast(
      res.engine === 'llm'
        ? 'AI 大模型已生成职位描述与能力画像'
        : '已生成职位描述与能力画像（当前为规则兜底）',
      res.engine === 'llm' ? 'success' : 'warning'
    )
  } catch (e: any) {
    store.showToast(`AI 生成失败：${e.message}`, 'error')
  } finally {
    generating.value = false
  }
}

function polishExpression() {
  if (!form.description.trim()) {
    handleAiGenerate()
    return
  }
  const lines = form.description
    .split(/\n+/)
    .map((l) => l.trim())
    .filter(Boolean)
    .map((l, idx) => (/^\d+[\.、]/.test(l) ? l : `${idx + 1}. ${l}`))
  form.description = lines.join('\n')
  store.showToast('已按清晰条理优化岗位职责表达格式', 'success')
}

function extractSkillTags() {
  const known = ['Java', 'Spring Boot', 'Spring Cloud', 'Python', 'FastAPI', 'LangGraph', 'LangChain', 'RAG', 'Agent', 'MCP', 'Redis', 'MySQL', 'Kafka', 'Elasticsearch', 'Docker', 'Kubernetes', 'Vue', 'TypeScript', 'React', 'Go', 'PyTorch']
  const text = `${form.title} ${form.description} ${form.requirements}`.toLowerCase()
  const found = known.filter((k) => text.includes(k.toLowerCase()))
  const merged = Array.from(new Set([...parsedSkills.value, ...found]))
  form.keywordsText = merged.join(', ')
  store.showToast(`已提取并合并 ${merged.length} 个技能标签`, 'success')
}

function runComplianceAndConsistencyCheck() {
  const issues: { type: 'ok' | 'warn'; text: string }[] = []
  const text = `${form.title} ${form.description} ${form.requirements}`
  const banned = ['限男性', '限女性', '押金', '培训贷', '刷单', '仅限985']
  for (const b of banned) {
    if (text.includes(b)) issues.push({ type: 'warn', text: `合规风险：包含敏感/歧视性表述「${b}」` })
  }
  if (form.salaryMax - form.salaryMin > 35) {
    issues.push({ type: 'warn', text: `薪资区间跨度较大（${form.salaryMin}K-${form.salaryMax}K），可能降低求职者信任度` })
  }
  if (form.title.includes('实习') && /\b(3-5年|5年以上)\b/.test(form.experienceYears)) {
    issues.push({ type: 'warn', text: '要求矛盾：职位名称为「实习」，但工作年限要求过高' })
  }
  if (form.title.includes('高级') && form.salaryMax < 15) {
    issues.push({ type: 'warn', text: '要求矛盾：高级岗位薪资上限低于市场常规水平' })
  }
  if (form.description.trim().length < 20) {
    issues.push({ type: 'warn', text: '内容过短：建议补充岗位职责（不少于 20 字）' })
  }
  if (!issues.length) {
    issues.push({ type: 'ok', text: '合规性与要求一致性检查全部通过，未发现敏感词或条件矛盾。' })
  }
  checkAlerts.value = issues
}

function handleSaveDraft() {
  store.saveJobDraft({
    draftId: form.draftId,
    title: form.title,
    category: form.category,
    city: form.city,
    salaryMin: form.salaryMin,
    salaryMax: form.salaryMax,
    experienceYears: form.experienceYears,
    education: form.education,
    headcount: form.headcount,
    keywordsText: form.keywordsText,
    extraRequirements: form.extraRequirements,
    description: form.description,
    requirements: form.requirements,
    persona: form.persona
  })
}

async function handlePublish() {
  if (!form.title.trim() || !form.city.trim() || !form.category.trim()) {
    store.showToast('职位名称、类别和工作地点不能为空', 'warning')
    return
  }
  if (form.salaryMin <= 0 || form.salaryMax < form.salaryMin) {
    store.showToast('薪资区间无效', 'warning')
    return
  }
  if (!form.headcount || form.headcount <= 0) {
    store.showToast('招聘人数必须大于 0', 'warning')
    return
  }
  publishing.value = true
  try {
    const payload = {
      companyId: store.currentUser.value?.companyId || 1,
      companyName: store.companyName.value,
      title: form.title.trim(),
      category: form.category.trim(),
      city: form.city.trim(),
      salaryMin: form.salaryMin,
      salaryMax: form.salaryMax,
      experienceYears: form.experienceYears.trim() || '3-5年',
      education: form.education.trim() || '本科',
      headcount: form.headcount,
      skills: parsedSkills.value,
      description: form.description.trim() || '负责核心 AI 智能体与分布式业务系统设计与研发。',
      requirements: form.requirements.trim() || '熟悉主流后端与 AI 应用开发技术栈。',
      aiPersona: form.persona
    }
    if (form.editingJobId) {
      const updated = await unwrap<any>(http.put(`/jobs/${form.editingJobId}`, payload))
      const idx = store.jobs.value.findIndex((j) => j.id === updated.id)
      if (idx >= 0) store.jobs.value.splice(idx, 1, updated)
      store.editingJob.value = null
      store.showToast(`职位「${updated.title}」修改已保存`, 'success')
      store.setMenu('jobs')
      return
    }
    const saved = await unwrap<any>(http.post('/jobs', payload))
    store.jobs.value.unshift(saved)
    if (form.draftId) store.deleteJobDraft(form.draftId)
    store.editingDraft.value = null
    store.showToast(`职位「${saved.title}」发布成功，已同步至求职者搜索与管理端合规列表`, 'success')
    store.setMenu('jobs')
  } catch (e: any) {
    store.showToast(`${form.editingJobId ? '保存修改' : '发布'}失败：${e.message}`, 'error')
  } finally {
    publishing.value = false
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">{{ isEditingPublished ? '编辑职位信息' : '发布新职位' }}</h1>
        <p class="page-subtitle">
          {{
            isEditingPublished
              ? `正在修改已发布职位 #${form.editingJobId}，保存后将实时同步至求职者搜索。`
              : '左侧编辑并调用 AI 辅助编写与合规检查，右侧实时预览求职者视角的卡片与详情效果。'
          }}
        </p>
      </div>
      <div class="page-actions">
        <button v-if="!isEditingPublished" type="button" class="btn btn-sm" @click="fillSampleTemplate">填入示例</button>
        <button v-if="!isEditingPublished" type="button" class="btn btn-sm" @click="handleSaveDraft">存为草稿</button>
        <button v-else type="button" class="btn btn-sm" @click="store.editingJob.value = null; store.setMenu('jobs')">返回列表</button>
        <button type="button" class="btn btn-sm btn-primary" :disabled="publishing" @click="handlePublish">
          {{ publishing ? '提交中...' : isEditingPublished ? '保存职位修改' : '确认发布职位' }}
        </button>
      </div>
    </div>

    <div class="pub-grid">
      <!-- Left: Editor + AI Tools + Persona -->
      <div class="card card-padded">
        <div class="form-section">
          <h3 class="form-section-title">基础岗位信息</h3>
          <div class="form-row-2 form-group">
            <div>
              <label class="form-label">职位名称 <span class="form-required">*</span></label>
              <input v-model="form.title" class="input" type="text" placeholder="例如：Java 后端开发工程师" />
            </div>
            <div>
              <label class="form-label">职位类别 <span class="form-required">*</span></label>
              <input v-model="form.category" class="input" type="text" placeholder="例如：AI/大模型" />
            </div>
          </div>

          <div class="form-row-3 form-group">
            <div>
              <label class="form-label">工作地点 <span class="form-required">*</span></label>
              <input v-model="form.city" class="input" type="text" placeholder="北京 / 南京" />
            </div>
            <div>
              <label class="form-label">经验要求</label>
              <input v-model="form.experienceYears" class="input" type="text" placeholder="3-5年 / 实习" />
            </div>
            <div>
              <label class="form-label">学历要求</label>
              <select v-model="form.education" class="select">
                <option value="大专">大专</option>
                <option value="本科">本科</option>
                <option value="硕士">硕士</option>
                <option value="博士">博士</option>
                <option value="不限">不限</option>
              </select>
            </div>
          </div>

          <div class="form-row-3 form-group">
            <div>
              <label class="form-label">月薪下限 (K)</label>
              <input v-model.number="form.salaryMin" class="input" type="number" min="1" />
            </div>
            <div>
              <label class="form-label">月薪上限 (K)</label>
              <input v-model.number="form.salaryMax" class="input" type="number" min="1" />
            </div>
            <div>
              <label class="form-label">招聘人数 (HC)</label>
              <input v-model.number="form.headcount" class="input" type="number" min="1" />
            </div>
          </div>

          <div class="form-group">
            <label class="form-label">核心技能标签（逗号分隔）</label>
            <input v-model="form.keywordsText" class="input" type="text" />
          </div>

          <div class="form-group">
            <label class="form-label">补充招聘诉求（供 AI 生成参考）</label>
            <input v-model="form.extraRequirements" class="input" type="text" />
          </div>
        </div>

        <!-- AI Toolbar right above JD Editor -->
        <div class="form-section">
          <div class="flex-between" style="margin-bottom: 10px; flex-wrap: wrap; gap: 8px;">
            <h3 class="form-section-title" style="border: none; margin: 0; padding: 0;">职位描述与任职要求</h3>
            <div class="ai-toolbar">
              <button type="button" class="btn btn-sm btn-primary" :disabled="generating" @click="handleAiGenerate">
                <Icon name="sparkles" :size="14" />
                <span>{{ generating ? 'AI 生成中...' : 'AI 生成 JD' }}</span>
              </button>
              <button type="button" class="btn btn-sm" @click="polishExpression">优化表达</button>
              <button type="button" class="btn btn-sm" @click="extractSkillTags">提取标签</button>
              <button type="button" class="btn btn-sm" @click="runComplianceAndConsistencyCheck">合规与矛盾检查</button>
            </div>
          </div>

          <div v-if="checkAlerts.length" class="alerts-stack mb-16">
            <div v-for="(al, i) in checkAlerts" :key="i" class="check-banner" :class="al.type">
              {{ al.text }}
            </div>
          </div>

          <div class="form-group">
            <label class="form-label">岗位职责</label>
            <textarea v-model="form.description" class="textarea" rows="5" placeholder="点击「AI 生成 JD」自动撰写，或手动编辑..." />
          </div>

          <div class="form-group">
            <label class="form-label">任职要求</label>
            <textarea v-model="form.requirements" class="textarea" rows="5" placeholder="列出核心技术要求、项目经验与加分项..." />
          </div>
        </div>

        <!-- Rendered AI Capability Persona (previously hidden!) -->
        <div v-if="form.persona" class="persona-box">
          <div class="flex-between" style="margin-bottom: 10px;">
            <strong style="font-size: 13.5px;">AI 岗位能力画像权重（将用于后续候选人自动匹配）</strong>
            <span class="tag tag-primary">已生成</span>
          </div>
          <div class="weight-grid">
            <div v-for="w in personaWeights" :key="w.label" class="w-item">
              <div class="flex-between text-xs">
                <span class="text-secondary">{{ w.label }}</span>
                <strong class="td-num">{{ w.pct }}%</strong>
              </div>
              <div class="w-track"><div class="w-fill" :style="{ width: `${w.pct}%` }" /></div>
            </div>
          </div>
          <div v-if="form.persona.coreSkills?.length" class="text-xs" style="margin-top: 10px;">
            <span class="text-muted">核心必备：</span>
            <span v-for="s in form.persona.coreSkills" :key="s" class="tag tag-primary" style="margin-right: 4px;">{{ s }}</span>
          </div>
          <div v-if="form.persona.bonusSkills?.length" class="text-xs" style="margin-top: 6px;">
            <span class="text-muted">加分技能：</span>
            <span v-for="s in form.persona.bonusSkills" :key="s" class="tag" style="margin-right: 4px;">{{ s }}</span>
          </div>
          <div v-if="form.complianceNotes.length" class="text-xs" style="margin-top: 8px; color: var(--success);">
            <div v-for="n in form.complianceNotes" :key="n">✓ {{ n }}</div>
          </div>
        </div>
      </div>

      <!-- Right: Live Candidate Perspective Preview -->
      <aside class="preview-col">
        <div class="card card-padded">
          <div class="flex-between mb-16">
            <div>
              <h3 class="section-title" style="font-size: 15px;">求职者视角实时预览</h3>
              <div class="text-xs text-muted">发布前核对薪资展示、标签与排版效果</div>
            </div>
            <div class="seg">
              <button type="button" class="seg-btn" :class="{ active: previewMode === 'card' }" @click="previewMode = 'card'">卡片</button>
              <button type="button" class="seg-btn" :class="{ active: previewMode === 'detail' }" @click="previewMode = 'detail'">完整详情</button>
            </div>
          </div>

          <div class="pv-surface">
            <div class="flex-between">
              <strong style="font-size: 16.5px; color: #172033;">{{ form.title || '职位名称预览' }}</strong>
              <strong class="td-num" style="font-size: 17px; color: #EA580C;">{{ form.salaryMin }}-{{ form.salaryMax }}K</strong>
            </div>

            <div class="text-xs text-secondary" style="margin-top: 6px;">
              {{ form.city || '城市' }} ｜ {{ form.education }} ｜ {{ form.experienceYears }} ｜ 招 {{ form.headcount }} 人
            </div>

            <div style="display: flex; flex-wrap: wrap; gap: 6px; margin-top: 10px;">
              <span v-for="sk in parsedSkills" :key="sk" class="tag">{{ sk }}</span>
            </div>

            <div class="pv-company">
              <div class="pv-co-logo">{{ store.companyName.value.slice(0, 2) }}</div>
              <div>
                <div style="font-size: 13.5px; font-weight: 600;">{{ store.companyName.value }}</div>
                <div class="text-xs text-muted">{{ form.category }} · {{ store.companyProfile.value?.scale || '500-999人' }} · 企业认证</div>
              </div>
            </div>

            <template v-if="previewMode === 'detail'">
              <div class="pv-sec">
                <div class="pv-sec-title">岗位职责</div>
                <div class="pv-prose">{{ form.description || '待补充岗位职责描述...' }}</div>
              </div>
              <div class="pv-sec">
                <div class="pv-sec-title">任职要求</div>
                <div class="pv-prose">{{ form.requirements || '待补充任职要求...' }}</div>
              </div>
              <div class="pv-sec">
                <div class="pv-sec-title">企业福利</div>
                <div style="display: flex; flex-wrap: wrap; gap: 6px;">
                  <span v-for="b in ['五险一金', '年终奖', '弹性办公', '带薪年假']" :key="b" class="tag">{{ b }}</span>
                </div>
              </div>
            </template>
          </div>
        </div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.pub-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(320px, 0.95fr);
  gap: 18px;
  align-items: start;
}

.ai-toolbar { display: flex; flex-wrap: wrap; gap: 6px; }
.alerts-stack { display: flex; flex-direction: column; gap: 6px; }
.check-banner { padding: 8px 12px; border-radius: 6px; font-size: 12.5px; }
.check-banner.ok { background: var(--success-bg); border: 1px solid var(--success-border); color: #15803D; }
.check-banner.warn { background: var(--warning-bg); border: 1px solid var(--warning-border); color: #B45309; }

.persona-box {
  padding: 14px 16px; border-radius: 8px; background: #F8FAFF; border: 1px solid #DBEAFE;
}
.weight-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px 16px; }
.w-track { height: 6px; border-radius: 3px; background: #E2E8F0; overflow: hidden; margin-top: 4px; }
.w-fill { height: 100%; background: var(--primary); }

.preview-col { position: sticky; top: 76px; }
.seg { display: inline-flex; padding: 3px; border-radius: 6px; background: var(--bg-hover); gap: 2px; }
.seg-btn { height: 26px; padding: 0 10px; border: none; border-radius: 4px; background: transparent; font-size: 12px; color: var(--text-secondary); cursor: pointer; }
.seg-btn.active { background: #FFFFFF; color: var(--primary); font-weight: 500; }

.pv-surface {
  padding: 16px; border-radius: 10px; background: #F6F8FC; border: 1px solid var(--border);
}
.pv-company {
  display: flex; align-items: center; gap: 10px; margin-top: 12px; padding-top: 12px; border-top: 1px solid var(--border);
}
.pv-co-logo {
  width: 34px; height: 34px; border-radius: 8px; background: var(--primary-soft); color: var(--primary);
  font-size: 12px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center;
}
.pv-sec { margin-top: 14px; padding-top: 12px; border-top: 1px solid var(--border); }
.pv-sec-title { font-size: 13px; font-weight: 600; color: var(--text-primary); margin-bottom: 6px; }
.pv-prose { font-size: 13px; color: var(--text-secondary); line-height: 1.65; white-space: pre-line; }

@media (max-width: 1080px) {
  .pub-grid { grid-template-columns: 1fr; }
  .preview-col { position: static; }
}
</style>
