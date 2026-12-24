<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { exportCsv, useAdminStore } from '../composables/useAdminStore'
import type { OperationLogItem } from '../types'

const store = useAdminStore()

const filter = reactive({
  keyword: '',
  module: 'ALL',
  result: 'ALL',
  date: ''
})

const page = ref(1)
const pageSize = 15
const detailOpen = ref(false)
const selectedLog = ref<OperationLogItem | null>(null)

const filteredLogs = computed(() => {
  const kw = filter.keyword.trim().toLowerCase()
  return store.allOperationLogs.value.filter((log) => {
    if (filter.module !== 'ALL' && log.module !== filter.module) return false
    if (filter.result !== 'ALL' && log.result !== filter.result) return false
    if (filter.date && !log.time.startsWith(filter.date)) return false
    if (kw) {
      const hay = `${log.operator} ${log.module} ${log.action} ${log.target} ${log.detail}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const totalPages = computed(() => Math.max(1, Math.ceil(filteredLogs.value.length / pageSize)))

watch(
  () => [filter.keyword, filter.module, filter.result, filter.date],
  () => {
    page.value = 1
  }
)
const pagedLogs = computed(() => {
  const safePage = Math.min(page.value, totalPages.value)
  const start = (safePage - 1) * pageSize
  return filteredLogs.value.slice(start, start + pageSize)
})

function openDetail(log: OperationLogItem) {
  selectedLog.value = log
  detailOpen.value = true
}

function handleExport() {
  const rows = filteredLogs.value.map((l) => [
    l.time,
    l.operator,
    l.module,
    l.action,
    l.target,
    l.result === 'SUCCESS' ? '成功' : '失败',
    l.detail
  ])
  exportCsv(
    `管理员操作日志_${new Date().toISOString().slice(0, 10)}.csv`,
    ['操作时间', '操作人', '所属模块', '操作类型', '操作对象', '执行结果', '备注说明'],
    rows
  )
  store.showToast(`已导出 ${rows.length} 条操作日志`, 'success')
}

function reset() {
  filter.keyword = ''
  filter.module = 'ALL'
  filter.result = 'ALL'
  filter.date = ''
  page.value = 1
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">操作日志</h1>
        <p class="page-subtitle">记录管理员在企业审核、职位合规、招聘会发布与词典配置中的关键操作轨迹。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn" @click="handleExport">
          <Icon name="download" :size="15" />
          <span>导出日志</span>
        </button>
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
            placeholder="搜索操作人、对象或说明"
          />
        </div>

        <select v-model="filter.module" class="select filter-field" style="width: 145px;">
          <option value="ALL">全部业务模块</option>
          <option value="企业审核">企业审核</option>
          <option value="职位合规">职位合规</option>
          <option value="招聘会管理">招聘会管理</option>
          <option value="意图词典">意图词典</option>
          <option value="智能服务">智能服务</option>
          <option value="系统管理">系统管理</option>
        </select>

        <select v-model="filter.result" class="select filter-field" style="width: 120px;">
          <option value="ALL">全部结果</option>
          <option value="SUCCESS">成功</option>
          <option value="FAILED">失败</option>
        </select>

        <input v-model="filter.date" class="input" type="date" aria-label="按日期筛选" style="width: 148px;" />

        <div class="filter-actions">
          <button type="button" class="btn btn-sm" @click="reset">重置</button>
        </div>
      </div>

      <div v-if="!filteredLogs.length" class="empty-state">
        <Icon name="file-text" :size="32" />
        <div class="empty-state-title">暂无匹配的操作日志</div>
        <p class="empty-state-desc">管理员执行审核、发布或配置更新后将自动记录在此处。</p>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th style="width: 148px;">操作时间</th>
              <th style="width: 132px;">操作人</th>
              <th style="width: 102px;">所属模块</th>
              <th style="width: 112px;">操作类型</th>
              <th style="min-width: 170px;">操作对象</th>
              <th style="width: 82px;">结果</th>
              <th style="min-width: 200px;">备注说明</th>
              <th style="width: 68px;">详情</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="log in pagedLogs" :key="log.id">
              <td class="text-xs text-muted td-num" style="white-space: nowrap;">{{ log.time }}</td>
              <td style="white-space: nowrap;">{{ log.operator }}</td>
              <td><span class="tag">{{ log.module }}</span></td>
              <td style="font-weight: 500; white-space: nowrap;">{{ log.action }}</td>
              <td>{{ log.target }}</td>
              <td>
                <span class="status-pill" :class="log.result === 'SUCCESS' ? 'success' : 'danger'">
                  <span class="status-dot" />
                  <span>{{ log.result === 'SUCCESS' ? '成功' : '失败' }}</span>
                </span>
              </td>
              <td class="text-secondary text-sm">{{ log.detail }}</td>
              <td>
                <button type="button" class="link-btn" @click="openDetail(log)">查看</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div class="table-footer">
        <span>共 {{ filteredLogs.length }} 条操作记录（第 {{ Math.min(page, totalPages) }} / {{ totalPages }} 页）</span>
        <div v-if="totalPages > 1" class="flex-center">
          <button type="button" class="btn btn-sm" :disabled="page <= 1" @click="page--">上一页</button>
          <button type="button" class="btn btn-sm" :disabled="page >= totalPages" @click="page++">下一页</button>
        </div>
      </div>
    </div>

    <Drawer
      :open="detailOpen"
      :width="480"
      title="操作日志详情"
      :subtitle="selectedLog ? `${selectedLog.module} · ${selectedLog.time}` : ''"
      @close="detailOpen = false"
    >
      <template v-if="selectedLog">
        <div class="kv-grid">
          <div><div class="kv-label">日志编号</div><div class="kv-value td-mono">{{ selectedLog.id }}</div></div>
          <div><div class="kv-label">操作时间</div><div class="kv-value td-num">{{ selectedLog.time }}</div></div>
          <div><div class="kv-label">操作人</div><div class="kv-value">{{ selectedLog.operator }}</div></div>
          <div><div class="kv-label">执行结果</div><div class="kv-value"><span class="status-pill" :class="selectedLog.result === 'SUCCESS' ? 'success' : 'danger'"><span class="status-dot" /><span>{{ selectedLog.result === 'SUCCESS' ? '成功' : '失败' }}</span></span></div></div>
          <div><div class="kv-label">所属模块</div><div class="kv-value">{{ selectedLog.module }}</div></div>
          <div><div class="kv-label">操作类型</div><div class="kv-value">{{ selectedLog.action }}</div></div>
          <div class="kv-item-full"><div class="kv-label">操作对象</div><div class="kv-value">{{ selectedLog.target }}</div></div>
          <div class="kv-item-full"><div class="kv-label">详细说明</div><div class="kv-value text-secondary">{{ selectedLog.detail }}</div></div>
        </div>
      </template>
      <template #footer>
        <button type="button" class="btn btn-primary" @click="detailOpen = false">关闭</button>
      </template>
    </Drawer>
  </div>
</template>
