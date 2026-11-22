<script setup lang="ts">
import RippleMark from '@/components/ui/RippleMark.vue'

/**
 * 页面共用的加载、空、出错状态。
 * ripple 是可选的：加载时用循环的水波纹代替骨架屏，空状态时在说明前放一个静止的水波纹。
 * 不传时和原来一样，别的页面不受影响。
 */
defineProps<{
  kind: 'loading' | 'empty' | 'error'
  message?: string
  ripple?: boolean
}>()

defineEmits<{ retry: [] }>()
</script>

<template>
  <div v-if="kind === 'loading' && ripple" class="waiting sans" role="status">
    <RippleMark :size="40" mode="loop" />
    <p>{{ message ?? '正在加载' }}</p>
  </div>
  <div v-else-if="kind === 'loading'" class="skeleton" role="status" aria-label="正在加载">
    <span /><span /><span />
  </div>
  <div v-else class="block sans" :data-kind="kind" :role="kind === 'error' ? 'alert' : undefined">
    <RippleMark v-if="ripple && kind === 'empty'" :size="28" mode="static" />
    <p>{{ message }}</p>
    <div class="actions">
      <button v-if="kind === 'error'" type="button" class="button button--ghost" @click="$emit('retry')">重试</button>
      <slot />
    </div>
  </div>
</template>

<style scoped>
.waiting {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-10) 0;
  font-size: var(--text-label);
  color: var(--ink-muted);
  animation: status-in var(--dur) var(--ease-out) backwards;
}

.skeleton {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-6) 0;
}

.skeleton span {
  height: 18px;
  border-radius: var(--radius-sm);
  background: linear-gradient(90deg, var(--secondary) 25%, var(--surface-raised) 50%, var(--secondary) 75%);
  background-size: 200% 100%;
  animation: shimmer var(--dur-ambient) linear infinite;
}

.skeleton span:nth-child(2) {
  width: 80%;
}

.skeleton span:nth-child(3) {
  width: 60%;
}

@keyframes shimmer {
  from {
    background-position: 200% 0;
  }

  to {
    background-position: -200% 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .skeleton span {
    animation: none;
  }
}

.block {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-6);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface);
  font-size: var(--text-sm);
}

.block[data-kind='error'] p {
  color: var(--danger);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.actions:empty {
  display: none;
}

/* 等待块出现时淡入，不位移，避免和下面的内容一起跳。 */
@keyframes status-in {
  from {
    opacity: 0;
  }
}
</style>
