<script setup lang="ts">
import { computed } from 'vue'
import { stateLabels } from '@/stores/survey'

const props = defineProps<{ state: string }>()
const label = computed(() => stateLabels[props.state] ?? props.state)
</script>

<template>
  <span class="pill sans" :data-state="state"><span class="dot" />{{ label }}</span>
</template>

<style scoped>
.pill {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 9px;
  border-radius: var(--radius-pill);
  background: var(--info-tint);
  color: var(--info);
  font-size: var(--text-xs);
  font-weight: 500;
  white-space: nowrap;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.pill[data-state='collecting'] {
  background: var(--success-tint);
  color: var(--success);
}

.pill[data-state='paused'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.pill[data-state='ended'],
.pill[data-state='archived'] {
  background: var(--secondary);
  color: var(--ink-muted);
}
</style>
