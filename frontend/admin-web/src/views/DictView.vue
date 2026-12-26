<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import { parseJsonArray } from '../api'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { formatDateTime, useAdminStore } from '../composables/useAdminStore'
import type { IntentDictionary } from '../types'

const store = useAdminStore()

const activeType = ref<'ALL' | 'SKILL' | 'CITY' | 'ROLE' | 'BENEFIT'>('ALL')
const keyword = ref('')

const drawerOpen = ref(false)
const saving = ref(false)
const deleting = ref(false)
const editingTerm = ref<IntentDictionary | null>(null)
const pendingDelete = ref<IntentDictionary | null>(null)
const synInput = ref('')

async function confirmDelete() {
  if (!pendingDelete.value) return
  deleting.value = true
  try {
    await store.deleteDictTerm(pendingDelete.value)
    pendingDelete.value = null
  } catch (e: any) {
    store.showToast(`删除失败：${e.message}`, 'error')
  } finally {
    deleting.value = false
  }
}

const form = reactive({
  dictType: 'SKILL' as 'SKILL' | 'CITY' | 'ROLE' | 'BENEFIT',
  canonicalTerm: '',
  synonyms: [] as string[],
  weight: 1.2
})

const CATEGORY_TREE: { key: 'ALL' | 'SKILL' | 'CITY' | 'ROLE' | 'BENEFIT'; label: string; desc: string }[] = [
  { key: 'ALL', label: '全部词条', desc: '全部分类意图词典' },
  { key: 'SKILL', label: '技能词典', desc: '技术栈与专业能力归一化' },
  { key: 'CITY', label: '城市词典', desc: '城市别称与商圈区域映射' },
  { key: 'ROLE', label: '岗位词典', desc: '岗位名称与职级同义表达' },
  { key: 'BENEFIT', label: '福利词典', desc: '薪酬福利与办公方式标签' }
]

const TYPE_LABEL_MAP: Record<string, string> = {
  SKILL: '技能词典',
  CITY: '城市词典',
  ROLE: '岗位词典',
  BENEFIT: '福利词典'
}

function countByType(type: string) {
  if (type === 'ALL') return store.dictTerms.value.length
  return store.dictTerms.value.filter((d) => d.dictType === type).length
}

// Compute real matched job hits per dictionary entry from loaded jobs
function matchedJobHits(term: IntentDictionary): number {
  const tokens = [term.canonicalTerm, ...parseJsonArray(term.synonymsJson)]
    .map((s) => s.trim().toLowerCase())
    .filter(Boolean)
  if (!tokens.length) return 0
  let hits = 0
  for (const job of store.jobs.value) {
    const hay = `${job.title} ${job.city} ${job.category} ${job.skillsJson || ''} ${job.description}`.toLowerCase()
    if (tokens.some((tok) => hay.includes(tok))) {
      hits += 1
    }
  }
  return hits
}

const filteredTerms = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.dictTerms.value.filter((d) => {
    if (activeType.value !== 'ALL' && d.dictType !== activeType.value) return false
    if (kw) {
      const syns = parseJsonArray(d.synonymsJson).join(' ')
      const hay = `${d.canonicalTerm} ${syns} ${d.dictType}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const totalSynonyms = computed(() =>
  filteredTerms.value.reduce((acc, d) => acc + parseJsonArray(d.synonymsJson).length, 0)
)

const avgWeight = computed(() => {
  if (!filteredTerms.value.length) return '0.00'
  const sum = filteredTerms.value.reduce((acc, d) => acc + (Number(d.weight) || 1), 0)
  return (sum / filteredTerms.value.length).toFixed(2)
})

function openCreateDrawer() {
  editingTerm.value = null
  form.dictType = activeType.value === 'ALL' ? 'SKILL' : activeType.value
  form.canonicalTerm = ''
  form.synonyms = []
  form.weight = 1.2
  synInput.value = ''
  drawerOpen.value = true
}

function openEditDrawer(term: IntentDictionary) {
  editingTerm.value = term
  form.dictType = (['SKILL', 'CITY', 'ROLE', 'BENEFIT'].includes(term.dictType) ? term.dictType : 'SKILL') as any
  form.canonicalTerm = term.canonicalTerm
  form.synonyms = parseJsonArray(term.synonymsJson)
  form.weight = Number(term.weight) || 1.0
  synInput.value = ''
  drawerOpen.value = true
}

function addSynonyms() {
  const parts = synInput.value
    .split(/[,，、;；]/)
    .map((s) => s.trim())
    .filter(Boolean)
  for (const p of parts) {
    if (!form.synonyms.includes(p)) {
      form.synonyms.push(p)
    }
  }
  synInput.value = ''
}

function removeSynonym(s: string) {
  form.synonyms = form.synonyms.filter((x) => x !== s)
}

async function handleSave() {
  if (synInput.value.trim()) addSynonyms()
  const canonical = form.canonicalTerm.trim()
  if (!canonical) {
    store.showToast('请输入标准词名称', 'warning')
    return
  }
  if (!form.synonyms.length) {
    store.showToast('请至少添加一个同义词', 'warning')
    return
  }
  saving.value = true
  try {
    await store.saveDictTerm({
      dictType: form.dictType,
      canonicalTerm: canonical,
      synonyms: [...form.synonyms],
      weight: Number(form.weight) > 0 ? Number(form.weight) : 1.0
    })
    drawerOpen.value = false
  } catch (e: any) {
    store.showToast(`保存失败：${e.message}`, 'error')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">意图词典管理</h1>
        <p class="page-subtitle">维护搜索同义词与标准词权重映射，保存后实时同步至智能搜索引擎。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-primary" @click="openCreateDrawer">
          <Icon name="plus" :size="15" />
          <span>新增词条</span>
        </button>
      </div>
    </div>

    <div class="dict-layout">
      <!-- 左侧分类树 -->
      <aside class="card dict-tree-card">
        <div class="tree-header">
          <span class="tree-title">词典分类</span>
          <span class="text-xs text-muted">{{ store.dictTerms.value.length }} 项</span>
        </div>
        <div class="tree-list">
          <button
            v-for="cat in CATEGORY_TREE"
            :key="cat.key"
            type="button"
            class="tree-node"
            :class="{ active: activeType === cat.key }"
            @click="activeType = cat.key"
          >
            <div class="tree-node-main">
              <div class="tree-node-name">{{ cat.label }}</div>
              <div class="tree-node-desc">{{ cat.desc }}</div>
            </div>
            <span class="tree-count">{{ countByType(cat.key) }}</span>
          </button>
        </div>

        <div class="tree-footer">
          <div class="tree-stat-row">
            <span class="text-muted">当前分类同义词</span>
            <span class="td-num">{{ totalSynonyms }} 个</span>
          </div>
          <div class="tree-stat-row">
            <span class="text-muted">平均检索权重</span>
            <span class="td-num">{{ avgWeight }}</span>
          </div>
          <div class="tree-stat-row">
            <span class="text-muted">Redis 同步状态</span>
            <span class="tag" :class="store.lastDictSyncedAt.value ? 'tag-success' : 'tag-info'">{{ store.lastDictSyncedAt.value ? `已同步 ${store.lastDictSyncedAt.value}` : '暂无同步记录' }}</span>
          </div>
        </div>
      </aside>

      <!-- 右侧词条表格 -->
      <div class="card dict-table-card">
        <div class="filter-bar">
          <div class="input-with-icon filter-field-search" style="width: 280px;">
            <span class="input-icon"><Icon name="search" :size="15" /></span>
            <input
              v-model="keyword"
              class="input"
              type="text"
              placeholder="搜索标准词或任意同义词"
            />
          </div>
          <div class="filter-actions">
            <span class="text-xs text-muted">
              当前展示 {{ filteredTerms.length }} 条词典配置
            </span>
          </div>
        </div>

        <div v-if="!filteredTerms.length" class="empty-state">
          <Icon name="book" :size="32" />
          <div class="empty-state-title">当前分类暂无匹配词条</div>
          <p class="empty-state-desc">可点击右上角「新增词条」扩展搜索同义词库。</p>
        </div>

        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th style="min-width: 130px;">标准词</th>
                <th style="width: 108px;">分类</th>
                <th style="min-width: 260px;">同义词集合</th>
                <th style="width: 120px;">检索权重</th>
                <th style="width: 112px;">职位覆盖数</th>
                <th style="width: 130px;">更新时间</th>
                <th style="width: 112px;">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="term in filteredTerms" :key="term.id">
                <td>
                  <div style="font-weight: 500;">{{ term.canonicalTerm }}</div>
                </td>
                <td>
                  <span class="tag tag-primary">{{ TYPE_LABEL_MAP[term.dictType] || term.dictType }}</span>
                </td>
                <td>
                  <div class="syn-list">
                    <span v-for="syn in parseJsonArray(term.synonymsJson)" :key="syn" class="tag">
                      {{ syn }}
                    </span>
                  </div>
                </td>
                <td>
                  <div class="weight-cell">
                    <div class="weight-bar">
                      <div
                        class="weight-fill"
                        :style="{ width: `${Math.min(100, Math.round((Number(term.weight) / 2.5) * 100))}%` }"
                      />
                    </div>
                    <span class="td-num text-xs">{{ Number(term.weight).toFixed(1) }}</span>
                  </div>
                </td>
                <td>
                  <span class="td-num">{{ matchedJobHits(term) }}</span>
                  <span class="text-xs text-muted"> 岗</span>
                </td>
                <td class="text-xs text-muted td-num" style="white-space: nowrap;">{{ formatDateTime(term.updatedAt, true) }}</td>
                <td style="white-space: nowrap;">
                  <button type="button" class="link-btn" @click="openEditDrawer(term)">编辑</button>
                  <button type="button" class="link-btn danger" @click="pendingDelete = term">删除</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <!-- 新增 / 编辑词条抽屉 -->
    <Drawer
      :open="drawerOpen"
      :width="500"
      :title="editingTerm ? '编辑词典词条' : '新增词典词条'"
      subtitle="更新后将实时生效于求职意图识别与岗位检索排序"
      @close="drawerOpen = false"
    >
      <div class="form-section">
        <div class="form-group">
          <label class="form-label" for="dict-type-select">词典分类 <span class="form-required">*</span></label>
          <select id="dict-type-select" v-model="form.dictType" class="select" :disabled="Boolean(editingTerm)">
            <option value="SKILL">技能词典</option>
            <option value="CITY">城市词典</option>
            <option value="ROLE">岗位词典</option>
            <option value="BENEFIT">福利词典</option>
          </select>
        </div>

        <div class="form-group">
          <label class="form-label">标准词 <span class="form-required">*</span></label>
          <input
            v-model="form.canonicalTerm"
            class="input"
            type="text"
            :disabled="Boolean(editingTerm)"
            placeholder="例如：MCP、Java、北京"
          />
          <div class="form-hint">搜索命中任意同义词后，系统将统一归一化为该标准词。</div>
        </div>

        <div class="form-group">
          <label class="form-label">同义词集合 <span class="form-required">*</span></label>
          <div class="syn-editor">
            <span v-for="s in form.synonyms" :key="s" class="tag tag-primary">
              <span>{{ s }}</span>
              <button type="button" class="tag-remove" @click="removeSynonym(s)">×</button>
            </span>
            <input
              v-model="synInput"
              class="syn-input"
              type="text"
              placeholder="输入同义词，回车或逗号分隔添加"
              @keydown.enter.prevent="addSynonyms"
              @blur="addSynonyms"
            />
          </div>
          <div class="form-hint">支持英文缩写、中文俗称、口语化表达，多个词可用逗号一次添加。</div>
        </div>

        <div class="form-group">
          <label class="form-label">检索排序权重（{{ Number.isFinite(Number(form.weight)) && Number(form.weight) > 0 ? Number(form.weight).toFixed(1) : '1.0' }}）</label>
          <div class="weight-input-row">
            <input
              v-model.number="form.weight"
              type="range"
              min="0.5"
              max="2.5"
              step="0.1"
              style="flex: 1; accent-color: var(--primary);"
            />
            <input
              v-model.number="form.weight"
              class="input"
              type="number"
              min="0.1"
              max="5"
              step="0.1"
              style="width: 84px;"
            />
          </div>
          <div class="form-hint">权重越高，在岗位语义检索与人岗匹配中的加权占比越大（默认 1.0）。</div>
        </div>
      </div>

      <template #footer>
        <button type="button" class="btn" @click="drawerOpen = false">取消</button>
        <button type="button" class="btn btn-primary" :disabled="saving" @click="handleSave">
          {{ saving ? '同步保存中...' : '保存并实时生效' }}
        </button>
      </template>
    </Drawer>

    <ConfirmDialog
      :open="Boolean(pendingDelete)"
      title="确认删除词典词条？"
      :message="pendingDelete ? `删除标准词「${pendingDelete.canonicalTerm}」后，搜索将不再应用该词条的同义词归一化规则。` : ''"
      confirm-text="确认删除"
      danger
      :loading="deleting"
      @cancel="pendingDelete = null"
      @confirm="confirmDelete"
    />
  </div>
</template>

<style scoped>
.dict-layout {
  display: grid;
  grid-template-columns: 248px minmax(0, 1fr);
  gap: var(--gap-md);
  align-items: start;
}

.dict-tree-card {
  overflow: hidden;
}

.dict-table-card {
  min-width: 0;
  overflow: hidden;
}

.tree-header {
  padding: 14px 16px;
  border-bottom: 1px solid var(--border-light);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.tree-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--text-primary);
}

.tree-list {
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.tree-node {
  width: 100%;
  padding: 10px 10px;
  border: none;
  border-radius: 7px;
  background: transparent;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  text-align: left;
  cursor: pointer;
  transition: background-color 0.14s ease;
}

.tree-node:hover {
  background: var(--bg-subtle);
}

.tree-node.active {
  background: var(--nav-active-bg);
}

.tree-node-name {
  font-size: 13.5px;
  font-weight: 500;
  color: var(--text-primary);
}

.tree-node.active .tree-node-name {
  color: var(--nav-active-text);
}

.tree-node-desc {
  font-size: 11.5px;
  color: var(--text-muted);
  margin-top: 2px;
}

.tree-node.active .tree-node-desc {
  color: rgba(255, 255, 255, 0.84);
}

.tree-count {
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--bg-hover);
  color: var(--text-secondary);
  flex-shrink: 0;
}

.tree-node.active .tree-count {
  background: #DBEAFE;
  color: #1D4ED8;
}

.tree-footer {
  padding: 14px 16px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-subtle);
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 12.5px;
}

.tree-stat-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.syn-list {
  display: flex;
  flex-wrap: wrap;
  gap: 5px;
}

.weight-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}

.weight-bar {
  flex: 1;
  height: 6px;
  border-radius: 3px;
  background: var(--bg-hover);
  overflow: hidden;
}

.weight-fill {
  height: 100%;
  background: var(--primary);
  border-radius: 3px;
}

.syn-editor {
  min-height: 44px;
  padding: 6px 8px;
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}

.syn-editor:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 2px rgba(79, 70, 229, 0.12);
}

.syn-input {
  flex: 1;
  min-width: 140px;
  border: none;
  outline: none;
  font-size: 13px;
  background: transparent;
}

.tag-remove {
  background: transparent;
  border: none;
  color: inherit;
  cursor: pointer;
  padding: 0 0 0 2px;
  font-size: 14px;
  line-height: 1;
}

.weight-input-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

@media (max-width: 1120px) {
  .dict-layout {
    grid-template-columns: 1fr;
  }
}
</style>
