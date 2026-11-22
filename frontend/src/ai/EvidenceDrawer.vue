<script setup lang="ts">
import { computed } from 'vue'
import type { CompareResult, CorrelationResult, CrosstabResult, SummaryResult } from '@/api/analysis'
import type { InsightClaim, RobustnessDigest } from '@/api/ai'
import BarList from '@/analysis/BarList.vue'
import ResultBody from '@/analysis/ResultBody.vue'
import { compareVerdict, contrastText, dfText, effectText, methodLabel, statisticLabel } from '@/analysis/compare'
import { METHOD_LABELS as CORRELATION_METHODS, pairSentence, pairStats } from '@/analysis/correlation'
import { chiSquareVerdict, crosstabGrid, isSmallSample } from '@/analysis/crosstab'
import { formatCount, formatDecimal, formatPercent, formatPValue } from '@/analysis/format'
import { VERDICT_LABELS, verdictTone } from '@/analysis/robustness'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import AiMark from './AiMark.vue'
import { resolveEvidence } from './evidence'

/**
 * 结论溯源抽屉（AI-25）：一条结论引用了哪些统计结果、具体是什么数字。
 * 数字全部来自页面已经拿到的分题统计、交叉表和组间比较，不另外请求，也不经过模型。
 */
const props = defineProps<{
  claim: InsightClaim | null
  /** 用户点的是哪一条依据，打开时焦点落在它的“定位”按钮上。 */
  focusId: string | null
  results: SummaryResult[]
  crosstab: CrosstabResult | null
  /** 组间比较区当前显示的结果（ANA-06）。 */
  comparison?: CompareResult | null
  /** 相关分析区当前显示的矩阵（ANA-13）。 */
  correlation?: CorrelationResult | null
  /** 解读所基于的答卷数，和页面上的样本量对照。 */
  n: number
  /** 证据编号 → 结论体检摘要（ANA-19）。 */
  robustness?: Record<string, RobustnessDigest>
}>()
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ locate: [anchor: string] }>()

const items = computed(() =>
  (props.claim?.evidence ?? []).map((id) => resolveEvidence(id, props.results, props.crosstab, props.comparison ?? null, props.correlation ?? null)),
)

const kindLabels = { question: '分题统计', 'matrix-row': '矩阵题的一行', crosstab: '交叉分析', compare: '组间比较', correlation: '相关分析', missing: '找不到' } as const

function variableLabel(correlation: CorrelationResult, code: string): string {
  return correlation.variables.find((variable) => variable.code === code)?.label ?? code
}

function grid(table: CrosstabResult) {
  return crosstabGrid(table)
}
</script>

<template>
  <UiDrawer v-model="open" title="结论依据" width="38rem">
    <template v-if="claim">
      <figure class="claim">
        <blockquote>{{ claim.text }}</blockquote>
        <figcaption class="sans">
          <AiMark>AI 解读</AiMark>
          <span>结论里的数字已和下面的统计结果逐一核对。</span>
        </figcaption>
      </figure>
      <p class="scope sans">
        下面是这条结论引用的 <span class="mono">{{ items.length }}</span> 项统计结果，解读基于
        <span class="mono">{{ formatCount(n) }}</span> 份答卷。
      </p>

      <ol class="items">
        <li v-for="(item, index) in items" :key="`${index}:${item.id}`" class="item raised" :data-kind="item.kind">
          <header>
            <span class="kicker">{{ kindLabels[item.kind] }}</span>
            <span class="mono id">{{ item.id }}</span>
          </header>

          <template v-if="item.kind === 'question'">
            <h3>{{ item.result.title }}</h3>
            <dl class="facts sans">
              <div><dt>变量</dt><dd class="mono">{{ item.result.code }}</dd></div>
              <div><dt>作答</dt><dd class="mono">{{ formatCount(item.result.answered) }}</dd></div>
              <div><dt>跳过</dt><dd class="mono">{{ formatCount(item.result.skipped) }}</dd></div>
              <div><dt>总数</dt><dd class="mono">{{ formatCount(item.result.total) }}</dd></div>
            </dl>
            <ResultBody :result="item.result" />
          </template>

          <template v-else-if="item.kind === 'matrix-row'">
            <h3>{{ item.question.title }}<span class="row-label"> · {{ item.row.label }}</span></h3>
            <dl class="facts sans">
              <div><dt>变量</dt><dd class="mono">{{ item.question.code }}</dd></div>
              <div><dt>这一行作答</dt><dd class="mono">{{ formatCount(item.row.answered) }}</dd></div>
              <div v-if="item.row.numeric"><dt>均值</dt><dd class="mono">{{ formatDecimal(item.row.numeric.mean) }}</dd></div>
              <div v-if="item.row.numeric"><dt>标准差</dt><dd class="mono">{{ formatDecimal(item.row.numeric.sd) }}</dd></div>
            </dl>
            <BarList :options="item.row.options" />
          </template>

          <template v-else-if="item.kind === 'crosstab'">
            <h3>
              <span class="mono">{{ item.table.rowCode }}</span> × <span class="mono">{{ item.table.columnCode }}</span>
            </h3>
            <dl class="facts sans">
              <div><dt>样本量</dt><dd class="mono">{{ formatCount(item.table.n) }}</dd></div>
              <div><dt>χ²</dt><dd class="mono">{{ formatDecimal(item.table.chiSquare, 3) }}</dd></div>
              <div><dt>自由度</dt><dd class="mono">{{ item.table.df ?? '—' }}</dd></div>
              <div><dt>p 值</dt><dd class="mono">{{ formatPValue(item.table.pValue) }}</dd></div>
            </dl>
            <div class="scroll" tabindex="0" role="region" aria-label="交叉表，可横向滚动">
              <table class="sans">
                <thead>
                  <tr>
                    <th scope="col" class="stub">{{ item.table.rowCode }} \ {{ item.table.columnCode }}</th>
                    <th v-for="header in item.table.columns" :key="header.value" scope="col">{{ header.label }}</th>
                    <th scope="col">合计</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="line in grid(item.table).rows" :key="line.value">
                    <th scope="row" class="stub">{{ line.label }}</th>
                    <td v-for="cell in line.cells" :key="cell.column" class="mono">
                      {{ formatCount(cell.count) }}
                      <small>{{ formatPercent(cell.rowPercent) }}</small>
                    </td>
                    <td class="mono">{{ formatCount(line.total) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <p class="verdict sans">{{ chiSquareVerdict(item.table) }}</p>
            <p v-if="item.table.lowExpected" class="warning sans" role="note">期望频数过小，结果可能不可靠。</p>
            <p v-if="isSmallSample(item.table.n)" class="warning sans" role="note">
              样本量偏小（n = <span class="mono">{{ item.table.n }}</span>，少于 30）。
            </p>
          </template>

          <template v-else-if="item.kind === 'compare'">
            <h3>{{ item.comparison.outcomeLabel }}<span class="row-label"> · 按{{ item.comparison.groupLabel }}分组</span></h3>
            <dl class="facts sans">
              <div><dt>方法</dt><dd>{{ methodLabel(item.comparison.method) }}</dd></div>
              <div><dt>{{ statisticLabel(item.comparison.method) }}</dt><dd class="mono">{{ formatDecimal(item.comparison.statistic, 3) }}</dd></div>
              <div><dt>自由度</dt><dd class="mono">{{ dfText(item.comparison) }}</dd></div>
              <div><dt>p 值</dt><dd class="mono">{{ formatPValue(item.comparison.pValue) }}</dd></div>
            </dl>
            <div class="scroll" tabindex="0" role="region" aria-label="各组均值表，可横向滚动">
              <table class="sans">
                <thead>
                  <tr>
                    <th scope="col" class="stub">{{ item.comparison.groupLabel }}</th>
                    <th scope="col">n</th>
                    <th scope="col">均值</th>
                    <th scope="col">标准差</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="group in item.comparison.groups" :key="group.value">
                    <th scope="row" class="stub">{{ group.label }}</th>
                    <td class="mono">{{ formatCount(group.n) }}</td>
                    <td class="mono">{{ formatDecimal(group.mean) }}</td>
                    <td class="mono">{{ formatDecimal(group.sd) }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
            <p v-if="item.comparison.effect" class="verdict sans">效应量 <span class="mono">{{ effectText(item.comparison.effect) }}</span></p>
            <p v-if="item.comparison.contrast" class="verdict sans">均值差 <span class="mono">{{ contrastText(item.comparison.contrast) }}</span></p>
            <p class="verdict sans">{{ compareVerdict(item.comparison) }}</p>
            <p v-if="item.comparison.lowN" class="warning sans" role="note">有组少于 10 份答卷，结果可能随新答卷明显变化。</p>
          </template>

          <template v-else-if="item.kind === 'correlation'">
            <h3>{{ variableLabel(item.correlation, item.pair.a) }}<span class="row-label"> 与 {{ variableLabel(item.correlation, item.pair.b) }}</span></h3>
            <dl class="facts sans">
              <div><dt>方法</dt><dd>{{ CORRELATION_METHODS[item.correlation.method] }}</dd></div>
              <div><dt>r</dt><dd class="mono">{{ item.pair.r === null ? '—' : formatDecimal(item.pair.r, 3) }}</dd></div>
              <div><dt>同时作答</dt><dd class="mono">{{ formatCount(item.pair.n) }}</dd></div>
            </dl>
            <p class="verdict sans">{{ pairSentence(item.pair, (code) => variableLabel(item.correlation, code)) }}</p>
            <p v-for="line in pairStats(item.pair)" :key="line" class="verdict sans mono">{{ line }}</p>
            <p class="warning sans" role="note">相关只说明两者一起变化，不能说明谁影响了谁。</p>
          </template>

          <p v-else class="missing sans">当前页面上找不到这项统计结果。可能是交叉分析、组间比较或相关分析换了题，重新生成解读后再看。</p>

          <div v-if="robustness?.[item.id]" class="robustness sans">
            <p class="robustness-head">
              <span>结论体检</span>
              <span class="tag" :data-tone="verdictTone(robustness[item.id]!.overall)">{{ VERDICT_LABELS[robustness[item.id]!.overall] }}</span>
            </p>
            <ul v-if="robustness[item.id]!.scenarios.length">
              <li v-for="scenario in robustness[item.id]!.scenarios" :key="scenario.label">
                <span>{{ scenario.label }}</span>
                <span class="tag" :data-tone="verdictTone(scenario.verdict)">{{ VERDICT_LABELS[scenario.verdict] }}</span>
              </li>
            </ul>
            <p v-else class="muted-note">没有可排除的答卷，无法体检。</p>
          </div>

          <div v-if="item.kind !== 'missing'" class="locate">
            <button
              type="button"
              class="button button--ghost"
              :data-autofocus="item.id === focusId ? '' : undefined"
              @click="emit('locate', item.anchor)"
            >
              在页面上查看
            </button>
          </div>
        </li>
      </ol>
    </template>
  </UiDrawer>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.claim {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding-left: var(--space-4);
  border-left: 2px solid var(--line);
}

blockquote {
  margin: 0;
  font-family: var(--font-serif);
  font-size: var(--text-body);
  line-height: 1.75;
  overflow-wrap: anywhere;
}

figcaption,
.scope {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.scope {
  display: block;
}

.items {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 0;
  margin: 0;
  list-style: none;
}

/* 浮起层：抽屉里的每项依据是一张卡。抽屉本身是浮层，卡片不再加更大的阴影。 */
.item {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-4);
  animation: item-in var(--dur) var(--ease-out) backwards;
}

@keyframes item-in {
  from {
    opacity: 0;
    transform: translateY(var(--space-1));
  }
}

.item[data-kind='missing'] {
  background: var(--warning-tint);
  border-color: var(--warning);
  box-shadow: none;
}

.item header {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
}

.id {
  font-size: var(--text-xs);
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

h3 {
  font-family: var(--font-serif);
  font-size: var(--text-body);
  font-weight: 500;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.row-label {
  color: var(--ink-muted);
}

.facts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(6rem, 1fr));
  gap: var(--space-2) var(--space-3);
  margin: 0;
  padding: var(--space-3) 0;
  border-top: 1px solid var(--line-soft);
  border-bottom: 1px solid var(--line-soft);
}

dt {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

dd {
  margin: 0;
  font-size: var(--text-h3);
  font-weight: 700;
  line-height: 1.3;
  overflow-wrap: anywhere;
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-1) var(--space-2);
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

.verdict {
  font-size: var(--text-label);
}

.warning {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--warning-tint);
  color: var(--warning);
  font-size: var(--text-label);
}

.missing {
  font-size: var(--text-label);
  color: var(--warning);
}

/* ANA-19 体检：换条件后这项结果的判定。 */
.robustness {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line-soft);
  font-size: var(--text-label);
}

.robustness-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  font-weight: 600;
}

.robustness ul {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: 0;
  margin: 0;
  list-style: none;
}

.robustness li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1) var(--space-2);
}

.muted-note {
  color: var(--ink-muted);
}

/* 状态标签：胶囊形，淡色底配语义文字色，前面带圆点。 */
.tag {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  background: var(--secondary);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.tag::before {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  content: '';
}

.tag[data-tone='success'] {
  background: var(--success-tint);
  color: var(--success);
}

.tag[data-tone='warning'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.tag[data-tone='danger'] {
  background: var(--danger-tint);
  color: var(--danger);
}

.locate {
  display: flex;
  justify-content: flex-end;
}

.locate .button {
  height: 34px;
  font-size: var(--text-label);
}
</style>
