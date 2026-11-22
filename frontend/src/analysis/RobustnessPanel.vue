<script setup lang="ts">
import { computed, nextTick, onMounted, ref, shallowRef, watch } from 'vue'
import {
  checkRobustness,
  getRobustnessChannels,
  type AnalysisScope,
  type CompareRequest,
  type CorrelationRequest,
  type RobustnessChannel,
  type RobustnessFinding,
  type RobustnessReport,
  type SummaryResult,
} from '@/api/analysis'
import type { ApiError } from '@/api/http'
import { evidenceAnchor } from '@/ai/evidence'
import RippleMark from '@/components/ui/RippleMark.vue'
import {
  baselineText,
  COMPOSITION_LABELS,
  compositionText,
  compositionTone,
  METRIC_LABELS,
  resultText,
  scenarioLabel,
  scenarioStrip,
  sortFindings,
  splitFindings,
  summarySentence,
  VERDICT_LABELS,
  verdictTone,
} from './robustness'

/**
 * 结论体检（ANA-19）：换几种条件把统计重算一遍，看每个结果稳不稳。由统计引擎完成，不经过 AI，
 * 模型不可用时照常可用。点一条结果，滚到页面上对应的统计卡片。
 */
const props = defineProps<{
  surveyId: string
  results: SummaryResult[]
  scope: AnalysisScope
  crosstab: { row: string; column: string } | null
  /** 组间比较区当前选中的比较（ANA-06）。 */
  comparison?: CompareRequest | null
  /** 相关分析区算过的那组变量（ANA-13）。 */
  correlation?: CorrelationRequest | null
}>()

/** 定位后目标卡片保持抬起的时间，和 AI 解读的定位一致。 */
const LOCATED_MS = 1600
const NO_CHANNEL = ''

const channels = ref<RobustnessChannel[]>([{ value: 'distribution', label: '投放链接' }])
const channel = ref(NO_CHANNEL)
const report = shallowRef<RobustnessReport | null>(null)
const loading = ref(false)
const failure = ref('')
let latest = 0
let locatedTimer: ReturnType<typeof setTimeout> | undefined

const groups = computed(() => (report.value ? splitFindings(report.value.findings) : { attention: [], stable: [] }))
const composition = computed(() => {
  const current = report.value
  if (!current) return []
  return sortFindings(current.composition ?? []).map((finding) => ({ finding, text: compositionText(current, finding) }))
})
const strip = computed(() => (report.value ? scenarioStrip(report.value) : []))
const sentence = computed(() => (report.value ? summarySentence(report.value) : ''))

async function run() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  report.value = null
  try {
    const data = await checkRobustness(props.surveyId, {
      versionId: props.scope.versionId,
      filter: props.scope.filter,
      crosstabs: props.crosstab ? [props.crosstab] : [],
      comparisons: props.comparison ? [props.comparison] : [],
      correlation: props.correlation ?? null,
      channel: channel.value || null,
    })
    if (ticket === latest) report.value = data
  } catch (cause) {
    if (ticket === latest) failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function label(id: string) {
  return report.value ? scenarioLabel(report.value, id) : id
}

/** 滚到对应的统计卡片，把焦点交给它，并让它抬起一会儿。 */
async function locate(finding: RobustnessFinding) {
  await nextTick()
  const target = document.getElementById(evidenceAnchor(finding.id, props.results))
  if (!target) return
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  target.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'start' })
  target.focus({ preventScroll: true })
  document.querySelectorAll('.is-located').forEach((element) => element.classList.remove('is-located'))
  target.classList.add('is-located')
  clearTimeout(locatedTimer)
  locatedTimer = setTimeout(() => target.classList.remove('is-located'), LOCATED_MS)
}

/** 数据范围、交叉分析、组间比较或渠道变了，旧体检对应的就不是眼前的数字了。 */
watch([() => props.scope, () => props.crosstab, () => props.comparison, () => props.correlation, channel], () => {
  latest++
  loading.value = false
  failure.value = ''
  report.value = null
})

onMounted(async () => {
  try {
    channels.value = await getRobustnessChannels(props.surveyId, props.scope.versionId)
  } catch {
    // 拿不到隐藏字段时仍可按投放链接分组。
  }
})
</script>

<template>
  <section class="panel section sans" aria-labelledby="robustness-title">
    <header>
      <div>
        <h2 id="robustness-title">结论体检</h2>
        <p class="muted">
          换几种条件重算统计，看结论稳不稳。基线是当前筛选下的全部有效答卷（含可疑答卷），和上面是否勾选“排除可疑答卷”无关。由统计引擎完成，不经过 AI。
        </p>
      </div>
      <div class="action">
        <label class="channel">
          <span class="muted">分渠道</span>
          <select v-model="channel">
            <option :value="NO_CHANNEL">不分渠道</option>
            <option v-for="option in channels" :key="option.value" :value="option.value">{{ option.label }}</option>
          </select>
        </label>
        <button type="button" class="button button--ink" :disabled="loading" @click="run">{{ loading ? '体检中' : '开始体检' }}</button>
      </div>
    </header>

    <p v-if="loading" class="waiting" role="status"><RippleMark :size="24" mode="loop" />正在换条件重算统计。</p>
    <p v-else-if="failure" class="danger" role="alert">{{ failure }}</p>
    <p v-else-if="!report" class="muted">还没有体检。范围包括当前的筛选条件、选中的交叉分析和组间比较。</p>
    <div v-else class="outcome">
      <p class="lead">{{ sentence }}</p>

      <ul class="strip" aria-label="体检条件">
        <li v-for="entry in strip" :key="entry.id" :data-applicable="entry.applicable">
          <span>{{ entry.label }}</span>
          <span class="mono">{{ entry.text }}</span>
        </li>
      </ul>
      <ul v-if="report.notes.length" class="notes">
        <li v-for="note in report.notes" :key="note">{{ note }}</li>
      </ul>

      <ol v-if="groups.attention.length" class="findings">
        <li v-for="finding in groups.attention" :key="finding.id" class="finding raised">
          <header>
            <span class="kicker">{{ METRIC_LABELS[finding.kind] }}</span>
            <span class="tag" :data-tone="verdictTone(finding.overall)">{{ VERDICT_LABELS[finding.overall] }}</span>
          </header>
          <h3>
            <button type="button" class="locate" :aria-label="`在页面上查看：${finding.title}`" @click="locate(finding)">{{ finding.title }}</button>
          </h3>
          <dl class="rows">
            <div class="row">
              <dt>基线</dt>
              <dd class="mono">{{ baselineText(finding) }}</dd>
            </div>
            <div v-for="result in finding.results" :key="result.scenario" class="row">
              <dt>{{ label(result.scenario) }}</dt>
              <dd class="mono">{{ resultText(finding, result) }}</dd>
              <dd class="verdict">
                <span class="tag" :data-tone="verdictTone(result.verdict)">{{ VERDICT_LABELS[result.verdict] }}</span>
              </dd>
            </div>
          </dl>
        </li>
      </ol>

      <details v-if="groups.stable.length" class="stable">
        <summary>其余 <span class="mono">{{ groups.stable.length }}</span> 项稳定</summary>
        <ul>
          <li v-for="finding in groups.stable" :key="finding.id">
            <button type="button" class="locate" :aria-label="`在页面上查看：${finding.title}`" @click="locate(finding)">{{ finding.title }}</button>
            <span class="mono muted">{{ baselineText(finding) }}</span>
          </li>
        </ul>
      </details>

      <!-- 背景题描述样本由谁组成，和结论分开说，避免把“来的人不同”读成“结论变了”。 -->
      <section v-if="composition.length" class="composition" aria-labelledby="composition-title">
        <h3 id="composition-title">样本构成</h3>
        <p class="muted">
          背景题描述答卷来自哪些人。换条件后它们的分布变了，说明这组答卷的构成不同，不算结论变化；构成差异大时，上面结论的变化可能有一部分来自构成不同。
        </p>
        <ul>
          <li v-for="{ finding, text } in composition" :key="finding.id">
            <button type="button" class="locate" :aria-label="`在页面上查看：${finding.title}`" @click="locate(finding)">{{ finding.title }}</button>
            <span class="tag" :data-tone="compositionTone(finding.overall)">{{ COMPOSITION_LABELS[finding.overall] }}</span>
            <span class="mono muted line">基线 {{ text.base }}</span>
            <span v-if="text.change" class="mono line">差异最大 {{ text.change }}</span>
          </li>
        </ul>
      </section>
    </div>
  </section>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
  font-size: var(--text-sm);
}

.panel > header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

.panel > header > div:first-child {
  flex: 1 1 20rem;
  min-width: 0;
}

h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.action {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-2);
}

.channel {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

select {
  height: 40px;
  max-width: 100%;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font-size: var(--text-label);
}

.danger {
  color: var(--danger);
}

.waiting {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  color: var(--ink-muted);
}

/* 体检结果出来时整体淡入一次。 */
.outcome {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  animation: outcome-in var(--dur) var(--ease-out) backwards;
}

@keyframes outcome-in {
  from {
    opacity: 0;
    transform: translateY(var(--space-1));
  }
}

.lead {
  font-family: var(--font-serif);
  font-size: var(--text-body);
  line-height: 1.7;
}

.strip {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) 0;
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: var(--text-label);
}

.strip li {
  display: inline-flex;
  gap: var(--space-1);
  align-items: baseline;
}

.strip li + li::before {
  padding: 0 var(--space-2);
  color: var(--ink-muted);
  content: '·';
}

.strip li[data-applicable='false'] {
  color: var(--ink-muted);
}

.notes {
  padding-left: var(--space-5);
  margin: 0;
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.findings {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 0;
  margin: 0;
  list-style: none;
}

/* 浮起层：分区里的每项不稳定结果是一张卡。 */
.finding {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-4);
}

.finding header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
}

h3 {
  font-family: var(--font-serif);
  font-size: var(--text-body);
  font-weight: 500;
  line-height: 1.6;
}

.locate {
  padding: 0;
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  text-decoration: underline;
  text-decoration-color: var(--line);
  text-underline-offset: 3px;
  overflow-wrap: anywhere;
  cursor: pointer;
  transition: text-decoration-color var(--dur-fast) var(--ease-out);
}

.locate:hover {
  text-decoration-color: var(--clay);
}

.rows {
  display: flex;
  flex-direction: column;
  margin: 0;
  border-top: 1px solid var(--line-soft);
}

.row {
  display: grid;
  grid-template-columns: minmax(6rem, 10rem) minmax(0, 1fr) auto;
  gap: var(--space-1) var(--space-3);
  align-items: baseline;
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--line-soft);
}

dt {
  font-size: var(--text-label);
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

dd {
  margin: 0;
  font-size: var(--text-label);
  overflow-wrap: anywhere;
}

.verdict {
  justify-self: end;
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
  white-space: nowrap;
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

.tag[data-tone='info'] {
  background: var(--info-tint);
  color: var(--info);
}

.kicker {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.stable summary {
  font-size: var(--text-label);
  color: var(--ink-muted);
  cursor: pointer;
}

.stable ul {
  display: flex;
  flex-direction: column;
  padding: 0;
  margin: var(--space-2) 0 0;
  list-style: none;
}

.stable li {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
  align-items: baseline;
  padding: var(--space-2) var(--space-2);
  border-radius: var(--radius-sm);
  transition: background-color var(--dur-fast) var(--ease-out);
}

.stable li:hover {
  background: var(--secondary);
}

/* 样本构成：分区里的一组细线条目，不做成卡片，和上面的结论卡片区分开。 */
.composition {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-4);
  border-top: 1px solid var(--line);
}

.composition h3 {
  font-size: var(--text-body);
}

.composition ul {
  display: flex;
  flex-direction: column;
  padding: 0;
  margin: 0;
  list-style: none;
}

.composition li {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
  align-items: baseline;
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--line-soft);
}

.composition .line {
  flex-basis: 100%;
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }

  .action {
    width: 100%;
  }

  .row {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .row dd.mono {
    grid-column: 1 / -1;
    grid-row: 2;
  }
}
</style>
