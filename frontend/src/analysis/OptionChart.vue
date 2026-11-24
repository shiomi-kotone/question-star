<script setup lang="ts">
import { computed, ref } from 'vue'
import type { OptionStat } from '@/api/analysis'
import BarList from './BarList.vue'
import LineChart from './LineChart.vue'
import PieChart from './PieChart.vue'

/**
 * 图表切换（ANA-03）：柱状图总是可以用；饼图只给单选这类占比加起来是 100% 的题（多于六类时小类并入“其他”）；
 * 折线图只给有先后顺序的选项（打分、量表），看分布的形状。默认柱状图，比较相近的数值最清楚。
 */
const props = withDefaults(defineProps<{ options: OptionStat[]; allowPie: boolean; allowLine?: boolean; note?: string }>(), { allowLine: false })

const mode = ref<'bar' | 'pie' | 'line'>('bar')
const modes = computed(() => [
  { key: 'bar' as const, label: '柱状' },
  ...(props.allowPie ? [{ key: 'pie' as const, label: '饼图' }] : []),
  ...(props.allowLine ? [{ key: 'line' as const, label: '折线' }] : []),
])
</script>

<template>
  <div class="chart">
    <div v-if="modes.length > 1" class="switch sans" role="group" aria-label="图表类型">
      <button v-for="entry in modes" :key="entry.key" type="button" :aria-pressed="mode === entry.key" @click="mode = entry.key">{{ entry.label }}</button>
    </div>
    <!-- 换图表类型时旧图先淡出，新图再淡入。 -->
    <Transition name="chart-swap" mode="out-in">
      <PieChart v-if="allowPie && mode === 'pie'" key="pie" :options="options" />
      <LineChart v-else-if="allowLine && mode === 'line'" key="line" :options="options" />
      <BarList v-else key="bar" :options="options" />
    </Transition>
    <p v-if="note" class="note sans">{{ note }}</p>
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
