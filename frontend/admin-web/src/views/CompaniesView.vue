<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import ConfirmDialog from '../components/ConfirmDialog.vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { formatDateTime, useAdminStore } from '../composables/useAdminStore'
import type { Company } from '../types'

const store = useAdminStore()

const filter = reactive({
  keyword: '',
  auditStatus: 'ALL',
  riskLevel: 'ALL'
})

const busyId = ref<number | null>(null)
const drawerOpen = ref(false)
const selectedCompany = ref<Company | null>(null)
const auditForm = reactive({
  riskLevel: 'LOW' as 'LOW' | 'MEDIUM' | 'HIGH',
  auditRemark: ''
})
const confirmPending = ref<{
  company: Company
  status: 'APPROVED' | 'REJECTED'
  fromDrawer: boolean
  title: string
  message: string
} | null>(null)

const QUICK_REMARKS = [
  '营业执照与统一社会信用代码核验一致，准予入驻',
  '主体资质材料清晰完整，风险评估通过',
  '营业执照信息与主体名称不符，请重新提交',
  '缺少有效企业办公与联系人核验材料'
]

const counts = computed(() => {
  const list = store.companies.value
  return {
    ALL: list.length,
    PENDING: list.filter((c) => c.auditStatus === 'PENDING').length,
    APPROVED: list.filter((c) => c.auditStatus === 'APPROVED').length,
    REJECTED: list.filter((c) => c.auditStatus === 'REJECTED').length,
    RISKY: list.filter((c) => c.riskLevel === 'MEDIUM' || c.riskLevel === 'HIGH').length
  }
})

const filteredCompanies = computed(() => {
  const kw = filter.keyword.trim().toLowerCase()
  return store.companies.value.filter((c) => {
    if (filter.auditStatus !== 'ALL' && c.auditStatus !== filter.auditStatus) return false
    if (filter.riskLevel !== 'ALL' && c.riskLevel !== filter.riskLevel) return false
    if (kw) {
      const hay = `${c.name} ${c.shortName || ''} ${c.licenseNo} ${c.city} ${c.industry}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

function statusMeta(status: string) {
  if (status === 'APPROVED') return { label: '已通过', cls: 'success' }
  if (status === 'REJECTED') return { label: '已驳回', cls: 'danger' }
  return { label: '待审核', cls: 'warning' }
}

function riskMeta(level: string) {
  if (level === 'HIGH') return { label: '高风险', cls: 'tag-danger' }
  if (level === 'MEDIUM') return { label: '中风险', cls: 'tag-warning' }
  return { label: '低风险', cls: 'tag-success' }
}

function companyInitials(c: Company): string {
  const base = (c.shortName || c.name || '企').trim()
  return base.slice(0, 2)
}

function openAuditDrawer(c: Company) {
  selectedCompany.value = c
  auditForm.riskLevel = (['LOW', 'MEDIUM', 'HIGH'].includes(c.riskLevel) ? c.riskLevel : 'LOW') as
    | 'LOW'
    | 'MEDIUM'
    | 'HIGH'
  auditForm.auditRemark = c.auditRemark || ''
  drawerOpen.value = true
}

function requestAudit(c: Company, status: 'APPROVED' | 'REJECTED', fromDrawer = false) {
  const effectiveRisk = fromDrawer ? auditForm.riskLevel : c.riskLevel
  const needConfirm =
    store.settings.value.highRiskDoubleConfirm &&
    (status === 'REJECTED' || effectiveRisk === 'HIGH' || effectiveRisk === 'MEDIUM')
  if (needConfirm) {
    confirmPending.value = {
      company: c,
      status,
      fromDrawer,
      title: status === 'REJECTED' ? '确认驳回企业资质申请？' : '高/中风险企业审核二次确认',
      message:
        status === 'REJECTED'
          ? `确认驳回企业「${c.name}」的入驻资质？驳回后该企业将无法对外发布招聘职位。`
          : `企业「${c.name}」当前风险评级为「${riskMeta(effectiveRisk).label}」，请确认已完成主体资质核验后再准予通过。`
    }
    return
  }
  handleAudit(c, status, fromDrawer)
}

async function handleAudit(c: Company, status: 'APPROVED' | 'REJECTED', fromDrawer = false) {
  busyId.value = c.id
  try {
    const existingRisk = (['LOW', 'MEDIUM', 'HIGH'].includes(c.riskLevel) ? c.riskLevel : null) as
      | 'LOW'
      | 'MEDIUM'
      | 'HIGH'
      | null
    const risk = fromDrawer ? auditForm.riskLevel : existingRisk || (status === 'APPROVED' ? 'LOW' : 'MEDIUM')
    const remark = fromDrawer
      ? auditForm.auditRemark
      : status === 'APPROVED'
      ? '管理端资质审核通过'
      : '资质证明材料不符合要求'
    await store.auditCompany(c, status, risk, remark)
    confirmPending.value = null
    if (fromDrawer) {
      drawerOpen.value = false
    }
  } finally {
    busyId.value = null
  }
}

function resetFilters() {
  filter.keyword = ''
  filter.auditStatus = 'ALL'
  filter.riskLevel = 'ALL'
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">企业入驻审核</h1>
        <p class="page-subtitle">核验企业主体资质与信用代码，评估入驻风险等级并完成审批。</p>
      </div>
    </div>

    <div class="kpi-grid">
      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">企业总数</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.ALL }}</span>
            <span class="kpi-unit">家</span>
          </div>
          <div class="kpi-meta"><span>覆盖全部入驻申请主体</span></div>
        </div>
        <div class="kpi-icon-box primary"><Icon name="building" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">待人工审核</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.PENDING }}</span>
            <span class="kpi-unit">家</span>
          </div>
          <div class="kpi-meta">
            <span :class="counts.PENDING > 0 ? 'kpi-trend-warn' : ''">
              {{ counts.PENDING > 0 ? '需及时完成核验' : '队列已清空' }}
            </span>
          </div>
        </div>
        <div class="kpi-icon-box warning"><Icon name="clock" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">已认证通过</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.APPROVED }}</span>
            <span class="kpi-unit">家</span>
          </div>
          <div class="kpi-meta"><span>已驳回 {{ counts.REJECTED }} 家</span></div>
        </div>
        <div class="kpi-icon-box success"><Icon name="check-circle" :size="18" /></div>
      </div>

      <div class="kpi-card">
        <div class="kpi-body">
          <div class="kpi-label">中 / 高风险关注</div>
          <div class="kpi-value-row">
            <span class="kpi-value">{{ counts.RISKY }}</span>
            <span class="kpi-unit">家</span>
          </div>
          <div class="kpi-meta"><span>建议定期复查资质状态</span></div>
        </div>
        <div class="kpi-icon-box danger"><Icon name="shield" :size="18" /></div>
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
            placeholder="搜索企业名称、信用代码或城市"
          />
        </div>

        <select v-model="filter.riskLevel" class="select filter-field" style="width: 145px;">
          <option value="ALL">全部风险等级</option>
          <option value="LOW">低风险</option>
          <option value="MEDIUM">中风险</option>
          <option value="HIGH">高风险</option>
        </select>

        <div class="filter-actions">
          <button type="button" class="btn btn-sm" @click="resetFilters">重置</button>
        </div>
      </div>

      <div class="status-tabs">
        <button
          v-for="tab in [
            { key: 'ALL', label: '全部', count: counts.ALL },
            { key: 'PENDING', label: '待审核', count: counts.PENDING },
            { key: 'APPROVED', label: '已通过', count: counts.APPROVED },
            { key: 'REJECTED', label: '已驳回', count: counts.REJECTED }
          ]"
          :key="tab.key"
          type="button"
          class="status-tab"
          :class="{ active: filter.auditStatus === tab.key }"
          @click="filter.auditStatus = tab.key"
        >
          <span>{{ tab.label }}</span>
          <span class="status-tab-count">({{ tab.count }})</span>
        </button>
      </div>

      <div v-if="!filteredCompanies.length" class="empty-state">
        <Icon name="building" :size="32" />
        <div class="empty-state-title">暂无符合条件的企业记录</div>
        <p class="empty-state-desc">可切换筛选标签或重置关键词后重试。</p>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th style="min-width: 250px;">企业信息</th>
              <th style="min-width: 130px;">城市与规模</th>
              <th style="min-width: 190px;">统一社会信用代码</th>
              <th style="min-width: 96px;">风险等级</th>
              <th style="min-width: 100px;">审核状态</th>
              <th style="min-width: 170px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="c in filteredCompanies" :key="c.id">
              <td>
                <div class="company-cell">
                  <div class="company-logo">
                    <img v-if="c.logoUrl" :src="c.logoUrl" :alt="c.name" />
                    <span v-else>{{ companyInitials(c) }}</span>
                  </div>
                  <div class="company-info">
                    <div class="company-name" @click="openAuditDrawer(c)">{{ c.name }}</div>
                    <div class="text-xs text-muted">{{ c.industry }}</div>
                  </div>
                </div>
              </td>
              <td>
                <div>{{ c.city }}</div>
                <div class="text-xs text-muted">{{ c.scale }}</div>
              </td>
              <td>
                <div class="td-mono">{{ c.licenseNo }}</div>
                <div v-if="c.auditRemark" class="text-xs text-muted remark-ellipsis" :title="c.auditRemark">
                  {{ c.auditRemark }}
                </div>
              </td>
              <td>
                <span class="tag" :class="riskMeta(c.riskLevel).cls">{{ riskMeta(c.riskLevel).label }}</span>
              </td>
              <td>
                <span class="status-pill" :class="statusMeta(c.auditStatus).cls">
                  <span class="status-dot" />
                  <span>{{ statusMeta(c.auditStatus).label }}</span>
                </span>
              </td>
              <td>
                <div class="row-actions">
                  <button type="button" class="link-btn" @click="openAuditDrawer(c)">审核详情</button>
                  <button
                    type="button"
                    class="link-btn success"
                    :disabled="busyId === c.id || c.auditStatus === 'APPROVED'"
                    @click="requestAudit(c, 'APPROVED')"
                  >
                    通过
                  </button>
                  <button
                    type="button"
                    class="link-btn danger"
                    :disabled="busyId === c.id || c.auditStatus === 'REJECTED'"
                    @click="requestAudit(c, 'REJECTED')"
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
        <span>共 {{ filteredCompanies.length }} 家企业</span>
        <span class="text-xs">点击「审核详情」可查看完整营业资质并设置风险评级</span>
      </div>
    </div>

    <!-- 企业审核详情抽屉 -->
    <Drawer
      :open="drawerOpen"
      :width="520"
      title="企业资质审核详情"
      :subtitle="selectedCompany ? `企业编号 #${selectedCompany.id} · 提交于 ${formatDateTime(selectedCompany.createdAt, true)}` : ''"
      @close="drawerOpen = false"
    >
      <template v-if="selectedCompany">
        <div class="drawer-company-head mb-20">
          <div class="company-logo lg">
            <img v-if="selectedCompany.logoUrl" :src="selectedCompany.logoUrl" :alt="selectedCompany.name" />
            <span v-else>{{ companyInitials(selectedCompany) }}</span>
          </div>
          <div style="min-width: 0; flex: 1;">
            <div class="drawer-co-name">{{ selectedCompany.name }}</div>
            <div class="text-xs text-muted" style="margin-top: 4px;">
              {{ selectedCompany.industry }} · {{ selectedCompany.scale }} · {{ selectedCompany.city }}
            </div>
          </div>
          <span class="status-pill" :class="statusMeta(selectedCompany.auditStatus).cls">
            <span class="status-dot" />
            <span>{{ statusMeta(selectedCompany.auditStatus).label }}</span>
          </span>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">主体资质信息</h3>
          <div class="kv-grid">
            <div class="kv-item-full">
              <div class="kv-label">统一社会信用代码</div>
              <div class="kv-value td-mono">{{ selectedCompany.licenseNo }}</div>
            </div>
            <div>
              <div class="kv-label">企业简称</div>
              <div class="kv-value">{{ selectedCompany.shortName || '-' }}</div>
            </div>
            <div>
              <div class="kv-label">官方网站</div>
              <div class="kv-value">
                <a v-if="selectedCompany.website" :href="selectedCompany.website" target="_blank" rel="noreferrer">
                  {{ selectedCompany.website }}
                </a>
                <span v-else class="text-muted">未填写</span>
              </div>
            </div>
            <div class="kv-item-full">
              <div class="kv-label">办公地址</div>
              <div class="kv-value">{{ selectedCompany.address || selectedCompany.city }}</div>
            </div>
            <div class="kv-item-full">
              <div class="kv-label">营业执照附件</div>
              <div class="kv-value">
                <a v-if="selectedCompany.licenseDocUrl" :href="selectedCompany.licenseDocUrl" target="_blank" rel="noreferrer">
                  查看营业执照原件 ({{ selectedCompany.licenseDocUrl }})
                </a>
                <span v-else class="text-muted">未上传独立证照附件（已通过信用代码核验）</span>
              </div>
            </div>
            <div class="kv-item-full">
              <div class="kv-label">企业简介</div>
              <div class="kv-value text-secondary">{{ selectedCompany.description || '暂无企业简介' }}</div>
            </div>
          </div>
        </div>

        <div class="form-section">
          <h3 class="form-section-title">风控评估与审核意见</h3>

          <div class="form-group">
            <label class="form-label">风险等级评定</label>
            <div class="segmented">
              <button
                v-for="opt in [
                  { val: 'LOW', label: '低风险' },
                  { val: 'MEDIUM', label: '中风险' },
                  { val: 'HIGH', label: '高风险' }
                ]"
                :key="opt.val"
                type="button"
                class="segmented-item"
                :class="{ active: auditForm.riskLevel === opt.val }"
                @click="auditForm.riskLevel = opt.val as any"
              >
                {{ opt.label }}
              </button>
            </div>
          </div>

          <div class="form-group">
            <label class="form-label">审核备注</label>
            <textarea
              v-model="auditForm.auditRemark"
              class="textarea"
              rows="3"
              placeholder="填写资质核验结论或驳回原因"
            />
            <div class="quick-remarks">
              <button
                v-for="tpl in QUICK_REMARKS"
                :key="tpl"
                type="button"
                class="quick-chip"
                @click="auditForm.auditRemark = tpl"
              >
                {{ tpl }}
              </button>
            </div>
          </div>
        </div>
      </template>

      <template #footer>
        <button type="button" class="btn" @click="drawerOpen = false">取消</button>
        <button
          v-if="selectedCompany"
          type="button"
          class="btn btn-danger-outline"
          :disabled="busyId === selectedCompany.id || selectedCompany.auditStatus === 'REJECTED'"
          @click="requestAudit(selectedCompany, 'REJECTED', true)"
        >
          {{ selectedCompany.auditStatus === 'REJECTED' ? '已驳回' : '驳回申请' }}
        </button>
        <button
          v-if="selectedCompany"
          type="button"
          class="btn btn-primary"
          :disabled="busyId === selectedCompany.id || selectedCompany.auditStatus === 'APPROVED'"
          @click="requestAudit(selectedCompany, 'APPROVED', true)"
        >
          {{ selectedCompany.auditStatus === 'APPROVED' ? '已通过审核' : '审核通过' }}
        </button>
      </template>
    </Drawer>

    <ConfirmDialog
      :open="Boolean(confirmPending)"
      :title="confirmPending?.title || ''"
      :message="confirmPending?.message || ''"
      :confirm-text="confirmPending?.status === 'REJECTED' ? '确认驳回' : '确认通过'"
      :danger="confirmPending?.status === 'REJECTED'"
      :loading="Boolean(confirmPending && busyId === confirmPending.company.id)"
      @cancel="confirmPending = null"
      @confirm="confirmPending && handleAudit(confirmPending.company, confirmPending.status, confirmPending.fromDrawer)"
    />
  </div>
</template>

<style scoped>
.company-cell {
  display: flex;
  align-items: center;
  gap: 12px;
}

.company-logo {
  width: 38px;
  height: 38px;
  border-radius: 8px;
  background: var(--primary-soft);
  color: var(--primary);
  border: 1px solid #E0E7FF;
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
}

.company-logo.lg {
  width: 46px;
  height: 46px;
  font-size: 15px;
}

.company-logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.company-info {
  min-width: 0;
}

.company-name {
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
  cursor: pointer;
}

.company-name:hover {
  color: var(--primary);
}

.remark-ellipsis {
  max-width: 210px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-top: 2px;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.drawer-company-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px;
  background: var(--bg-subtle);
  border: 1px solid var(--border-light);
  border-radius: 8px;
}

.drawer-co-name {
  font-size: 15px;
  font-weight: 600;
  color: var(--text-primary);
}

.quick-remarks {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
  padding-bottom: 12px;
}

.quick-chip {
  padding: 4px 8px;
  border: 1px solid var(--border);
  border-radius: 4px;
  background: var(--bg-card);
  color: var(--text-secondary);
  font-size: 12px;
  cursor: pointer;
  text-align: left;
}

.quick-chip:hover {
  border-color: var(--primary);
  color: var(--primary);
}
</style>
