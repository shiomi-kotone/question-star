<script setup lang="ts">
import { computed } from 'vue'
import type { CompareResult, CorrelationResult, CrosstabResult, PlannedEntry, ResearchReport } from '@/api/analysis'
import { crosstabGrid } from '@/analysis/crosstab'
import { formatDecimal, formatPercent, formatPValue } from '@/analysis/format'
import { claimIsUnstable, unstableScenarios } from '@/analysis/robustness'
import { originText, plannedRobustnessIds, plannedSummary } from '@/plan/plan'

/** 研究报告里的一项计划分析（RES-06）：写下的时间、结果和结论体检。数字和分析页相同。 */
const props = defineProps<{ entry: PlannedEntry; report: ResearchReport }>()

const crosstab = computed(() => (props.entry.type === 'crosstab' && props.entry.result ? crosstabGrid(props.entry.result as CrosstabResult) : null))
const crosstabColumns = computed(() => (props.entry.type === 'crosstab' && props.entry.result ? (props.entry.result as CrosstabResult).columns : []))
const compare = computed(() => (props.entry.type === 'compare' ? (props.entry.result as CompareResult | null) : null))
const correlation = computed(() => (props.entry.type === 'correlation' ? (props.entry.result as CorrelationResult | null) : null))
const ids = computed(() => plannedRobustnessIds(props.entry))
const unstable = computed(() => claimIsUnstable(ids.value, props.report.robustness))
const scenarios = computed(() => unstableScenarios(ids.value, props.report.robustness))
const labelOf = (code: string) => correlation.value?.variables.find((variable) => variable.code === code)?.label ?? code
</script>

<template>
  <article class="raised planned print-keep sans">
    <header>
      <h3>{{ entry.label }}</h3>
      <span class="badge" :data-tone="entry.origin?.preregistered ? 'pre' : 'late'">{{ entry.origin?.preregistered ? '预先计划' : '探索性' }}</span>
    </header>
    <p class="origin">{{ originText(entry.origin) }}</p>
    <p v-if="entry.error" class="error">没有执行：{{ entry.error }}</p>
    <template v-else-if="entry.result">
      <p class="summary">{{ plannedSummary(entry) }}</p>

      <div v-if="crosstab" class="table-wrap" tabindex="0" role="region" :aria-label="`${entry.label}的交叉表，可横向滚动`">
        <table>
          <thead>
            <tr>
              <th scope="col" />
              <th v-for="column in crosstabColumns" :key="column.value" scope="col" class="num">{{ column.label }}</th>
              <th scope="col" class="num">合计</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in crosstab.rows" :key="row.value">
              <th scope="row">{{ row.label }}</th>
              <td v-for="cell in row.cells" :key="cell.column" class="num mono">{{ cell.count }}<span class="muted share">{{ formatPercent(cell.rowPercent) }}</span></td>
              <td class="num mono">{{ row.total }}</td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-else-if="compare" class="table-wrap" tabindex="0" role="region" :aria-label="`${entry.label}的各组均值，可横向滚动`">
        <table>
          <thead>
            <tr>
              <th scope="col">{{ compare.groupLabel }}</th>
              <th scope="col" class="num">n</th>
              <th scope="col" class="num">均值</th>
              <th scope="col" class="num">标准差</th>
              <th scope="col" class="num">95% CI</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="group in compare.groups" :key="group.value">
              <th scope="row">{{ group.label }}</th>
              <td class="num mono">{{ group.n }}</td>
              <td class="num mono">{{ formatDecimal(group.mean) }}</td>
              <td class="num mono">{{ formatDecimal(group.sd) }}</td>
              <td class="num mono nowrap">{{ group.ciLow === null ? '—' : `[${formatDecimal(group.ciLow)}, ${formatDecimal(group.ciHigh)}]` }}</td>
            </tr>
          </tbody>
        </table>
      </div>

      <ul v-else-if="correlation" class="pairs">
        <li v-for="pair in correlation.pairs" :key="pair.id">
          {{ labelOf(pair.a) }} — {{ labelOf(pair.b) }}：<span class="mono">r = {{ formatDecimal(pair.r) }}，n = {{ pair.n }}<template v-if="typeof pair.pAdjusted === 'number'">，Holm 校正后 p = {{ formatPValue(pair.pAdjusted) }}</template></span>
          <span v-if="pair.partWhole" class="muted">（包含关系，不检验）</span>
          <span v-else-if="pair.note" class="muted">（{{ pair.note }}）</span>
        </li>
      </ul>
    </template>
    <p v-if="unstable" class="unstable">结论体检：在{{ scenarios.join('、') }}后有变化，引用这项结果时要说明。</p>
  </article>
</template>

<style scoped>
.planned {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  font-size: var(--text-sm);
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

.badge {
  padding: 0 var(--space-2);
  border-radius: var(--radius-pill);
  font-size: var(--text-xs);
  line-height: 1.7;
}

.badge[data-tone='pre'] {
  background: var(--success-tint);
  color: var(--success);
}

.badge[data-tone='late'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.origin,
.summary,
.error,
.unstable {
  margin: 0;
}

.origin,
.muted {
  color: var(--ink-muted);
}

.error,
.unstable {
  color: var(--warning);
}

.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.table-wrap {
  overflow-x: auto;
}

table {
  min-width: 100%;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-1) var(--space-3);
  border-bottom: 1px solid var(--line);
  text-align: left;
  white-space: nowrap;
}

thead th {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

.num {
  text-align: right;
}

/* 行内占比跟在份数后面，字号小一级。 */
.share {
  margin-left: var(--space-1);
  font-size: var(--text-xs);
}

.pairs {
  margin: 0;
  padding-left: 1.2em;
}

@media (max-width: 640px) {
  .planned {
    padding: var(--space-4);
  }
}
</style>
