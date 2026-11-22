<script setup lang="ts">
import type { OptionStat } from '@/api/analysis'
import { barWidth } from './charts'
import { formatCount, formatPercent } from './format'

defineProps<{ options: OptionStat[] }>()
</script>

<template>
  <ul class="bars sans">
    <li v-for="option in options" :key="option.value" class="row">
      <span class="label">{{ option.label }}</span>
      <span class="track" aria-hidden="true"><span class="fill" :style="{ width: `${barWidth(option.percent)}%` }" /></span>
      <span class="count mono">{{ formatCount(option.count) }} 份</span>
      <span class="percent mono">{{ formatPercent(option.percent) }}</span>
    </li>
  </ul>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位“份”“秒”回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.bars {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: var(--text-label);
}

.row {
  display: grid;
  grid-template-columns: minmax(0, 12rem) minmax(0, 1fr) 4.5rem 3.75rem;
  gap: var(--space-3);
  align-items: center;
}

.label {
  overflow-wrap: anywhere;
}

.track {
  display: block;
  height: 12px;
  background: var(--secondary);
  border-radius: var(--radius-sm);
}

.fill {
  display: block;
  height: 100%;
  background: var(--chart-1);
  border-radius: var(--radius-sm);
}

.count,
.percent {
  text-align: right;
  white-space: nowrap;
}

@media (max-width: 640px) {
  .row {
    grid-template-columns: minmax(0, 1fr) auto auto;
    gap: var(--space-1) var(--space-3);
  }

  .label {
    grid-column: 1 / -1;
  }
}
</style>
