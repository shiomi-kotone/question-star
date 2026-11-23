<script setup lang="ts">
import { computed } from 'vue'
import type { SummaryResult } from '@/api/analysis'
import BarList from './BarList.vue'
import MatrixTable from './MatrixTable.vue'
import NpsSummary from './NpsSummary.vue'
import NumericStats from './NumericStats.vue'
import OptionChart from './OptionChart.vue'
import RankingTable from './RankingTable.vue'
import { formatCount } from './format'

/** 一道题的统计图表。分题统计卡和解读依据抽屉共用，两处的数字和画法保持一致。 */
const props = defineProps<{ result: SummaryResult }>()

const hasOptions = computed(() => (props.result.options?.length ?? 0) > 0)
</script>

<template>
  <p v-if="result.answered === 0" class="note sans">这道题还没有人作答。</p>
  <MatrixTable v-else-if="result.rows" :rows="result.rows" />
  <RankingTable v-else-if="result.ranking" :ranking="result.ranking" :answered="result.answered" />
  <ul v-else-if="result.blanks" class="blanks sans">
    <li v-for="blank in result.blanks" :key="blank.value"><span>{{ blank.label }}</span><span class="mono">{{ formatCount(blank.filled) }} 份填写</span></li>
  </ul>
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
.blanks {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
  font-size: var(--text-sm);
}

.blanks li {
  display: flex;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-1) 0;
  border-bottom: 1px solid var(--line);
}

.note {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}
</style>
