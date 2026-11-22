<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import {
  compareGroups,
  getCompareVariables,
  type AnalysisScope,
  type CompareRequest,
  type CompareResult,
  type CompareVariables,
} from '@/api/analysis'
import type { ApiError } from '@/api/http'
import StatusBlock from './StatusBlock.vue'
import {
  chartDescription,
  chartDomain,
  chartPosition,
  chartTicks,
  compareVerdict,
  contrastText,
  dfText,
  effectText,
  groupOptionLabel,
  groupOutcomes,
  methodLabel,
  outcomeOptionLabel,
  sortGroupVariables,
  statisticLabel,
  untestedReason,
} from './compare'
import { formatCount, formatDecimal, formatPValue } from './format'

/**
 * 组间比较（ANA-06、ANA-08）：按一个分组变量比较一个数值结果的各组均值。
 * 检验由统计引擎完成，不经过 AI。随机分组的比较才能作因果解释。
 */
const props = defineProps<{ surveyId: string; scope: AnalysisScope }>()
const emit = defineEmits<{
  selection: [value: CompareRequest | null]
  /** 当前显示的比较结果，解读依据抽屉用它显示数字。 */
  result: [value: CompareResult | null]
}>()

const variables = shallowRef<CompareVariables>({ groups: [], outcomes: [] })
const variablesFailed = ref('')
const group = ref('')
const outcome = ref('')
const loading = ref(false)
const failure = ref('')
const result = shallowRef<CompareResult | null>(null)
let latest = 0

const groupOptions = computed(() => sortGroupVariables(variables.value.groups))
const outcomeOptions = computed(() => groupOutcomes(variables.value.outcomes))
const ready = computed(() => variables.value.groups.length > 0 && variables.value.outcomes.length > 0)
const domain = computed(() => (result.value ? chartDomain(result.value.groups) : null))
const ticks = computed(() => (domain.value ? chartTicks(domain.value) : []))
const plotted = computed(() => {
  const range = domain.value
  if (!result.value || !range) return []
  return result.value.groups.map((entry) => ({
    ...entry,
    x: entry.mean === null ? null : chartPosition(entry.mean, range),
    low: entry.ciLow === null ? null : chartPosition(entry.ciLow, range),
    high: entry.ciHigh === null ? null : chartPosition(entry.ciHigh, range),
  }))
})

/** 图的每组一行。 */
const ROW_HEIGHT = 32
const AXIS_HEIGHT = 28

async function loadVariables() {
  variablesFailed.value = ''
  try {
    variables.value = await getCompareVariables(props.surveyId, props.scope.versionId)
  } catch (cause) {
    variablesFailed.value = (cause as ApiError).message
  }
}

async function run() {
  const ticket = ++latest
  if (!group.value || !outcome.value) {
    result.value = null
    failure.value = ''
    loading.value = false
    return
  }
  loading.value = true
  failure.value = ''
  try {
    const data = await compareGroups(props.surveyId, { group: group.value, outcome: outcome.value, ...props.scope })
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

watch(variables, (next) => {
  if (!next.groups.some((entry) => entry.code === group.value)) group.value = ''
  if (!next.outcomes.some((entry) => entry.id === outcome.value)) outcome.value = ''
})

watch(
  () => props.scope.versionId,
  () => void loadVariables(),
)

watch([group, outcome, () => props.scope], run)

watch(result, (value) => emit('result', value), { immediate: true })

watch([group, outcome], ([nextGroup, nextOutcome]) => emit('selection', nextGroup && nextOutcome ? { group: nextGroup, outcome: nextOutcome } : null), {
  immediate: true,
})

onMounted(() => void loadVariables())
</script>

<template>
  <section id="compare-panel" class="panel section" tabindex="-1" aria-labelledby="compare-title">
    <header>
      <h2 id="compare-title">组间比较</h2>
      <p class="sans">选一个分组变量和一个数值结果，比较各组的平均值。两组用 Welch t 检验，三组及以上用 Welch 方差分析，都不假设各组方差相等。</p>
    </header>

    <div class="pickers sans">
      <label>
        <span>分组变量</span>
        <select v-model="group">
          <option value="">请选择</option>
          <option v-for="entry in groupOptions" :key="entry.code" :value="entry.code" :disabled="entry.code === outcome">{{ groupOptionLabel(entry) }}</option>
        </select>
      </label>
      <label>
        <span>数值结果</span>
        <select v-model="outcome">
          <option value="">请选择</option>
          <optgroup v-for="part in outcomeOptions" :key="part.kind" :label="part.label">
            <option v-for="entry in part.entries" :key="entry.id" :value="entry.id" :disabled="entry.id === group">{{ outcomeOptionLabel(entry) }}</option>
          </optgroup>
        </select>
      </label>
    </div>

    <StatusBlock v-if="variablesFailed" kind="error" :message="variablesFailed" @retry="loadVariables" />
    <StatusBlock
      v-else-if="!ready"
      kind="empty"
      message="组间比较需要一个分组变量（随机分组、单选、下拉、是否题或隐藏字段）和一个数值结果（量表、星级、NPS、数字题、带分值的选择题、计算变量或量表分数）。"
    />
    <StatusBlock v-else-if="!group || !outcome" kind="empty" message="选好分组变量和数值结果后，这里显示各组均值和检验结果。" />
    <StatusBlock v-else-if="loading && !result" kind="loading" ripple />
    <StatusBlock v-else-if="failure" kind="error" :message="failure" @retry="run" />
    <StatusBlock v-else-if="result && result.n === 0 && result.groups.every((entry) => entry.n === 0)" kind="empty" message="当前范围内没有同时有分组和这项结果的答卷。" />

    <div v-else-if="result" :aria-busy="loading" class="result raised">
      <p v-if="result.randomized" class="badge sans">随机分组：各组由系统随机分配，组间差异可以归因于分组条件。</p>

      <div class="scroll" tabindex="0" role="region" aria-label="各组均值表，可横向滚动">
        <table class="sans">
          <thead>
            <tr>
              <th scope="col" class="stub">{{ result.groupLabel }}</th>
              <th scope="col">n</th>
              <th scope="col">均值</th>
              <th scope="col">标准差</th>
              <th scope="col">95% 置信区间</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="entry in result.groups" :key="entry.value" :data-tested="entry.tested">
              <th scope="row" class="stub">
                {{ entry.label }}
                <small v-if="!entry.tested">{{ untestedReason(entry) }}</small>
              </th>
              <td class="mono">{{ formatCount(entry.n) }}</td>
              <td class="mono">{{ formatDecimal(entry.mean) }}</td>
              <td class="mono">{{ formatDecimal(entry.sd) }}</td>
              <td class="mono">
                <template v-if="entry.ciLow !== null && entry.ciHigh !== null">[{{ formatDecimal(entry.ciLow) }}, {{ formatDecimal(entry.ciHigh) }}]</template>
                <template v-else>—</template>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <figure v-if="domain && plotted.some((entry) => entry.x !== null)" class="chart">
        <svg
          :viewBox="`0 0 100 ${plotted.length * ROW_HEIGHT + AXIS_HEIGHT}`"
          preserveAspectRatio="none"
          role="img"
          :aria-label="chartDescription(result)"
          :style="{ height: `${plotted.length * ROW_HEIGHT + AXIS_HEIGHT}px` }"
        >
          <line
            v-for="tick in ticks"
            :key="`grid-${tick.value}`"
            class="grid"
            :x1="tick.position"
            :x2="tick.position"
            y1="0"
            :y2="plotted.length * ROW_HEIGHT"
            vector-effect="non-scaling-stroke"
          />
          <g v-for="(entry, index) in plotted" :key="entry.value">
            <line
              v-if="entry.low !== null && entry.high !== null"
              class="whisker"
              :x1="entry.low"
              :x2="entry.high"
              :y1="index * ROW_HEIGHT + ROW_HEIGHT / 2"
              :y2="index * ROW_HEIGHT + ROW_HEIGHT / 2"
              vector-effect="non-scaling-stroke"
            />
          </g>
        </svg>
        <!-- 圆点和文字用 HTML 叠在图上，SVG 横向拉伸时不会被压扁。 -->
        <div class="overlay" aria-hidden="true">
          <template v-for="(entry, index) in plotted" :key="entry.value">
            <span class="row-label sans" :style="{ top: `${index * ROW_HEIGHT}px` }">{{ entry.label }}</span>
            <span
              v-if="entry.x !== null"
              class="dot"
              :data-tested="entry.tested"
              :style="{ left: `${entry.x}%`, top: `${index * ROW_HEIGHT + ROW_HEIGHT / 2}px` }"
            />
          </template>
          <span v-for="tick in ticks" :key="`tick-${tick.value}`" class="tick mono" :style="{ left: `${tick.position}%`, top: `${plotted.length * ROW_HEIGHT + 6}px` }">{{
            tick.label
          }}</span>
        </div>
        <figcaption class="caption sans">圆点是均值，横线是 95% 置信区间。</figcaption>
      </figure>

      <div class="test sans">
        <h3>{{ methodLabel(result.method) }}</h3>
        <dl v-if="result.method">
          <div><dt>参与检验</dt><dd class="mono">{{ formatCount(result.n) }}</dd></div>
          <div><dt>{{ statisticLabel(result.method) }}</dt><dd class="mono">{{ formatDecimal(result.statistic, 3) }}</dd></div>
          <div><dt>自由度</dt><dd class="mono">{{ dfText(result) }}</dd></div>
          <div><dt>p 值</dt><dd class="mono">{{ formatPValue(result.pValue) }}</dd></div>
        </dl>
        <p v-if="result.effect" class="line"><span class="term">效应量</span><span class="mono">{{ effectText(result.effect) }}</span></p>
        <p v-if="result.contrast" class="line"><span class="term">均值差</span><span class="mono">{{ contrastText(result.contrast) }}</span></p>
        <p class="verdict">{{ compareVerdict(result) }}</p>
        <!-- 哪些组太小、多少答卷没参与、为什么换了方法，都由后端写在 notes 里，lowN 也在其中说明。 -->
        <ul v-if="result.notes.length" class="notes">
          <li v-for="note in result.notes" :key="note">{{ note }}</li>
        </ul>
      </div>

      <div v-if="result.posthoc.length" class="posthoc sans">
        <h3>两两比较</h3>
        <div class="scroll" tabindex="0" role="region" aria-label="两两比较表，可横向滚动">
          <table>
            <thead>
              <tr>
                <th scope="col" class="stub">比较</th>
                <th scope="col">均值差</th>
                <th scope="col">t</th>
                <th scope="col">自由度</th>
                <th scope="col">校正后 p</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="pair in result.posthoc" :key="`${pair.from}:${pair.to}`" :data-significant="pair.significant">
                <th scope="row" class="stub">{{ pair.toLabel }} − {{ pair.fromLabel }}</th>
                <td class="mono">{{ formatDecimal(pair.difference) }}</td>
                <td class="mono">{{ formatDecimal(pair.t, 3) }}</td>
                <td class="mono">{{ formatDecimal(pair.df) }}</td>
                <td class="mono">{{ formatPValue(pair.pAdjusted) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="caption">每两组做一次 Welch t 检验，p 值经 Holm 校正，控制多次比较带来的假阳性。</p>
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

/* 浮起层：均值表、图和检验结果是放在分区里的一张卡。 */
.result {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-4) var(--space-5);
  transition: opacity var(--dur) var(--ease-out);
}

.result[aria-busy='true'] {
  opacity: 0.6;
}

.badge {
  align-self: flex-start;
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  background: var(--info-tint);
  color: var(--info);
  font-size: var(--text-xs);
  font-weight: 500;
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 28rem;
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

tbody tr {
  transition: background-color var(--dur-fast) var(--ease-out);
}

tbody tr:hover {
  background: var(--secondary);
}

tr[data-tested='false'] {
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
  font-weight: 400;
  color: var(--ink-muted);
}

.chart {
  position: relative;
  margin: 0;
  /* 左侧留出组名的位置。 */
  padding-left: 7rem;
}

.chart svg {
  display: block;
  width: 100%;
  overflow: visible;
}

.grid {
  stroke: var(--line-soft);
  stroke-width: 1;
}

.whisker {
  stroke: var(--chart-1);
  stroke-width: 2;
  stroke-linecap: round;
}

.overlay {
  position: absolute;
  inset: 0 0 auto 7rem;
  pointer-events: none;
}

.row-label {
  position: absolute;
  left: -7rem;
  display: flex;
  align-items: center;
  width: 6.5rem;
  height: 32px;
  overflow: hidden;
  font-size: var(--text-xs);
  color: var(--ink-muted);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.dot {
  position: absolute;
  width: 10px;
  height: 10px;
  border: 2px solid var(--surface-raised);
  border-radius: 50%;
  background: var(--chart-1);
  transform: translate(-50%, -50%);
}

.dot[data-tested='false'] {
  background: var(--ink-muted);
}

.tick {
  position: absolute;
  font-size: var(--text-xs);
  color: var(--ink-muted);
  transform: translateX(-50%);
}

.caption {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.chart .caption {
  margin-top: var(--space-2);
  margin-left: -7rem;
}

.test,
.posthoc {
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

.line {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
  align-items: baseline;
  overflow-wrap: anywhere;
}

.term {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

/* 等宽字体没有中文字形，组名回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.notes {
  padding-left: var(--space-5);
  margin: 0;
  font-size: var(--text-label);
  color: var(--ink-muted);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }

  .result {
    padding: var(--space-3);
  }

  .chart {
    padding-left: 4.5rem;
  }

  .overlay {
    left: 4.5rem;
  }

  .row-label {
    left: -4.5rem;
    width: 4rem;
  }

  .chart .caption {
    margin-left: -4.5rem;
  }
}
</style>
