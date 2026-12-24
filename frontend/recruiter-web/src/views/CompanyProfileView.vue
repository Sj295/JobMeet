<script setup lang="ts">
import { reactive, ref } from 'vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useRecruiterStore } from '../composables/useRecruiterStore'
import { formatDateTime, getCompanyAuditMeta } from '../utils/format'

const store = useRecruiterStore()
const submitting = ref(false)
const showOnboardForm = ref(false)
const editDrawerOpen = ref(false)
const savingEdit = ref(false)

const editForm = reactive({
  shortName: '',
  industry: '',
  scale: '100-499人',
  city: '',
  address: '',
  website: '',
  description: ''
})

function openEditProfile() {
  const c = store.companyProfile.value
  if (!c) return
  editForm.shortName = c.shortName || ''
  editForm.industry = c.industry || ''
  editForm.scale = c.scale || '100-499人'
  editForm.city = c.city || ''
  editForm.address = c.address || ''
  editForm.website = c.website || ''
  editForm.description = c.description || ''
  editDrawerOpen.value = true
}

async function handleSaveEdit() {
  const c = store.companyProfile.value
  if (!c) return
  if (!editForm.industry.trim() || !editForm.city.trim()) {
    store.showToast('请完整填写所属行业与所在城市', 'warning')
    return
  }
  savingEdit.value = true
  try {
    await store.updateCompanyProfile(c.id, {
      shortName: editForm.shortName.trim() || undefined,
      industry: editForm.industry.trim(),
      scale: editForm.scale,
      city: editForm.city.trim(),
      address: editForm.address.trim() || undefined,
      website: editForm.website.trim() || undefined,
      description: editForm.description.trim() || undefined
    })
    editDrawerOpen.value = false
  } catch (e: any) {
    store.showToast(`保存失败：${e.message}`, 'error')
  } finally {
    savingEdit.value = false
  }
}

const form = reactive({
  name: '',
  shortName: '',
  industry: '人工智能 / 互联网',
  scale: '100-499人',
  city: '北京',
  address: '',
  website: '',
  licenseNo: '',
  description: ''
})

async function handleSubmitOnboarding() {
  if (!form.name.trim() || !form.industry.trim() || !form.city.trim() || !form.licenseNo.trim()) {
    store.showToast('请完整填写企业全称、所属行业、所在城市与统一社会信用代码', 'warning')
    return
  }
  submitting.value = true
  try {
    await store.submitCompanyOnboarding({
      name: form.name.trim(),
      shortName: form.shortName.trim() || undefined,
      industry: form.industry.trim(),
      scale: form.scale,
      city: form.city.trim(),
      address: form.address.trim() || undefined,
      website: form.website.trim() || undefined,
      licenseNo: form.licenseNo.trim(),
      description: form.description.trim() || undefined
    })
    showOnboardForm.value = false
    form.name = ''
    form.licenseNo = ''
    form.description = ''
  } catch (e: any) {
    store.showToast(`提交入驻失败：${e.message}`, 'error')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">企业管理与资质认证</h1>
        <p class="page-subtitle">查看当前企业主体认证状态与基本信息，支持新入驻企业在线提交资质审核申请。</p>
      </div>
      <div class="page-actions">
        <button v-if="store.companyProfile.value" type="button" class="btn btn-sm" @click="openEditProfile">
          编辑企业资料
        </button>
        <button type="button" class="btn btn-sm btn-primary" @click="showOnboardForm = !showOnboardForm">
          <Icon :name="showOnboardForm ? 'x' : 'plus'" :size="14" />
          <span>{{ showOnboardForm ? '收起入驻表单' : '提交企业入驻申请' }}</span>
        </button>
      </div>
    </div>

    <div v-if="store.needsOnboarding.value" class="onboard-banner mb-16">
      <Icon name="alert-triangle" :size="16" style="color: var(--warning);" />
      <span>当前 HR 账号尚未绑定已认证企业，请先在下方提交企业入驻申请并等待管理端审批通过。</span>
    </div>

    <!-- Onboarding Form -->
    <div v-if="showOnboardForm || store.needsOnboarding.value" class="card card-padded mb-20">
      <h2 class="section-title mb-16">企业主体入驻申请</h2>
      <div class="form-row-2 form-group">
        <div>
          <label class="form-label">企业全称 <span class="form-required">*</span></label>
          <input v-model="form.name" class="input" type="text" placeholder="与营业执照一致的企业名称" />
        </div>
        <div>
          <label class="form-label">企业简称</label>
          <input v-model="form.shortName" class="input" type="text" placeholder="例如：星云智创" />
        </div>
      </div>

      <div class="form-row-3 form-group">
        <div>
          <label class="form-label">所属行业 <span class="form-required">*</span></label>
          <input v-model="form.industry" class="input" type="text" />
        </div>
        <div>
          <label class="form-label">人员规模</label>
          <select v-model="form.scale" class="select">
            <option value="0-20人">0-20人</option>
            <option value="20-99人">20-99人</option>
            <option value="100-499人">100-499人</option>
            <option value="500-999人">500-999人</option>
            <option value="1000-9999人">1000-9999人</option>
          </select>
        </div>
        <div>
          <label class="form-label">所在城市 <span class="form-required">*</span></label>
          <input v-model="form.city" class="input" type="text" placeholder="北京 / 南京" />
        </div>
      </div>

      <div class="form-row-2 form-group">
        <div>
          <label class="form-label">统一社会信用代码 <span class="form-required">*</span></label>
          <input v-model="form.licenseNo" class="input" type="text" placeholder="18 位统一社会信用代码" />
        </div>
        <div>
          <label class="form-label">官方网站</label>
          <input v-model="form.website" class="input" type="url" placeholder="https://..." />
        </div>
      </div>

      <div class="form-group">
        <label class="form-label">办公地址</label>
        <input v-model="form.address" class="input" type="text" placeholder="详细办公地址" />
      </div>

      <div class="form-group">
        <label class="form-label">企业简介</label>
        <textarea v-model="form.description" class="textarea" rows="3" placeholder="介绍企业主营业务、团队特色与技术方向..." />
      </div>

      <button type="button" class="btn btn-primary" :disabled="submitting" @click="handleSubmitOnboarding">
        {{ submitting ? '正在提交...' : '提交资质审核' }}
      </button>
    </div>

    <!-- Current Company Profile -->
    <div class="grid-2 profile-cards">
      <div class="card card-padded">
        <div class="flex-between mb-16">
          <h2 class="section-title">当前企业主体档案</h2>
          <span
            v-if="store.companyProfile.value"
            class="status-pill"
            :class="getCompanyAuditMeta(store.companyProfile.value.auditStatus).tone"
          >
            <span class="status-dot" />
            <span>{{ getCompanyAuditMeta(store.companyProfile.value.auditStatus).label }}</span>
          </span>
        </div>

        <div v-if="!store.companyProfile.value" class="text-sm text-muted">
          尚未绑定企业档案，请在上方提交企业入驻申请。
        </div>

        <div v-else class="kv-grid">
          <div><div class="kv-label">企业全称</div><div class="kv-value">{{ store.companyProfile.value.name }}</div></div>
          <div><div class="kv-label">所属行业 / 规模</div><div class="kv-value">{{ store.companyProfile.value.industry }} · {{ store.companyProfile.value.scale }}</div></div>
          <div><div class="kv-label">所在城市</div><div class="kv-value">{{ store.companyProfile.value.city }}</div></div>
          <div><div class="kv-label">统一社会信用代码</div><div class="kv-value td-mono">{{ store.companyProfile.value.licenseNo }}</div></div>
          <div class="kv-item-full"><div class="kv-label">办公地址</div><div class="kv-value">{{ store.companyProfile.value.address || '-' }}</div></div>
          <div class="kv-item-full"><div class="kv-label">企业简介</div><div class="kv-value text-secondary">{{ store.companyProfile.value.description || '-' }}</div></div>
          <div v-if="store.companyProfile.value.auditRemark" class="kv-item-full">
            <div class="kv-label">平台风控审核说明</div>
            <div class="kv-value text-sm">{{ store.companyProfile.value.auditRemark }}</div>
          </div>
        </div>
      </div>

      <div class="card card-padded">
        <h2 class="section-title mb-16">招聘账号与成员信息</h2>
        <div class="kv-grid">
          <div><div class="kv-label">当前 HR 姓名</div><div class="kv-value">{{ store.currentUser.value?.realName || '-' }}</div></div>
          <div><div class="kv-label">登录账号</div><div class="kv-value td-mono">{{ store.currentUser.value?.username }}</div></div>
          <div><div class="kv-label">联系邮箱</div><div class="kv-value">{{ store.currentUser.value?.email || '-' }}</div></div>
          <div><div class="kv-label">角色权限</div><div class="kv-value"><span class="tag tag-primary">企业招聘负责人</span></div></div>
        </div>

        <div v-if="store.mySubmittedCompanies.value.length" class="mt-16" style="padding-top: 14px; border-top: 1px solid var(--border-light);">
          <div class="kv-label" style="margin-bottom: 8px;">我提交的企业入驻记录 ({{ store.mySubmittedCompanies.value.length }})</div>
          <div v-for="c in store.mySubmittedCompanies.value" :key="c.id" class="flex-between" style="padding: 8px 0; border-bottom: 1px solid var(--border-light);">
            <div>
              <div style="font-size: 13.5px; font-weight: 500;">{{ c.name }}</div>
              <div class="text-xs text-muted">{{ c.city }} · {{ formatDateTime(c.createdAt, true) }}</div>
            </div>
            <span class="status-pill" :class="getCompanyAuditMeta(c.auditStatus).tone">
              {{ getCompanyAuditMeta(c.auditStatus).label }}
            </span>
          </div>
        </div>
      </div>
    </div>

    <!-- Edit Company Profile Drawer -->
    <Drawer
      :open="editDrawerOpen"
      :width="520"
      title="编辑企业主体档案"
      :subtitle="store.companyProfile.value?.name || ''"
      @close="editDrawerOpen = false"
    >
      <div class="form-section">
        <div class="form-row-2 form-group">
          <div>
            <label class="form-label" for="co-edit-short">企业简称</label>
            <input id="co-edit-short" v-model="editForm.shortName" class="input" type="text" />
          </div>
          <div>
            <label class="form-label" for="co-edit-city">所在城市 <span class="form-required">*</span></label>
            <input id="co-edit-city" v-model="editForm.city" class="input" type="text" />
          </div>
        </div>
        <div class="form-row-2 form-group">
          <div>
            <label class="form-label" for="co-edit-ind">所属行业 <span class="form-required">*</span></label>
            <input id="co-edit-ind" v-model="editForm.industry" class="input" type="text" />
          </div>
          <div>
            <label class="form-label" for="co-edit-scale">人员规模</label>
            <select id="co-edit-scale" v-model="editForm.scale" class="select">
              <option value="0-20人">0-20人</option>
              <option value="20-99人">20-99人</option>
              <option value="100-499人">100-499人</option>
              <option value="500-999人">500-999人</option>
              <option value="1000-9999人">1000-9999人</option>
            </select>
          </div>
        </div>
        <div class="form-group">
          <label class="form-label" for="co-edit-web">官方网站</label>
          <input id="co-edit-web" v-model="editForm.website" class="input" type="url" placeholder="https://..." />
        </div>
        <div class="form-group">
          <label class="form-label" for="co-edit-addr">办公地址</label>
          <input id="co-edit-addr" v-model="editForm.address" class="input" type="text" />
        </div>
        <div class="form-group">
          <label class="form-label" for="co-edit-desc">企业简介</label>
          <textarea id="co-edit-desc" v-model="editForm.description" class="textarea" rows="4" />
        </div>
      </div>
      <template #footer>
        <button type="button" class="btn" @click="editDrawerOpen = false">取消</button>
        <button type="button" class="btn btn-primary" :disabled="savingEdit" @click="handleSaveEdit">
          {{ savingEdit ? '保存中...' : '保存修改' }}
        </button>
      </template>
    </Drawer>
  </div>
</template>

<style scoped>
.profile-cards {
  align-items: stretch;
}
.onboard-banner {
  padding: 12px 16px; border-radius: 8px; background: var(--warning-bg);
  border: 1px solid var(--warning-border); color: #92400E; font-size: 13px;
  display: flex; align-items: center; gap: 10px;
}
</style>
