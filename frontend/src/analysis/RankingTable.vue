<script setup lang="ts">
import type { RankingStat } from '@/api/analysis'
import { formatDecimal, formatPercent } from './format'

/** QT-18 排序题的统计：按平均名次从前到后，写出排第 1 的份数和各名次的份数。 */
defineProps<{ ranking: RankingStat[]; answered: number }>()
</script>

<template>
  <div class="wrap" tabindex="0" role="region" aria-label="排序题的统计，可横向滚动">
    <table class="sans">
      <thead>
        <tr>
          <th scope="col">选项</th>
          <th scope="col" class="num">平均名次</th>
          <th scope="col" class="num">排第 1</th>
          <th v-for="(_, index) in ranking[0]?.positions ?? []" :key="index" scope="col" class="num">第 {{ index + 1 }} 名</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="entry in ranking" :key="entry.value">
          <th scope="row">{{ entry.label }}</th>
          <td class="num mono">{{ formatDecimal(entry.meanRank) }}</td>
          <td class="num mono">{{ entry.first }}<span class="muted">（{{ formatPercent(entry.firstPercent) }}）</span></td>
          <td v-for="(count, index) in entry.positions" :key="index" class="num mono">{{ count }}</td>
        </tr>
      </tbody>
    </table>
    <p class="note sans">平均名次越小越靠前，只算排了这一项的 {{ answered }} 份中实际排到它的答卷。</p>
  </div>
</template>

<style scoped>
.wrap {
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

.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.muted,
.note {
  color: var(--ink-muted);
}

.note {
  margin: var(--space-2) 0 0;
  font-size: var(--text-xs);
}
</style>
