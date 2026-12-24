<script setup lang="ts">
import Icon from './Icon.vue'

withDefaults(
  defineProps<{
    open: boolean
    title: string
    message: string
    confirmText?: string
    cancelText?: string
    danger?: boolean
    loading?: boolean
  }>(),
  {
    confirmText: '确认',
    cancelText: '取消',
    danger: false,
    loading: false
  }
)

const emit = defineEmits<{
  (e: 'confirm'): void
  (e: 'cancel'): void
}>()
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="confirm-overlay" @click.self="!loading && emit('cancel')">
      <div class="confirm-dialog card" role="alertdialog" aria-modal="true">
        <div class="confirm-head">
          <div class="confirm-icon" :class="danger ? 'danger' : 'warning'">
            <Icon name="alert-triangle" :size="18" />
          </div>
          <div style="min-width: 0;">
            <h3 class="confirm-title">{{ title }}</h3>
            <p class="confirm-msg">{{ message }}</p>
          </div>
        </div>
        <div class="confirm-actions">
          <button type="button" class="btn btn-sm" :disabled="loading" @click="emit('cancel')">
            {{ cancelText }}
          </button>
          <button
            type="button"
            class="btn btn-sm"
            :class="danger ? 'btn-danger' : 'btn-primary'"
            :disabled="loading"
            @click="emit('confirm')"
          >
            {{ loading ? '处理中...' : confirmText }}
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.confirm-overlay {
  position: fixed;
  inset: 0;
  background: rgba(29, 33, 41, 0.42);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
  z-index: 1200;
}

.confirm-dialog {
  width: 100%;
  max-width: 420px;
  padding: 20px;
}

.confirm-head {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.confirm-icon {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.confirm-icon.danger {
  background: var(--danger-bg);
  color: var(--danger);
}

.confirm-icon.warning {
  background: var(--warning-bg);
  color: var(--warning);
}

.confirm-title {
  margin: 0;
  font-size: 15.5px;
  font-weight: 600;
  color: var(--text-primary);
}

.confirm-msg {
  margin: 6px 0 0;
  font-size: 13.5px;
  color: var(--text-secondary);
  line-height: 1.55;
}

.confirm-actions {
  margin-top: 20px;
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
