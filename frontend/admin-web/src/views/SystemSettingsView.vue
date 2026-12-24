<script setup lang="ts">
import { reactive } from 'vue'
import { useAdminStore } from '../composables/useAdminStore'

const store = useAdminStore()

const draft = reactive({
  autoComplianceScan: store.settings.value.autoComplianceScan,
  highRiskDoubleConfirm: store.settings.value.highRiskDoubleConfirm,
  fallbackAlertThreshold: store.settings.value.fallbackAlertThreshold,
  latencyWarnMs: store.settings.value.latencyWarnMs,
  monitorAutoRefreshSec: store.settings.value.monitorAutoRefreshSec
})

function save() {
  store.updateSettings({
    autoComplianceScan: draft.autoComplianceScan,
    highRiskDoubleConfirm: draft.highRiskDoubleConfirm,
    fallbackAlertThreshold: Math.max(1, Math.min(100, Number(draft.fallbackAlertThreshold) || 15)),
    latencyWarnMs: Math.max(200, Math.min(10000, Number(draft.latencyWarnMs) || 1500)),
    monitorAutoRefreshSec: Number(draft.monitorAutoRefreshSec) || 0
  })
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">系统设置</h1>
        <p class="page-subtitle">配置平台风控审核策略、智能服务告警阈值及管理员账号信息。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-primary" @click="save">保存配置</button>
      </div>
    </div>

    <div class="grid-2">
      <!-- 左侧：风控与监控策略 -->
      <div class="card card-padded">
        <h2 class="section-title mb-16">风控与智能监控策略</h2>

        <div class="setting-item">
          <div>
            <div class="setting-title">职位合规自动风险扫描</div>
            <div class="setting-desc">在职位审核列表与详情抽屉中自动检测敏感词、歧视性描述与异常薪资区间。</div>
          </div>
          <button
            type="button"
            role="switch"
            aria-label="职位合规自动风险扫描"
            :aria-checked="draft.autoComplianceScan"
            class="switch switch-btn"
            @click="draft.autoComplianceScan = !draft.autoComplianceScan"
          >
            <span class="switch-track" :class="{ checked: draft.autoComplianceScan }">
              <span class="switch-thumb" />
            </span>
          </button>
        </div>

        <div class="setting-item">
          <div>
            <div class="setting-title">高风险企业重点复核提示</div>
            <div class="setting-desc">对评定为中/高风险的企业在审核队列与工作台待办中进行醒目标注。</div>
          </div>
          <button
            type="button"
            role="switch"
            aria-label="高风险企业重点复核提示"
            :aria-checked="draft.highRiskDoubleConfirm"
            class="switch switch-btn"
            @click="draft.highRiskDoubleConfirm = !draft.highRiskDoubleConfirm"
          >
            <span class="switch-track" :class="{ checked: draft.highRiskDoubleConfirm }">
              <span class="switch-thumb" />
            </span>
          </button>
        </div>

        <div class="form-row-2 mt-16">
          <div class="form-group">
            <label class="form-label" for="setting-fallback-threshold">服务降级率告警阈值 (%)</label>
            <input id="setting-fallback-threshold" v-model.number="draft.fallbackAlertThreshold" class="input" type="number" min="1" max="100" />
            <div class="form-hint">降级率达到此值时触发顶部红点与待办提醒</div>
          </div>
          <div class="form-group">
            <label class="form-label" for="setting-latency-warn">响应延迟预警阈值 (ms)</label>
            <input id="setting-latency-warn" v-model.number="draft.latencyWarnMs" class="input" type="number" min="200" max="10000" step="100" />
            <div class="form-hint">智能体均耗超出后状态标记为「延迟偏高」</div>
          </div>
        </div>

        <div class="form-group mt-12">
          <label class="form-label" for="setting-auto-refresh">智能体监控自动刷新频率</label>
          <select id="setting-auto-refresh" v-model.number="draft.monitorAutoRefreshSec" class="select" style="max-width: 240px;">
            <option :value="0">关闭自动刷新</option>
            <option :value="15">每 15 秒刷新</option>
            <option :value="30">每 30 秒刷新</option>
            <option :value="60">每 60 秒刷新</option>
          </select>
        </div>
      </div>

      <!-- 右侧：当前管理员账户 -->
      <div class="card card-padded">
        <h2 class="section-title mb-16">当前管理员账户</h2>
        <div class="kv-grid">
          <div>
            <div class="kv-label">管理员姓名</div>
            <div class="kv-value">{{ store.currentUser.value?.realName || '平台风控管理员' }}</div>
          </div>
          <div>
            <div class="kv-label">登录账号</div>
            <div class="kv-value td-mono">{{ store.currentUser.value?.username || 'admin' }}</div>
          </div>
          <div>
            <div class="kv-label">权限角色</div>
            <div class="kv-value"><span class="tag tag-primary">平台管理员</span></div>
          </div>
          <div>
            <div class="kv-label">联系邮箱</div>
            <div class="kv-value">{{ store.currentUser.value?.email || 'admin@jobmeet.example' }}</div>
          </div>
          <div>
            <div class="kv-label">联系电话</div>
            <div class="kv-value">{{ store.currentUser.value?.phone || '-' }}</div>
          </div>
          <div>
            <div class="kv-label">会话状态</div>
            <div class="kv-value">
              <span class="status-pill success">
                <span class="status-dot" />
                <span>已认证在线</span>
              </span>
            </div>
          </div>
        </div>

        <div class="account-actions mt-16">
          <button type="button" class="btn btn-danger-outline" @click="store.logout()">退出当前账号</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.setting-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 0;
  border-bottom: 1px solid var(--border-light);
}

.setting-item:first-of-type {
  padding-top: 0;
}

.setting-title {
  font-size: 14px;
  font-weight: 500;
  color: var(--text-primary);
}

.setting-desc {
  margin-top: 3px;
  font-size: 12.5px;
  color: var(--text-muted);
}

.account-actions {
  padding-top: 16px;
  border-top: 1px solid var(--border-light);
}

.switch-btn {
  border: none;
  background: transparent;
  padding: 0;
}

.switch-btn:focus-visible .switch-track {
  outline: 2px solid var(--primary);
  outline-offset: 2px;
}
</style>
