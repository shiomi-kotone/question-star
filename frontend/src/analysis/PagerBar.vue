<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ page: number; pageSize: number; total: number }>()
defineEmits<{ change: [page: number] }>()

const pages = computed(() => Math.max(1, Math.ceil(props.total / props.pageSize)))
</script>

<template>
  <nav class="pager sans" aria-label="分页">
    <span>共 <span class="mono">{{ total }}</span> 条，第 <span class="mono">{{ page }}</span> / <span class="mono">{{ pages }}</span> 页</span>
    <span class="buttons">
      <button type="button" class="button button--ghost" :disabled="page <= 1" @click="$emit('change', page - 1)">上一页</button>
      <button type="button" class="button button--ghost" :disabled="page >= pages" @click="$emit('change', page + 1)">下一页</button>
    </span>
  </nav>
</template>

<style scoped>
.pager {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.buttons {
  display: flex;
  gap: var(--space-2);
}

.button {
  height: 34px;
  font-size: var(--text-label);
}

.button:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}
</style>
