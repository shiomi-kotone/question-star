<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import {
  getCompareVariables,
  getCorrelation,
  type AnalysisScope,
  type CompareOutcomeVariable,
  type CorrelationPair,
  type CorrelationRequest,
  type CorrelationResult,
} from '@/api/analysis'
import type { ApiError } from '@/api/http'
import StatusBlock from './StatusBlock.vue'
import { groupOutcomes, outcomeOptionLabel } from './compare'
import { cellText, cellTone, findPair, isSignificant, METHOD_LABELS, pairSentence, pairStats } from './correlation'

/**
 * 相关分析（ANA-13）：几个数值结果两两之间的相关矩阵。系数和检验由统计引擎算，不经过 AI。
 * 颜色只分四档强度、正负两种色相，格子里始终写数字；点一格看 n、p、校正后 p 和区间。
 */
const props = defineProps<{ surveyId: string; scope: AnalysisScope }>()
/** 算出矩阵后把这组变量和结果交给结论体检和 AI 解读（ANA-19、AI-16）；算不出时为 null。 */
const emit = defineEmits<{ selection: [selection: CorrelationRequest | null]; result: [result: CorrelationResult | null] }>()

const MAX = 12
const DEFAULT_PICK = 5
const outcomes = shallowRef<CompareOutcomeVariable[]>([])
const variablesFailed = ref('')
const chosen = ref<string[]>([])
const method = ref<'auto' | 'pearson' | 'spearman'>('auto')
const result = shallowRef<CorrelationResult | null>(null)
const loading = ref(false)
const failure = ref('')
const selected = shallowRef<CorrelationPair | null>(null)
let latest = 0

const groups = computed(() => groupOutcomes(outcomes.value))
const labelOf = (code: string) => result.value?.variables.find((variable) => variable.code === code)?.label ?? code
/** 表头：题目写变量名（短），题干放在悬停提示里；计算变量和量表分写名称。 */
const short = (code: string) => {
  const variable = result.value?.variables.find((entry) => entry.code === code)
  const label = variable && (variable.kind === 'item' || variable.kind === 'matrix_row') ? code : labelOf(code)
  return label.length > 10 ? `${label.slice(0, 9)}…` : label
}

async function loadVariables() {
  variablesFailed.value = ''
  try {
    const data = await getCompareVariables(props.surveyId, props.scope.versionId)
    outcomes.value = data.outcomes
    const keep = chosen.value.filter((code) => data.outcomes.some((entry) => entry.id === code))
    chosen.value = keep.length >= 2 ? keep : data.outcomes.slice(0, DEFAULT_PICK).map((entry) => entry.id)
  } catch (cause) {
    variablesFailed.value = (cause as ApiError).message
  }
}

function toggle(code: string, checked: boolean) {
  if (checked && chosen.value.length >= MAX) return
  chosen.value = checked ? [...chosen.value, code] : chosen.value.filter((entry) => entry !== code)
}

async function run() {
  if (chosen.value.length < 2) {
    result.value = null
    return
  }
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  try {
    const request: CorrelationRequest = { variables: [...chosen.value], method: method.value }
    const data = await getCorrelation(props.surveyId, { ...request, ...props.scope })
    if (ticket !== latest) return
    result.value = data
    emit('selection', request)
    emit('result', data)
    selected.value = data.pairs.find((pair) => pair.partWhole === null && pair.r !== null) ?? data.pairs[0] ?? null
  } catch (cause) {
    if (ticket === latest) {
      failure.value = (cause as ApiError).message
      emit('selection', null)
      emit('result', null)
    }
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function select(a: string, b: string) {
  if (!result.value || a === b) return
  selected.value = findPair(result.value, a, b) ?? null
}

function isSelected(a: string, b: string) {
  const pair = selected.value
  return !!pair && ((pair.a === a && pair.b === b) || (pair.a === b && pair.b === a))
}

watch(() => props.scope.versionId, () => void loadVariables())
watch(() => props.scope, () => {
  if (result.value) void run()
})
onMounted(() => void loadVariables())
</script>

<template>
  <section id="correlation-panel" class="panel section" tabindex="-1" aria-labelledby="correlation-title">
    <header>
      <h2 id="correlation-title">相关分析</h2>
      <p class="sans">看几个数值结果两两之间是不是一起变化。有等级题时用斯皮尔曼，都是连续数值时用皮尔逊；多对同时检验时 p 值做 Holm 校正。相关不等于因果。</p>
    </header>

    <StatusBlock v-if="variablesFailed" kind="error" :message="variablesFailed" @retry="loadVariables" />
    <StatusBlock v-else-if="outcomes.length < 2" kind="empty" message="相关分析至少要两个数值结果（量表、星级、NPS、数字题、带分值的选择题、计算变量或量表分数）。" />
    <template v-else>
      <div class="pickers sans">
        <fieldset class="variables">
          <legend>变量（{{ chosen.length }} / {{ MAX }}）</legend>
          <div v-for="part in groups" :key="part.kind" class="variable-group">
            <span class="group-label">{{ part.label }}</span>
            <label v-for="entry in part.entries" :key="entry.id" class="chip" :class="{ on: chosen.includes(entry.id) }">
              <input type="checkbox" :checked="chosen.includes(entry.id)" :disabled="!chosen.includes(entry.id) && chosen.length >= MAX"
                     @change="toggle(entry.id, ($event.target as HTMLInputElement).checked)" />
              {{ outcomeOptionLabel(entry) }}
            </label>
          </div>
        </fieldset>
        <div class="run">
          <label>
            <span>方法</span>
            <select v-model="method">
              <option value="auto">自动选择</option>
              <option value="spearman">斯皮尔曼（等级）</option>
              <option value="pearson">皮尔逊（线性）</option>
            </select>
          </label>
          <button type="button" class="button button--ink" :disabled="chosen.length < 2 || loading" @click="run">{{ loading ? '计算中' : '计算相关' }}</button>
        </div>
      </div>

      <StatusBlock v-if="failure" kind="error" :message="failure" @retry="run" />
      <StatusBlock v-else-if="!result" kind="empty" message="选两个以上的变量，点“计算相关”。" />
      <div v-else class="result raised" :aria-busy="loading">
        <p class="method sans">{{ METHOD_LABELS[result.method] }} · 共 {{ result.n }} 份答卷，每一对只用两者都有值的答卷</p>
        <div class="matrix-wrap">
          <table class="matrix sans">
            <caption class="sr-only">相关系数矩阵，点格子看详细结果</caption>
            <thead>
              <tr>
                <th scope="col" />
                <th v-for="variable in result.variables" :key="variable.code" scope="col" :title="variable.label">{{ short(variable.code) }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(row, rowIndex) in result.variables" :key="row.code">
                <th scope="row" :title="row.label">{{ short(row.code) }}</th>
                <td v-for="(column, columnIndex) in result.variables" :key="column.code">
                  <span v-if="rowIndex === columnIndex" class="self" aria-hidden="true">1</span>
                  <button
                    v-else
                    type="button"
                    class="cell mono"
                    :class="{ selected: isSelected(row.code, column.code), significant: isSignificant(findPair(result, row.code, column.code)), whole: findPair(result, row.code, column.code)?.partWhole }"
                    :data-sign="cellTone(findPair(result, row.code, column.code)).sign"
                    :data-level="cellTone(findPair(result, row.code, column.code)).level"
                    :aria-label="`${row.label} 和 ${column.label}：${cellText(findPair(result, row.code, column.code))}`"
                    @click="select(row.code, column.code)"
                  >
                    {{ cellText(findPair(result, row.code, column.code)) }}<span v-if="isSignificant(findPair(result, row.code, column.code))" aria-hidden="true">*</span>
                  </button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="legend sans">
          <span class="swatch" data-sign="positive" data-level="3" aria-hidden="true" />正相关
          <span class="swatch" data-sign="negative" data-level="3" aria-hidden="true" />负相关
          颜色越深越强；* 表示 Holm 校正后 p &lt; 0.05；虚线框是包含关系。
        </p>
        <div v-if="selected" class="detail sans" aria-live="polite">
          <p>{{ pairSentence(selected, labelOf) }}</p>
          <p v-if="pairStats(selected).length" class="stats mono">{{ pairStats(selected).join(' · ') }}</p>
        </div>
        <ul class="notes sans">
          <li v-for="note in result.notes" :key="note">{{ note }}</li>
        </ul>
      </div>
    </template>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
}

h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

header p {
  margin-top: var(--space-1);
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.pickers {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.variables {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}

legend {
  margin-bottom: var(--space-1);
  padding: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

.variable-group {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
}

.group-label {
  min-width: 4em;
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  max-width: 100%;
  padding: 2px var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  font-size: var(--text-label);
  cursor: pointer;
  overflow-wrap: anywhere;
}

.chip:hover {
  background: var(--secondary);
}

.chip.on {
  border-color: var(--ink);
}

.run {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-3);
}

.run label {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-size: var(--text-label);
  font-weight: 500;
}

.run select {
  min-height: 36px;
  padding: var(--space-1) 10px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-weight: 400;
}

.result {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-4);
}

.method,
.legend,
.notes {
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

/* 变量多时矩阵横向滚动，不撑破页面。 */
.matrix-wrap {
  max-width: 100%;
  overflow-x: auto;
}

.matrix {
  border-collapse: collapse;
  font-size: var(--text-sm);
}

.matrix th {
  max-width: 8em;
  padding: var(--space-1) var(--space-2);
  color: var(--ink-muted);
  font-weight: 500;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.matrix thead th {
  text-align: center;
}

.matrix th[scope='row'] {
  text-align: right;
}

.matrix td {
  padding: 2px;
  text-align: center;
}

.self {
  display: inline-block;
  min-width: 4.2em;
  color: var(--ink-muted);
}

.cell {
  min-width: 4.2em;
  padding: var(--space-1) var(--space-2);
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink);
  font-size: var(--text-sm);
  cursor: pointer;
}

/* 四档强度，正负两种色相；底色是强调色或信息色和透明的混合，不是渐变。 */
.cell[data-sign='positive'][data-level='1'],
.swatch[data-sign='positive'][data-level='1'] {
  background: color-mix(in srgb, var(--primary) 14%, transparent);
}

.cell[data-sign='positive'][data-level='2'] {
  background: color-mix(in srgb, var(--primary) 28%, transparent);
}

.cell[data-sign='positive'][data-level='3'],
.swatch[data-sign='positive'][data-level='3'] {
  background: color-mix(in srgb, var(--primary) 45%, transparent);
}

.cell[data-sign='negative'][data-level='1'] {
  background: color-mix(in srgb, var(--info) 14%, transparent);
}

.cell[data-sign='negative'][data-level='2'] {
  background: color-mix(in srgb, var(--info) 28%, transparent);
}

.cell[data-sign='negative'][data-level='3'],
.swatch[data-sign='negative'][data-level='3'] {
  background: color-mix(in srgb, var(--info) 45%, transparent);
}

.cell.whole {
  border: 1px dashed var(--ink-muted);
}

.cell.selected {
  border: 2px solid var(--ink);
}

.cell.significant {
  font-weight: 600;
}

.swatch {
  display: inline-block;
  width: 0.9em;
  height: 0.9em;
  margin: 0 var(--space-1) 0 var(--space-2);
  border-radius: 2px;
  vertical-align: -0.1em;
}

.detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line-soft);
  font-size: var(--text-sm);
}

.stats {
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.notes {
  margin: 0;
  padding-left: 1.2em;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}
</style>
