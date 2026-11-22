<script setup lang="ts">
import { computed } from 'vue'
import type { MatrixRowStat } from '@/api/analysis'
import { matrixColumns } from './charts'
import { formatCount, formatDecimal, formatPercent } from './format'

const props = defineProps<{ rows: MatrixRowStat[] }>()

const columns = computed(() => matrixColumns(props.rows))
const showMean = computed(() => props.rows.some((row) => row.numeric))

function cell(row: MatrixRowStat, value: string) {
  return row.options.find((option) => option.value === value)
}

function shade(percent: number | null | undefined) {
  return percent ? { background: `color-mix(in srgb, var(--clay) ${Math.round(percent * 0.35)}%, transparent)` } : undefined
}
</script>

<template>
  <div class="scroll" tabindex="0" role="region" aria-label="矩阵题各行统计，可横向滚动">
    <table class="sans">
      <thead>
        <tr>
          <th scope="col" class="head-row">行</th>
          <th scope="col">作答</th>
          <th v-for="column in columns" :key="column.value" scope="col">{{ column.label }}</th>
          <th v-if="showMean" scope="col">均值</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.id">
          <th scope="row">{{ row.label }}</th>
          <td class="mono">{{ formatCount(row.answered) }}</td>
          <td v-for="column in columns" :key="column.value" class="mono" :style="shade(cell(row, column.value)?.percent)">
            {{ formatCount(cell(row, column.value)?.count ?? 0) }}
            <small>{{ formatPercent(cell(row, column.value)?.percent) }}</small>
          </td>
          <td v-if="showMean" class="mono">{{ formatDecimal(row.numeric?.mean) }}</td>
        </tr>
      </tbody>
    </table>
  </div>
  <p class="note sans">每格上方是份数，下方是该行内的占比。</p>
</template>

<style scoped>
.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 34rem;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--line);
  font-weight: 500;
  text-align: right;
}

thead th {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

tbody th,
.head-row {
  max-width: 14rem;
  text-align: left;
  overflow-wrap: anywhere;
}

small {
  display: block;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.note {
  margin-top: var(--space-2);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}
</style>
