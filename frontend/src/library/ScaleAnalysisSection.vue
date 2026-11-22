<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { formatCount, formatDecimal } from '@/analysis/format'
import type { AnalysisScope } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import { getScaleAnalysis, localText, type ScaleAnalysis } from '@/api/scales'

/** 量表结果和事后体检（SCL-04、SCL-10）。没有用量表的问卷不显示这一块。 */
const props = defineProps<{ surveyId: string; scope: AnalysisScope }>()

const scales = shallowRef<ScaleAnalysis[] | null>(null)
const loading = ref(true)
const failure = ref('')
let latest = 0

async function load() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  try {
    const data = await getScaleAnalysis(props.surveyId, props.scope)
    if (ticket === latest) scales.value = data
  } catch (cause) {
    if (ticket === latest) {
      scales.value = null
      failure.value = (cause as ApiError).message
    }
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function hasLiterature(scale: ScaleAnalysis) {
  return scale.scores.some((score) => score.literatureAlpha !== null)
}

/** 分数和维度同名时 α 写在分数那一行，其余维度单独列出。 */
function otherAlphas(scale: ScaleAnalysis) {
  const scoreIds = new Set(scale.scores.map((score) => score.scoreId))
  return Object.entries(scale.postCheck.alphaByDimension).filter(([dimension]) => !scoreIds.has(dimension))
}

watch(() => props.scope, load, { immediate: true })
</script>

<template>
  <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
  <StatusBlock v-else-if="loading && !scales" kind="loading" ripple />
  <!-- 分区：量表。和分题统计一样，里面每份量表是一张浮起的卡。 -->
  <section v-else-if="scales && scales.length > 0" class="block section scales sans" aria-labelledby="scales-title" :aria-busy="loading">
    <header class="block-head">
      <h2 id="scales-title">量表</h2>
      <p>共 <span class="mono">{{ scales.length }}</span> 份量表。</p>
    </header>
    <div class="cards">
      <article v-for="scale in scales" :id="scale.id" :key="scale.id" class="card raised">
        <header>
          <h3>{{ localText(scale.name) }}</h3>
          <span v-if="scale.abbreviation" class="mono muted">{{ scale.abbreviation }}</span>
          <span class="pill" :data-status="scale.status">{{ scale.status === 'intact' ? '完整使用' : '已降级为参照框架' }}</span>
          <span class="muted">样本量 <span class="mono">{{ formatCount(scale.n) }}</span></span>
        </header>
        <ul v-if="scale.status === 'degraded' && scale.issues.length" class="issues">
          <li v-for="issue in scale.issues" :key="issue">{{ issue }}</li>
        </ul>

        <p v-if="scale.scores.length === 0" class="muted">当前范围内还没有这份量表的作答。</p>
        <template v-else>
          <div class="scroll" tabindex="0" role="region" aria-label="量表分数，可横向滚动">
            <table>
              <thead>
                <tr>
                  <th scope="col" class="stub">分数</th>
                  <th scope="col">样本</th>
                  <th scope="col">均值</th>
                  <th scope="col">标准差</th>
                  <th scope="col">理论范围</th>
                  <th scope="col">量表中点</th>
                  <th scope="col">本次 α</th>
                  <th v-if="hasLiterature(scale)" scope="col">文献 α</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="score in scale.scores" :id="score.id" :key="score.id">
                  <th scope="row" class="stub">{{ localText(score.label) }}</th>
                  <td class="mono">{{ formatCount(score.n) }}</td>
                  <td class="mono">{{ formatDecimal(score.mean) }}</td>
                  <td class="mono">{{ formatDecimal(score.sd) }}</td>
                  <td class="mono">{{ formatDecimal(score.rangeMin, 0) }}–{{ formatDecimal(score.rangeMax, 0) }}</td>
                  <td class="mono">{{ formatDecimal(score.midpoint) }}</td>
                  <td class="mono">{{ formatDecimal(scale.postCheck.alphaByDimension[score.scoreId]) }}</td>
                  <td v-if="hasLiterature(scale)" class="mono">{{ formatDecimal(score.literatureAlpha) }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <p class="muted">只和量表中点比较，没有常模。</p>
          <p v-if="otherAlphas(scale).length" class="muted">
            各维度本次 α：
            <span v-for="[dimension, alpha] in otherAlphas(scale)" :key="dimension" class="alpha"><span class="mono">{{ dimension }}</span> <span class="mono">{{ formatDecimal(alpha) }}</span></span>
          </p>
          <p v-if="!scale.postCheck.comparableToLiterature" class="muted">这组题已降级，不引用原量表报告的信度。</p>
        </template>

        <div class="check">
          <h4>事后体检</h4>
          <p class="muted">用 <span class="mono">{{ formatCount(scale.postCheck.completeResponses) }}</span> 份完整作答计算。阈值是经验值，仅供参考。</p>
          <p v-if="scale.postCheck.findings.length === 0" class="muted">没有触发提示。</p>
          <ul v-else class="findings">
            <li v-for="(finding, index) in scale.postCheck.findings" :key="index">
              {{ finding.message }}
              <span v-if="finding.item || finding.dimension" class="mono muted">{{ finding.item ?? finding.dimension }}</span>
              <span v-if="finding.value !== null" class="mono muted">{{ formatDecimal(finding.value) }}</span>
            </li>
          </ul>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
/* 分区和卡片的写法和分析页的“分题统计”一致。 */
.block,
.cards,
.card,
.check {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.block {
  gap: var(--space-4);
  padding: var(--space-6);
}

.scales[aria-busy='true'] {
  opacity: 0.6;
}

.block-head h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.block-head p {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.cards {
  gap: var(--space-4);
}

.card {
  gap: var(--space-3);
  padding: var(--space-5) var(--space-6);
}

h3 {
  font-family: var(--font-serif);
  font-size: var(--text-body);
  overflow-wrap: anywhere;
}

h4 {
  margin: 0;
  font-size: var(--text-sm);
  font-weight: 600;
}

.card > header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
}

.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.pill {
  padding: 1px var(--space-2);
  border-radius: var(--radius-pill);
  font-size: var(--text-xs);
  font-weight: 500;
}

.pill[data-status='intact'] {
  background: var(--success-tint);
  color: var(--success);
}

.pill[data-status='degraded'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.issues,
.findings {
  padding-left: var(--space-5);
  margin: 0;
  font-size: var(--text-label);
}

.issues {
  color: var(--warning);
}

.findings .muted {
  margin-left: var(--space-2);
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 36rem;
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
  text-align: left;
  white-space: normal;
  overflow-wrap: anywhere;
}

.alpha {
  margin-right: var(--space-3);
}

.check {
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
}

@media (max-width: 640px) {
  .block,
  .card {
    padding: var(--space-4);
  }
}
</style>
