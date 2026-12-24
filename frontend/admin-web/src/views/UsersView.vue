<script setup lang="ts">
import { computed, ref } from 'vue'
import Drawer from '../components/Drawer.vue'
import Icon from '../components/Icon.vue'
import { useAdminStore } from '../composables/useAdminStore'
import type { PlatformUser } from '../types'

const store = useAdminStore()

const keyword = ref('')
const roleFilter = ref<'ALL' | 'CANDIDATE' | 'RECRUITER' | 'ADMIN'>('ALL')
const detailOpen = ref(false)
const selectedUser = ref<PlatformUser | null>(null)

function openUserDetail(u: PlatformUser) {
  selectedUser.value = u
  detailOpen.value = true
}

const counts = computed(() => {
  const list = store.platformUsers.value
  return {
    ALL: list.length,
    CANDIDATE: list.filter((u) => u.role === 'CANDIDATE').length,
    RECRUITER: list.filter((u) => u.role === 'RECRUITER').length,
    ADMIN: list.filter((u) => u.role === 'ADMIN').length
  }
})

const filteredUsers = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return store.platformUsers.value.filter((u) => {
    if (roleFilter.value !== 'ALL' && u.role !== roleFilter.value) return false
    if (kw) {
      const hay = `${u.username} ${u.realName || ''} ${u.email || ''} ${u.phone || ''}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

function roleMeta(role: string) {
  if (role === 'ADMIN') return { label: '平台管理员', cls: 'tag-danger' }
  if (role === 'RECRUITER') return { label: '企业 HR', cls: 'tag-primary' }
  return { label: '求职者', cls: 'tag-success' }
}

function companyNameFor(companyId?: number | null): string {
  if (!companyId) return '-'
  return store.companies.value.find((c) => c.id === companyId)?.name || `企业 #${companyId}`
}
</script>

<template>
  <div>
    <div class="page-header">
      <div>
        <h1 class="page-title">用户账号管理</h1>
        <p class="page-subtitle">查看全平台求职者、企业 HR 与管理员账号状态及所属企业绑定关系。</p>
      </div>
      <div class="page-actions">
        <button type="button" class="btn btn-sm" @click="store.loadPlatformUsers()">
          <Icon name="refresh" :size="14" />
          <span>刷新列表</span>
        </button>
      </div>
    </div>

    <div class="card">
      <div class="filter-bar">
        <div class="input-with-icon filter-field-search">
          <span class="input-icon"><Icon name="search" :size="15" /></span>
          <input v-model="keyword" class="input" type="text" placeholder="搜索账号、姓名、邮箱或手机号" />
        </div>
      </div>

      <div class="status-tabs">
        <button
          v-for="tab in [
            { key: 'ALL', label: '全部账号', count: counts.ALL },
            { key: 'CANDIDATE', label: '求职者', count: counts.CANDIDATE },
            { key: 'RECRUITER', label: '企业 HR', count: counts.RECRUITER },
            { key: 'ADMIN', label: '平台管理员', count: counts.ADMIN }
          ]"
          :key="tab.key"
          type="button"
          class="status-tab"
          :class="{ active: roleFilter === tab.key }"
          @click="roleFilter = tab.key as any"
        >
          <span>{{ tab.label }}</span>
          <span class="status-tab-count">({{ tab.count }})</span>
        </button>
      </div>

      <div v-if="!filteredUsers.length" class="empty-state">
        <Icon name="users" :size="32" />
        <div class="empty-state-title">暂无符合条件的账号记录</div>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>ID</th>
              <th>用户名 / 姓名</th>
              <th>角色类型</th>
              <th>绑定企业</th>
              <th>联系方式</th>
              <th>状态</th>
              <th style="width: 84px;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="u in filteredUsers" :key="u.id">
              <td class="td-num text-muted">#{{ u.id }}</td>
              <td>
                <div style="font-weight: 500; cursor: pointer;" @click="openUserDetail(u)">{{ u.realName || u.username }}</div>
                <div class="text-xs td-mono">{{ u.username }}</div>
              </td>
              <td><span class="tag" :class="roleMeta(u.role).cls">{{ roleMeta(u.role).label }}</span></td>
              <td class="text-sm text-secondary">{{ companyNameFor(u.companyId) }}</td>
              <td class="text-xs text-muted">
                <div>{{ u.email || '-' }}</div>
                <div v-if="u.phone">{{ u.phone }}</div>
              </td>
              <td>
                <span class="status-pill" :class="u.status === 0 ? 'danger' : 'success'">
                  <span class="status-dot" />
                  <span>{{ u.status === 0 ? '已禁用' : '正常' }}</span>
                </span>
              </td>
              <td>
                <button type="button" class="link-btn" @click="openUserDetail(u)">详情</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <div class="table-footer">
        <span>共 {{ filteredUsers.length }} 个平台账号</span>
      </div>
    </div>

    <Drawer
      :open="detailOpen"
      :width="460"
      :title="selectedUser ? `${selectedUser.realName || selectedUser.username} · 账号详情` : '账号详情'"
      :subtitle="selectedUser ? `账号 ID #${selectedUser.id} · ${roleMeta(selectedUser.role).label}` : ''"
      @close="detailOpen = false"
    >
      <template v-if="selectedUser">
        <div class="kv-grid">
          <div><div class="kv-label">登录账号</div><div class="kv-value td-mono">{{ selectedUser.username }}</div></div>
          <div><div class="kv-label">真实姓名</div><div class="kv-value">{{ selectedUser.realName || '-' }}</div></div>
          <div><div class="kv-label">角色类型</div><div class="kv-value"><span class="tag" :class="roleMeta(selectedUser.role).cls">{{ roleMeta(selectedUser.role).label }}</span></div></div>
          <div>
            <div class="kv-label">账号状态</div>
            <div class="kv-value">
              <span class="status-pill" :class="selectedUser.status === 0 ? 'danger' : 'success'">
                <span class="status-dot" />
                <span>{{ selectedUser.status === 0 ? '已禁用' : '正常' }}</span>
              </span>
            </div>
          </div>
          <div class="kv-item-full"><div class="kv-label">绑定企业</div><div class="kv-value">{{ companyNameFor(selectedUser.companyId) }}</div></div>
          <div><div class="kv-label">电子邮箱</div><div class="kv-value">{{ selectedUser.email || '-' }}</div></div>
          <div><div class="kv-label">联系电话</div><div class="kv-value">{{ selectedUser.phone || '-' }}</div></div>
        </div>
      </template>
      <template #footer>
        <button type="button" class="btn btn-primary" @click="detailOpen = false">关闭</button>
      </template>
    </Drawer>
  </div>
</template>
