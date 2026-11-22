<script setup lang="ts">
import { ref } from 'vue'
import type { OptionStat } from '@/api/analysis'
import BarList from './BarList.vue'
import PieChart from './PieChart.vue'

defineProps<{ options: OptionStat[]; allowPie: boolean }>()

const mode = ref<'bar' | 'pie'>('bar')
</script>

<template>
  <div class="chart">
    <div v-if="allowPie" class="switch sans" role="group" aria-label="图表类型">
      <button type="button" :aria-pressed="mode === 'bar'" @click="mode = 'bar'">柱状</button>
      <button type="button" :aria-pressed="mode === 'pie'" @click="mode = 'pie'">饼图</button>
    </div>
    <!-- 换图表类型时旧图先淡出，新图再淡入。 -->
    <Transition name="chart-swap" mode="out-in">
      <PieChart v-if="allowPie && mode === 'pie'" key="pie" :options="options" />
      <BarList v-else key="bar" :options="options" />
    </Transition>
    <p v-if="!allowPie" class="note sans">多选题一人可选多项，占比之和可能超过 100%，所以只用柱状图。</p>
  </div>
</template>

<style scoped>
.chart {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.switch {
  display: flex;
  gap: var(--space-1);
  font-size: var(--text-xs);
}

.switch button {
  height: 28px;
  padding: 0 var(--space-3);
  border: 0;
  border-radius: var(--radius-sm);
  background: var(--secondary);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.switch button[aria-pressed='true'] {
  background: var(--ink);
  color: var(--on-primary);
}

.note {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}
.chart-swap-enter-active,
.chart-swap-leave-active {
  transition: opacity var(--dur-fast) var(--ease-out);
}

.chart-swap-enter-from,
.chart-swap-leave-to {
  opacity: 0;
}
</style>
