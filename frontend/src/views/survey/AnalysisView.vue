<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import ComparePanel from '@/analysis/ComparePanel.vue'
import CorrelationPanel from '@/analysis/CorrelationPanel.vue'
import CrosstabPanel from '@/analysis/CrosstabPanel.vue'
import RobustnessPanel from '@/analysis/RobustnessPanel.vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import SummaryCard from '@/analysis/SummaryCard.vue'
import { isSmallSample } from '@/analysis/crosstab'
import { formatCount } from '@/analysis/format'
import InsightPanel from '@/ai/InsightPanel.vue'
import PackagePanel from '@/analysis/PackagePanel.vue'
import PairedPanel from '@/analysis/PairedPanel.vue'
import CodingPanel from '@/coding/CodingPanel.vue'
import {
  getSummary,
  type AnalysisScope,
  type AnalysisSummary,
  type CompareRequest,
  type CompareResult,
  type CorrelationRequest,
  type CorrelationResult,
  type CrosstabResult,
} from '@/api/analysis'
import type { ApiError } from '@/api/http'
import ScaleAnalysisSection from '@/library/ScaleAnalysisSection.vue'
import VersionScopeNote from '@/analysis/VersionScopeNote.vue'
import { scopeLabel } from '@/analysis/versionScope'
import { listVersions, type VersionSummary } from '@/api/surveys'

const route = useRoute()
const surveyId = String(route.params.surveyId)

const excludeFlagged = ref(false)
const filterText = ref('')
const appliedFilter = ref('')
const summary = shallowRef<AnalysisSummary | null>(null)
const scope = shallowRef<AnalysisScope>({})
/** 统计范围（MGT-10）：undefined 表示合并可比的版本，否则只看这个版本 id。 */
const selectedVersion = ref<number | undefined>(undefined)
const allVersions = shallowRef<VersionSummary[]>([])
const loading = ref(true)
const failure = ref('')
const crosstab = shallowRef<{ row: string; column: string } | null>(null)
const crosstabTable = shallowRef<CrosstabResult | null>(null)
const comparison = shallowRef<CompareRequest | null>(null)
const comparisonResult = shallowRef<CompareResult | null>(null)
/** 相关分析区算过的那组变量和结果（ANA-13），交给结论体检和 AI 解读。 */
const correlation = shallowRef<CorrelationRequest | null>(null)
const correlationResult = shallowRef<CorrelationResult | null>(null)
let latest = 0

const filterFailed = computed(() => failure.value !== '' && appliedFilter.value !== '')

async function load() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  const filter = appliedFilter.value || undefined
  const flagged = excludeFlagged.value
  try {
    const versionId = selectedVersion.value
    const data = await getSummary(surveyId, { versionId, filter, excludeFlagged: flagged })
    if (ticket !== latest) return
    summary.value = data
    // 合并统计时不传版本，各个面板（交叉、比较、体检、解读、量表）由后端按同一个范围取答卷。
    scope.value = { versionId, filter, excludeFlagged: flagged }
  } catch (cause) {
    if (ticket !== latest) return
    // 条件错了就不留旧结果，避免把旧数字当成筛选后的结果。
    summary.value = null
    failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function applyFilter() {
  appliedFilter.value = filterText.value.trim()
  void load()
}

function clearFilter() {
  filterText.value = ''
  applyFilter()
}

function selectVersion(versionId: number | undefined) {
  selectedVersion.value = versionId
  void load()
}

async function loadVersions() {
  try {
    allVersions.value = await listVersions(surveyId)
  } catch {
    // 只影响版本切换，统计照常显示。
  }
}

onMounted(() => {
  void load()
  void loadVersions()
})
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <h1>数据分析</h1>
      </div>
      <p v-if="summary" class="sample sans">
        <span class="mono n">{{ formatCount(summary.n) }}</span>
        <span>份答卷<template v-if="scopeLabel(summary.versions, summary.versionNumber)"> · <span class="mono">{{ scopeLabel(summary.versions, summary.versionNumber) }}</span></template></span>
      </p>
    </header>

    <form class="controls sans" @submit.prevent="applyFilter">
      <label class="toggle">
        <input v-model="excludeFlagged" type="checkbox" @change="load" />
        <span>排除可疑答卷</span>
      </label>
      <div class="filter">
        <input v-model="filterText" class="mono" type="text" aria-label="筛选表达式" placeholder='筛选条件，如 {年级} = "3"' :aria-invalid="filterFailed" />
        <button type="submit" class="button button--ink">应用</button>
        <button v-if="appliedFilter" type="button" class="button button--ghost" @click="clearFilter">清除</button>
      </div>
      <p v-if="filterFailed" class="filter-error" role="alert">{{ failure }}</p>
    </form>

    <VersionScopeNote v-if="summary?.versions" :versions="summary.versions" :all="allVersions" :selected="selectedVersion" @select="selectVersion" />

    <p v-if="summary && summary.n > 0 && isSmallSample(summary.n)" class="warning sans" role="note">
      样本量偏小（n = <span class="mono">{{ summary.n }}</span>，少于 30），比例可能随新答卷明显变化。
    </p>

    <StatusBlock v-if="filterFailed" kind="empty" ripple message="修改或清除筛选条件后，这里会重新显示统计结果。">
      <button type="button" class="button button--ink" @click="clearFilter">清除筛选</button>
    </StatusBlock>
    <StatusBlock v-else-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !summary" kind="loading" ripple message="正在汇总答卷" />
    <template v-else-if="summary">
      <StatusBlock v-if="summary.n === 0 && appliedFilter" kind="empty" ripple message="没有符合筛选条件的答卷。">
        <button type="button" class="button button--ink" @click="clearFilter">清除筛选</button>
      </StatusBlock>
      <StatusBlock v-else-if="summary.n === 0" kind="empty" ripple message="还没有可分析的答卷。">
        <RouterLink class="button button--ink" :to="{ name: 'survey-distribute', params: route.params }">去投放</RouterLink>
      </StatusBlock>
      <div v-else class="results" :aria-busy="loading">
        <ScaleAnalysisSection :survey-id="surveyId" :scope="scope" />
        <!-- 分区：分题统计。里面每道题是一张浮起的卡。 -->
        <section class="block section" aria-labelledby="cards-title">
          <header class="block-head">
            <h2 id="cards-title">分题统计</h2>
            <p class="sans">共 <span class="mono">{{ summary.results.length }}</span> 道题。</p>
          </header>
          <div class="cards">
            <SummaryCard v-for="result in summary.results" :key="result.id" :result="result" />
          </div>
        </section>
        <CodingPanel :survey-id="surveyId" />
        <CrosstabPanel
          :survey-id="surveyId"
          :results="summary.results"
          :scope="scope"
          @selection="crosstab = $event"
          @table="crosstabTable = $event"
        />
        <ComparePanel :survey-id="surveyId" :scope="scope" @selection="comparison = $event" @result="comparisonResult = $event" />
        <CorrelationPanel :survey-id="surveyId" :scope="scope" @selection="correlation = $event" @result="correlationResult = $event" />
        <PairedPanel :survey-id="surveyId" :scope="scope" />
        <RobustnessPanel
          :survey-id="surveyId"
          :results="summary.results"
          :scope="scope"
          :crosstab="crosstab"
          :comparison="comparison"
          :correlation="correlation"
        />
        <InsightPanel
          :survey-id="surveyId"
          :results="summary.results"
          :scope="scope"
          :crosstab="crosstab"
          :crosstab-result="crosstabTable"
          :comparison="comparison"
          :comparison-result="comparisonResult"
          :correlation="correlation"
          :correlation-result="correlationResult"
        />
        <PackagePanel
          :survey-id="surveyId"
          :scope="scope"
          :questions="summary.results.length"
          :crosstab="crosstab"
          :comparison="comparison"
          :comparison-result="comparisonResult"
          :correlation="correlation"
        />
      </div>
    </template>
  </div>
</template>

<style scoped>
.page,
.results,
.cards {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.page {
  gap: var(--space-5);
}

.results {
  gap: var(--space-6);
}

.results {
  transition: opacity var(--dur) var(--ease-out);
}

/* 换筛选条件时旧数字先变淡，新结果回来再恢复。 */
.results[aria-busy='true'] {
  opacity: 0.6;
}

.block {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
}

.block-head h2 {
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

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.sample {
  display: flex;
  align-items: baseline;
  gap: var(--space-2);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.n {
  font-size: var(--text-h2);
  font-weight: 700;
  line-height: 1.2;
  color: var(--ink);
}

.controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3) var(--space-5);
  font-size: var(--text-sm);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  cursor: pointer;
}

.filter {
  display: flex;
  flex: 1 1 18rem;
  flex-wrap: wrap;
  gap: var(--space-2);
  min-width: 0;
}

.filter input {
  flex: 1 1 12rem;
  transition: border-color var(--dur-fast) var(--ease-out);
  min-width: 0;
  height: 40px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-family: var(--font-mono), var(--font-sans);
  font-size: var(--text-label);
}

.filter input[aria-invalid='true'] {
  border-color: var(--danger);
}

.filter-error {
  flex-basis: 100%;
  font-size: var(--text-label);
  color: var(--danger);
}

.warning {
  animation: note-in var(--dur-fast) var(--ease-out) backwards;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--warning-tint);
  color: var(--warning);
  font-size: var(--text-label);
}

@keyframes note-in {
  from {
    opacity: 0;
  }
}

.filter-error {
  animation: note-in var(--dur-fast) var(--ease-out) backwards;
}

@media (max-width: 640px) {
  .block {
    padding: var(--space-4);
  }
}
</style>
