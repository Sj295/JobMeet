<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { http, parseJsonArray, unwrap } from '../api'
import Icon from '../components/Icon.vue'
import ScoreRing from '../components/ScoreRing.vue'
import { useCandidateStore } from '../composables/useCandidateStore'
import type { CandidateResume, ResumeDiagnosis } from '../types'

const props = withDefaults(defineProps<{ embedded?: boolean }>(), { embedded: false })
const store = useCandidateStore()

const EDUCATION_OPTIONS = ['大专', '本科', '硕士', '博士', '其他']

const effectiveEducationOptions = computed(() => {
  const cur = (form.education || '').trim()
  if (cur && !EDUCATION_OPTIONS.includes(cur)) {
    return [cur, ...EDUCATION_OPTIONS]
  }
  return EDUCATION_OPTIONS
})

const saving = ref(false)
const diagnosing = ref(false)
const uploading = ref(false)
const isCreatingNew = ref(false)
const pendingUploadDiagnosis = ref<ResumeDiagnosis | null>(null)
const skillInput = ref('')
const diagnosis = ref<ResumeDiagnosis | null>(null)

const form = reactive({
  id: null as number | null,
  fullName: '',
  targetRole: 'AI应用与智能体开发工程师',
  city: '北京',
  experienceYears: 2,
  education: '本科',
  expectedSalaryMin: 20,
  expectedSalaryMax: 35,
  skills: [] as string[],
  rawText: ''
})

function loadFromResume(r: CandidateResume | null) {
  if (!r) {
    form.id = null
    form.fullName = store.user.value?.realName || store.user.value?.username || ''
    form.targetRole = 'AI应用与智能体开发工程师'
    form.city = '北京'
    form.experienceYears = 2
    form.education = '本科'
    form.expectedSalaryMin = 20
    form.expectedSalaryMax = 35
    form.skills = []
    form.rawText = ''
    diagnosis.value = null
    return
  }
  form.id = r.id
  form.fullName = r.fullName || store.user.value?.realName || ''
  form.targetRole = r.targetRole || 'AI应用与智能体开发工程师'
  form.city = r.city || '北京'
  form.experienceYears = r.experienceYears ?? 0
  form.education = r.education || '本科'
  form.expectedSalaryMin = r.expectedSalaryMin ?? 15
  form.expectedSalaryMax = r.expectedSalaryMax ?? 25
  form.skills = parseJsonArray(r.skillsJson)
  form.rawText = r.rawText || r.summary || ''
  diagnosis.value = store.parseDiagnosis(r)
}

watch(
  () => store.activeResume.value,
  (r) => {
    if (isCreatingNew.value) return
    loadFromResume(r)
    if (pendingUploadDiagnosis.value && !diagnosis.value) {
      diagnosis.value = pendingUploadDiagnosis.value
    }
  },
  { immediate: true }
)

function startNewResume() {
  isCreatingNew.value = true
  pendingUploadDiagnosis.value = null
  loadFromResume(null)
  store.showToast('已新建空白简历草稿，填写后点击保存即可', 'info')
}

function selectResume(id: number) {
  isCreatingNew.value = false
  pendingUploadDiagnosis.value = null
  store.selectedResumeId.value = id
  const target = store.resumes.value.find((r) => r.id === id) || null
  loadFromResume(target)
}

function addSkillsFromInput() {
  const parts = skillInput.value
    .split(/[,，、;；]/)
    .map((s) => s.trim())
    .filter(Boolean)
  for (const p of parts) {
    if (!form.skills.includes(p) && form.skills.length < 20) {
      form.skills.push(p)
    }
  }
  skillInput.value = ''
}

function removeSkill(sk: string) {
  form.skills = form.skills.filter((x) => x !== sk)
}

async function handleSave(): Promise<CandidateResume | null> {
  if (!store.loggedIn.value) {
    store.openAuthModal('login')
    return null
  }
  if (skillInput.value.trim()) addSkillsFromInput()
  if (!form.fullName.trim() || !form.targetRole.trim() || !form.city.trim()) {
    store.showToast('请完整填写姓名、目标岗位与所在城市', 'warning')
    return null
  }
  if (form.experienceYears < 0 || form.experienceYears > 60) {
    store.showToast('工作年限应在 0 到 60 年之间', 'warning')
    return null
  }
  if (form.expectedSalaryMin <= 0 || form.expectedSalaryMax < form.expectedSalaryMin) {
    store.showToast('期望薪资区间无效：上限必须大于等于下限', 'warning')
    return null
  }
  saving.value = true
  try {
    const keepDiag = pendingUploadDiagnosis.value || diagnosis.value
    const saved = await store.saveResume({
      id: form.id,
      fullName: form.fullName,
      targetRole: form.targetRole,
      city: form.city,
      experienceYears: form.experienceYears,
      education: form.education,
      expectedSalaryMin: form.expectedSalaryMin,
      expectedSalaryMax: form.expectedSalaryMax,
      skills: [...form.skills],
      rawText: form.rawText
    })
    isCreatingNew.value = false
    if (saved) {
      form.id = saved.id
      if (keepDiag && !store.parseDiagnosis(saved)) {
        diagnosis.value = keepDiag
      }
    }
    return saved
  } catch (e: any) {
    store.showToast(`保存简历失败：${e.message}`, 'error')
    return null
  } finally {
    saving.value = false
  }
}

async function handleDiagnose() {
  if (!store.loggedIn.value) {
    store.openAuthModal('login')
    return
  }
  diagnosing.value = true
  try {
    const saved = await handleSave()
    const targetId = saved?.id || form.id
    if (!targetId) return
    const diag = await store.diagnoseResume(targetId)
    if (diag) {
      diagnosis.value = diag
      pendingUploadDiagnosis.value = null
      store.showToast(`AI 简历诊断完成，综合评分 ${diag.score} 分`, 'success')
    }
  } catch (e: any) {
    store.showToast(`AI 简历诊断失败：${e.message}`, 'error')
  } finally {
    diagnosing.value = false
  }
}

async function handleFileUpload(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (!store.loggedIn.value) {
    store.openAuthModal('login')
    input.value = ''
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    store.showToast('简历文件不能超过 10MB', 'warning')
    input.value = ''
    return
  }
  uploading.value = true
  try {
    const fd = new FormData()
    fd.append('file', file)
    fd.append('targetRole', form.targetRole.trim() || 'AI应用与智能体开发工程师')
    const res = await unwrap<any>(http.post('/ai/resume/parse-file', fd))
    const parsed = res.data || res
    if (parsed.fullName) form.fullName = parsed.fullName
    if (parsed.city) form.city = parsed.city
    if (typeof parsed.experienceYears === 'number') form.experienceYears = parsed.experienceYears
    if (parsed.education) form.education = parsed.education
    if (Array.isArray(parsed.skills) && parsed.skills.length) {
      form.skills = parsed.skills.slice(0, 20)
    }
    if (parsed.rawText) form.rawText = parsed.rawText
    else if (parsed.summary) form.rawText = parsed.summary
    if (parsed.diagnosis) {
      diagnosis.value = parsed.diagnosis
      pendingUploadDiagnosis.value = parsed.diagnosis
    }
    store.showToast(
      res.engine === 'llm'
        ? `AI 大模型已解析「${file.name}」，确认信息后请点击保存`
        : `已解析「${file.name}」（规则兜底），确认信息后请点击保存`,
      'success'
    )
  } catch (e: any) {
    store.showToast(`简历文件解析失败：${e.message}`, 'error')
  } finally {
    uploading.value = false
    input.value = ''
  }
}
</script>

<template>
  <div>
    <div class="page-header" :class="{ 'embedded-head': props.embedded }">
      <div>
        <component :is="props.embedded ? 'h2' : 'h1'" :class="props.embedded ? 'section-title' : 'page-title'">
          在线简历与 AI 诊断
        </component>
        <p :class="props.embedded ? 'section-subtitle' : 'page-subtitle'">
          支持上传 PDF / DOCX / TXT / MD 简历自动提取，并获取面向目标岗位的结构化优化建议。
        </p>
      </div>
      <div class="page-actions">
        <label class="btn" :class="{ disabled: uploading }">
          <Icon name="upload" :size="15" />
          <span>{{ uploading ? '解析文件中...' : '上传简历解析' }}</span>
          <input
            type="file"
            accept=".pdf,.docx,.txt,.md"
            style="display: none;"
            :disabled="uploading"
            @change="handleFileUpload"
          />
        </label>
        <button v-if="store.loggedIn.value" type="button" class="btn" @click="startNewResume">
          <Icon name="plus" :size="15" />
          <span>新建简历</span>
        </button>
      </div>
    </div>

    <!-- Unauthenticated Gate -->
    <div v-if="!store.loggedIn.value" class="card empty-state">
      <Icon name="file-text" :size="34" />
      <div class="empty-state-title">登录后管理你的多份在线简历</div>
      <p class="empty-state-desc">支持上传本地简历一键解析、多版本管理以及 AI 匹配诊断评分。</p>
      <button type="button" class="btn btn-primary" style="margin-top: 14px;" @click="store.openAuthModal('login')">
        立即登录 / 注册
      </button>
    </div>

    <template v-else>
      <!-- Multi-resume switcher -->
      <div v-if="store.resumes.value.length > 0" class="resume-switcher">
        <button
          v-for="r in store.resumes.value"
          :key="r.id"
          type="button"
          class="resume-pill"
          :class="{ active: form.id === r.id }"
          @click="selectResume(r.id)"
        >
          <span>{{ r.targetRole || `简历 #${r.id}` }}</span>
          <span v-if="r.aiDiagnosisScore != null" class="resume-score td-num">{{ r.aiDiagnosisScore }}分</span>
        </button>
      </div>

      <div class="resume-grid">
        <!-- Left: Form Card -->
        <div class="card card-padded">
          <div class="form-grid-2">
            <div class="form-group">
              <label class="form-label">姓名 <span class="form-required">*</span></label>
              <input v-model="form.fullName" class="input" type="text" placeholder="请输入真实姓名" />
            </div>
            <div class="form-group">
              <label class="form-label">目标岗位 <span class="form-required">*</span></label>
              <input v-model="form.targetRole" class="input" type="text" placeholder="例如：AI 应用开发工程师" />
            </div>
          </div>

          <div class="form-grid-3">
            <div class="form-group">
              <label class="form-label">期望城市 <span class="form-required">*</span></label>
              <input v-model="form.city" class="input" type="text" placeholder="北京 / 上海" />
            </div>
            <div class="form-group">
              <label class="form-label">工作年限 (年)</label>
              <input v-model.number="form.experienceYears" class="input" type="number" min="0" max="60" />
            </div>
            <div class="form-group">
              <label class="form-label">最高学历</label>
              <select v-model="form.education" class="select">
                <option v-for="edu in effectiveEducationOptions" :key="edu" :value="edu">{{ edu }}</option>
              </select>
            </div>
          </div>

          <div class="form-grid-2">
            <div class="form-group">
              <label class="form-label">期望月薪下限 (K)</label>
              <input v-model.number="form.expectedSalaryMin" class="input" type="number" min="1" max="500" />
            </div>
            <div class="form-group">
              <label class="form-label">期望月薪上限 (K)</label>
              <input v-model.number="form.expectedSalaryMax" class="input" type="number" min="1" max="500" />
            </div>
          </div>

          <div class="form-group">
            <label class="form-label">核心技能标签</label>
            <div class="skill-editor">
              <span v-for="sk in form.skills" :key="sk" class="tag tag-primary">
                <span>{{ sk }}</span>
                <button type="button" class="tag-x" @click="removeSkill(sk)">×</button>
              </span>
              <input
                v-model="skillInput"
                class="skill-input"
                type="text"
                placeholder="输入技能回车或逗号添加（如 Python, LangGraph）"
                @keydown.enter.prevent="addSkillsFromInput"
                @blur="addSkillsFromInput"
              />
            </div>
          </div>

          <div class="form-group">
            <label class="form-label">项目经历与个人总结</label>
            <textarea
              v-model="form.rawText"
              class="textarea"
              rows="6"
              placeholder="建议按 STAR 法则描述核心项目背景、架构方案与量化成果..."
            />
            <div class="form-hint">支持上传 .pdf / .docx / .txt / .md（不超过 10MB）快速填充表单。</div>
          </div>

          <div class="form-actions">
            <button type="button" class="btn" :disabled="saving || diagnosing" @click="handleSave">
              {{ saving ? '保存中...' : '保存简历' }}
            </button>
            <button type="button" class="btn btn-primary" :disabled="saving || diagnosing" @click="handleDiagnose">
              <Icon name="sparkles" :size="15" />
              <span>{{ diagnosing ? 'AI 诊断分析中...' : '保存并运行 AI 诊断' }}</span>
            </button>
          </div>
        </div>

        <!-- Right: Diagnosis Result Card -->
        <div class="card card-padded diagnosis-card">
          <h2 class="section-title">AI 简历诊断报告</h2>
          <p class="section-subtitle">结合目标岗位与行业高频要求评估简历竞争力</p>

          <div v-if="!diagnosis" class="empty-state" style="padding: 40px 12px;">
            <Icon name="sparkles" :size="28" style="color: var(--primary);" />
            <div class="empty-state-title">尚未生成诊断报告</div>
            <p class="empty-state-desc">完善简历后点击「保存并运行 AI 诊断」，即可获得量化评分与修改建议。</p>
          </div>

          <div v-else class="diag-body">
            <div class="diag-score-row">
              <ScoreRing :score="diagnosis.score" :size="92" label="简历评分" />
              <div>
                <div class="diag-verdict">
                  {{ diagnosis.score >= 85 ? '竞争力优秀' : diagnosis.score >= 70 ? '基础扎实，可继续打磨' : '建议重点优化后再投递' }}
                </div>
                <div class="text-xs text-muted" style="margin-top: 4px;">
                  目标方向：{{ form.targetRole }} · 期望 {{ form.expectedSalaryMin }}K-{{ form.expectedSalaryMax }}K
                </div>
              </div>
            </div>

            <div class="diag-block success">
              <div class="diag-block-title">优势亮点</div>
              <ul>
                <li v-for="(s, idx) in diagnosis.strengths" :key="idx">{{ s }}</li>
              </ul>
            </div>

            <div class="diag-block warning">
              <div class="diag-block-title">待改进项</div>
              <ul>
                <li v-for="(s, idx) in diagnosis.issues" :key="idx">{{ s }}</li>
              </ul>
            </div>

            <div class="diag-block info">
              <div class="diag-block-title">优化建议</div>
              <ul>
                <li v-for="(s, idx) in diagnosis.suggestions" :key="idx">{{ s }}</li>
              </ul>
            </div>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.resume-switcher {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}

.resume-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 12px;
  border-radius: 8px;
  border: 1px solid var(--border);
  background: var(--bg-card);
  color: var(--text-secondary);
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
}

.resume-pill.active {
  border-color: var(--primary);
  background: var(--primary-soft);
  color: var(--primary-hover);
}

.resume-score {
  font-size: 11.5px;
  padding: 1px 6px;
  border-radius: 999px;
  background: rgba(13, 148, 136, 0.14);
}

.resume-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(0, 1fr);
  gap: 16px;
  align-items: start;
}

.form-grid-2 {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.form-grid-3 {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.skill-editor {
  min-height: 42px;
  padding: 6px 8px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  background: var(--bg-card);
}

.skill-editor:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 2px rgba(13, 148, 136, 0.14);
}

.tag-x {
  border: none;
  background: transparent;
  color: inherit;
  cursor: pointer;
  padding: 2px 5px;
  margin-right: -3px;
  font-size: 14px;
  line-height: 1;
}

.embedded-head {
  margin-bottom: 14px;
}

.skill-input {
  flex: 1;
  min-width: 140px;
  border: none;
  outline: none;
  font-size: 13px;
  background: transparent;
}

.form-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 16px;
}

.diag-body {
  margin-top: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.diag-score-row {
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 14px;
  border-radius: 8px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
}

.diag-verdict {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.diag-block {
  padding: 12px 14px;
  border-radius: 8px;
  border: 1px solid var(--border-light);
}

.diag-block.success {
  background: var(--success-bg);
  border-color: var(--success-border);
}

.diag-block.warning {
  background: var(--warning-bg);
  border-color: var(--warning-border);
}

.diag-block.info {
  background: var(--primary-soft);
  border-color: var(--primary-border);
}

.diag-block-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 6px;
}

.diag-block ul {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  color: var(--text-secondary);
  line-height: 1.6;
}

@media (max-width: 960px) {
  .resume-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 640px) {
  .form-grid-2,
  .form-grid-3 {
    grid-template-columns: 1fr;
  }
  .form-actions .btn {
    flex: 1;
  }
}
</style>
