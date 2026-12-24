<script setup lang="ts">
import { computed, ref } from 'vue'
import Icon from '../components/Icon.vue'
import { useAdminStore } from '../composables/useAdminStore'

const store = useAdminStore()
const categoryFilter = ref<'ALL' | 'COMPANY' | 'JOB' | 'JOBFAIR' | 'AI'>('ALL')

const tasks = computed(() => store.todoTasks.value)

const filteredTasks = computed(() =>
  categoryFilter.value === 'ALL' ? tasks.value : tasks.value.filter((t) => t.category === categoryFilter.value)
)

const counts = computed(() => ({
  ALL: tasks.value.length,
  COMPANY: tasks.value.filter((t) => t.category === 'COMPANY').length,
  JOB: tasks.value.filter((t) => t.category === 'JOB').length,
  JOBFAIR: tasks.value.filter((t) => t.category === 'JOBFAIR').length,
  AI: tasks.value.filter((t) => t.category === 'AI').length
}))
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">待办事项</h1>
        <p class="page-subtitle">集中处理企业入驻审批、职位合规复核、招聘会筹备及服务异常提醒。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn" @click="store.refreshAll()">
          <Icon name="refresh" :size="15" />
          <span>刷新待办</span>
        </button>
      </div>
    </div>

    <div class="card">
      <div class="status-tabs" style="border-top: none;">
        <button
          v-for="tab in [
            { key: 'ALL', label: '全部待办', count: counts.ALL },
            { key: 'COMPANY', label: '企业审核', count: counts.COMPANY },
            { key: 'JOB', label: '职位合规', count: counts.JOB },
            { key: 'JOBFAIR', label: '招聘会跟进', count: counts.JOBFAIR },
            { key: 'AI', label: '服务告警', count: counts.AI }
          ]"
          :key="tab.key"
          type="button"
          class="status-tab"
          :class="{ active: categoryFilter === tab.key }"
          @click="categoryFilter = tab.key as any"
        >
          <span>{{ tab.label }}</span>
          <span class="status-tab-count">({{ tab.count }})</span>
        </button>
      </div>

      <div v-if="!filteredTasks.length" class="empty-state">
        <Icon name="check-circle" :size="32" style="color: var(--success);" />
        <div class="empty-state-title">当前分类下暂无待处理任务</div>
        <p class="empty-state-desc">所有运营与审核事项均处于正常状态。</p>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th style="width: 110px;">优先级</th>
              <th style="width: 110px;">任务类型</th>
              <th>事项说明</th>
              <th style="width: 140px;">时间</th>
              <th style="width: 120px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="task in filteredTasks" :key="task.id">
              <td>
                <span
                  class="status-pill"
                  :class="task.priority === 'HIGH' ? 'danger' : task.priority === 'MEDIUM' ? 'warning' : 'info'"
                >
                  <span class="status-dot" />
                  <span>{{ task.priority === 'HIGH' ? '高优先' : task.priority === 'MEDIUM' ? '待审核' : '常规' }}</span>
                </span>
              </td>
              <td><span class="tag">{{ task.categoryLabel }}</span></td>
              <td>
                <div style="font-weight: 500;">{{ task.title }}</div>
                <div class="text-xs text-muted" style="margin-top: 3px;">{{ task.detail }}</div>
              </td>
              <td class="text-xs text-muted td-num">{{ task.time }}</td>
              <td>
                <button type="button" class="link-btn" @click="store.setMenu(task.targetMenu)">
                  {{ task.actionLabel }}
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>
</template>
