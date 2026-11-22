<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import { getCompareVariables, getCrosstab, type AnalysisScope, type CompareGroupVariable, type CrosstabResult, type SummaryResult } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import StatusBlock from './StatusBlock.vue'
import { groupOptionLabel } from './compare'
import { chiSquareVerdict, CROSSTAB_TYPES, crosstabGrid, isSmallSample } from './crosstab'
import { formatCount, formatDecimal, formatPercent, formatPValue } from './format'

const props = defineProps<{ surveyId: string; results: SummaryResult[]; scope: AnalysisScope }>()
const emit = defineEmits<{
  selection: [value: { row: string; column: string } | null]
  /** 当前显示的交叉表，解读依据抽屉用它显示交叉分析的数字。 */
  table: [value: CrosstabResult | null]
}>()

const row = ref('')
const column = ref('')
const loading = ref(false)
const failure = ref('')
const result = shallowRef<CrosstabResult | null>(null)
let latest = 0

/** 随机分组和隐藏字段不是题目，分题统计里没有，从组间比较的变量列表里取。 */
const extraVariables = shallowRef<CompareGroupVariable[]>([])

const candidates = computed(() => [
  ...props.results.filter((entry) => CROSSTAB_TYPES.has(entry.type) && entry.code).map((entry) => ({ key: entry.id, code: entry.code, text: `${entry.code} · ${entry.title}` })),
  ...extraVariables.value.map((entry) => ({ key: `${entry.kind}:${entry.code}`, code: entry.code, text: groupOptionLabel(entry) })),
])
const grid = computed(() => (result.value ? crosstabGrid(result.value) : null))

function shade(percent: number | null) {
  return percent ? { background: `color-mix(in srgb, var(--clay) ${Math.round(percent * 0.35)}%, transparent)` } : undefined
}

async function run() {
  const ticket = ++latest
  if (!row.value || !column.value) {
    result.value = null
    failure.value = ''
    loading.value = false
    return
  }
  loading.value = true
  failure.value = ''
  try {
    const data = await getCrosstab(props.surveyId, { row: row.value, column: column.value, ...props.scope })
    if (ticket === latest) result.value = data
  } catch (cause) {
    if (ticket === latest) {
      result.value = null
      failure.value = (cause as ApiError).message
    }
  } finally {
    if (ticket === latest) loading.value = false
  }
}

watch(candidates, (list) => {
  const codes = new Set(list.map((entry) => entry.code))
  if (!codes.has(row.value)) row.value = ''
  if (!codes.has(column.value)) column.value = ''
})

watch([row, column, () => props.scope], run)

watch(result, (value) => emit('table', value), { immediate: true })

async function loadVariables() {
  try {
    const variables = await getCompareVariables(props.surveyId, props.scope.versionId)
    extraVariables.value = variables.groups.filter((entry) => entry.kind !== 'item')
  } catch {
    // 拿不到时只能选题目，交叉分析照常可用。
  }
}

watch(
  () => props.scope.versionId,
  () => void loadVariables(),
)

onMounted(() => void loadVariables())

watch([row, column], ([nextRow, nextColumn]) => emit('selection', nextRow && nextColumn ? { row: nextRow, column: nextColumn } : null), { immediate: true })
</script>

<template>
  <section id="crosstab-panel" class="panel section" tabindex="-1" aria-labelledby="crosstab-title">
    <header>
      <h2 id="crosstab-title">交叉分析</h2>
      <p class="sans">选两道题，看一道题的回答在另一道题的各选项之间如何分布。</p>
    </header>

    <div class="pickers sans">
      <label>
        <span>行变量</span>
        <select v-model="row">
          <option value="">请选择</option>
          <option v-for="entry in candidates" :key="entry.key" :value="entry.code" :disabled="entry.code === column">{{ entry.text }}</option>
        </select>
      </label>
      <label>
        <span>列变量</span>
        <select v-model="column">
          <option value="">请选择</option>
          <option v-for="entry in candidates" :key="entry.key" :value="entry.code" :disabled="entry.code === row">{{ entry.text }}</option>
        </select>
      </label>
    </div>

    <StatusBlock v-if="candidates.length < 2" kind="empty" message="至少需要两个分类变量（选择、量表类的题，随机分组或隐藏字段）才能做交叉分析。" />
    <StatusBlock v-else-if="!row || !column" kind="empty" message="选好行变量和列变量后，这里显示交叉表和卡方检验。" />
    <StatusBlock v-else-if="loading && !result" kind="loading" ripple />
    <StatusBlock v-else-if="failure" kind="error" :message="failure" @retry="run" />
    <StatusBlock v-else-if="result && result.n === 0" kind="empty" message="当前范围内没有同时回答这两道题的答卷。" />

    <div v-else-if="result && grid" :aria-busy="loading" class="result raised">
      <div class="scroll" tabindex="0" role="region" aria-label="交叉表，可横向滚动">
        <table class="sans">
          <thead>
            <tr>
              <th scope="col" class="stub">{{ result.rowCode }} \ {{ result.columnCode }}</th>
              <th v-for="header in result.columns" :key="header.value" scope="col">{{ header.label }}</th>
              <th scope="col">合计</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="line in grid.rows" :key="line.value">
              <th scope="row" class="stub">{{ line.label }}</th>
              <td v-for="cell in line.cells" :key="cell.column" class="mono" :style="shade(cell.rowPercent)">
                {{ formatCount(cell.count) }}
                <small>{{ formatPercent(cell.rowPercent) }}</small>
              </td>
              <td class="mono">{{ formatCount(line.total) }}</td>
            </tr>
          </tbody>
          <tfoot>
            <tr>
              <th scope="row" class="stub">合计</th>
              <td v-for="(count, index) in grid.columnTotals" :key="index" class="mono">{{ formatCount(count) }}</td>
              <td class="mono">{{ formatCount(grid.total) }}</td>
            </tr>
          </tfoot>
        </table>
      </div>
      <p class="caption sans">每格上方是份数，下方是行百分比。</p>

      <div class="test sans">
        <h3>卡方检验</h3>
        <dl>
          <div><dt>样本量</dt><dd class="mono">{{ formatCount(result.n) }}</dd></div>
          <div><dt>χ²</dt><dd class="mono">{{ formatDecimal(result.chiSquare, 3) }}</dd></div>
          <div><dt>自由度</dt><dd class="mono">{{ result.df ?? '—' }}</dd></div>
          <div><dt>p 值</dt><dd class="mono">{{ formatPValue(result.pValue) }}</dd></div>
        </dl>
        <p class="verdict">{{ chiSquareVerdict(result) }}</p>
        <p v-if="result.lowExpected" class="warning" role="note">期望频数过小，结果可能不可靠。</p>
        <p v-if="isSmallSample(result.n)" class="warning" role="note">样本量偏小（n = <span class="mono">{{ result.n }}</span>，少于 30），结果可能随新答卷明显变化。</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
  scroll-margin-top: calc(var(--topbar-height) + var(--space-4));
  transition: box-shadow var(--dur) var(--ease-out), border-color var(--dur) var(--ease-out);
}

/* 从解读依据跳过来时抬起一会儿。类名由 InsightPanel 加上和去掉。 */
.panel.is-located {
  border-color: var(--clay);
  box-shadow: var(--elev-3);
}

h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

header p {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.pickers {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 16rem), 1fr));
  gap: var(--space-3);
}

label {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

select {
  width: 100%;
  transition: border-color var(--dur-fast) var(--ease-out);
  height: 40px;
  padding: 0 var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-size: var(--text-sm);
}

/* 浮起层：交叉表和检验结果是放在分区里的一张卡。 */
.result {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  transition: opacity var(--dur) var(--ease-out);
}

.result[aria-busy='true'] {
  opacity: 0.6;
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 30rem;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--line);
  font-weight: 500;
  text-align: right;
  white-space: nowrap;
}

thead th {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.stub {
  white-space: normal;
  text-align: left;
  overflow-wrap: anywhere;
}

small {
  display: block;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.caption {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.test {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding-top: var(--space-4);
  border-top: 1px solid var(--line);
  font-size: var(--text-sm);
}

h3 {
  font-size: var(--text-sm);
  font-weight: 600;
}

dl {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(6rem, 1fr));
  gap: var(--space-3);
  margin: 0;
}

dt {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

dd {
  margin: 0;
  font-size: var(--text-h3);
  font-weight: 700;
}

.warning {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--warning-tint);
  color: var(--warning);
  font-size: var(--text-label);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }

  .result {
    padding: var(--space-3);
  }
}
</style>
