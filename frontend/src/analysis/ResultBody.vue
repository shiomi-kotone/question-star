<script setup lang="ts">
import { computed } from 'vue'
import type { SummaryResult } from '@/api/analysis'
import BarList from './BarList.vue'
import MatrixTable from './MatrixTable.vue'
import NpsSummary from './NpsSummary.vue'
import NumericStats from './NumericStats.vue'
import OptionChart from './OptionChart.vue'
import { formatCount } from './format'

/** 一道题的统计图表。分题统计卡和解读依据抽屉共用，两处的数字和画法保持一致。 */
const props = defineProps<{ result: SummaryResult }>()

const hasOptions = computed(() => (props.result.options?.length ?? 0) > 0)
</script>

<template>
  <p v-if="result.answered === 0" class="note sans">这道题还没有人作答。</p>
  <MatrixTable v-else-if="result.rows" :rows="result.rows" />
  <template v-else-if="result.nps">
    <NpsSummary :nps="result.nps" />
    <NumericStats v-if="result.numeric" :numeric="result.numeric" :show-range="false" />
  </template>
  <template v-else-if="result.numeric">
    <NumericStats :numeric="result.numeric" :show-range="!hasOptions" />
    <BarList v-if="hasOptions" :options="result.options ?? []" />
  </template>
  <OptionChart v-else-if="hasOptions" :options="result.options ?? []" :allow-pie="result.type !== 'multiple_choice'" />
  <p v-else class="note sans">共 <span class="mono">{{ formatCount(result.answered) }}</span> 份作答。文本内容请到答卷页查看。</p>
</template>

<style scoped>
.note {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}
</style>
