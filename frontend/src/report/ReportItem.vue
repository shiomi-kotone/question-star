<script setup lang="ts">
import { computed } from 'vue'
import type { ResearchReport, ReportEntry } from '@/api/analysis'
import BarList from '@/analysis/BarList.vue'
import ResultBody from '@/analysis/ResultBody.vue'
import { codeBars, frequencyNote } from '@/coding/coding'
import { claimIsUnstable, unstableScenarios } from '@/analysis/robustness'
import { resultIds } from './report'

/** 研究报告里的一道题：题干、变量名、来源、“为什么问”、统计结果和结论体检。 */
const props = defineProps<{ entry: ReportEntry; report: ResearchReport }>()

const result = computed(() => (props.entry.resultId ? props.report.results[props.entry.resultId] : undefined))
const ids = computed(() => resultIds(props.entry, props.report))
const unstable = computed(() => claimIsUnstable(ids.value, props.report.robustness))
const scenarios = computed(() => unstableScenarios(ids.value, props.report.robustness))
const coded = computed(() => props.report.coding?.[props.entry.code])
</script>

<template>
  <article class="raised item print-keep">
    <header>
      <h3>{{ entry.title }}</h3>
      <span class="code mono">{{ entry.code }}</span>
      <span class="origin sans" :data-origin="entry.origin">{{ entry.originLabel }}</span>
    </header>
    <p v-if="entry.whyAsked" class="why sans">为什么问：{{ entry.whyAsked }}</p>
    <ResultBody v-if="result" :result="result" />
    <p v-else class="muted sans">这道题没有可统计的结果（比如文本题），见答卷明细。</p>
    <div v-if="coded && coded.codes.length" class="coding">
      <h4 class="sans">编码结果</h4>
      <BarList :options="codeBars(coded)" />
      <p class="muted sans">{{ frequencyNote(coded) }}编码覆盖全部版本的有效答卷，不随上方的范围变化。</p>
    </div>
    <p v-if="unstable" class="unstable sans">结论体检：在{{ scenarios.join('、') }}后有变化，引用这项结果时要说明。</p>
  </article>
</template>

<style scoped>
.item {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-4) var(--space-5);
}

header {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1) var(--space-3);
}

h3 {
  margin: 0;
  font-size: var(--text-body);
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.code {
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.origin {
  padding: 0 var(--space-2);
  border-radius: var(--radius-pill);
  background: var(--secondary);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  line-height: 1.7;
}

.origin[data-origin='scale'] {
  background: var(--success-tint);
  color: var(--success);
}

.origin[data-origin='ai_untouched'],
.origin[data-origin='scale_degraded'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.why,
.muted {
  margin: 0;
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.coding {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
}

h4 {
  margin: 0;
  font-size: var(--text-sm);
  font-weight: 600;
}

.unstable {
  margin: 0;
  color: var(--warning);
  font-size: var(--text-sm);
}

@media (max-width: 640px) {
  .item {
    padding: var(--space-4);
  }
}
</style>
