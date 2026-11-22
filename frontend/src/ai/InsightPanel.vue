<script setup lang="ts">
import { nextTick, ref, shallowRef, watch } from 'vue'
import { generateInsights, type InsightClaim, type InsightResult } from '@/api/ai'
import type { AnalysisScope, CompareRequest, CompareResult, CorrelationRequest, CorrelationResult, CrosstabResult, SummaryResult } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import { claimIsUnstable, unstableScenarios } from '@/analysis/robustness'
import RippleMark from '@/components/ui/RippleMark.vue'
import AiMark from './AiMark.vue'
import EvidenceDrawer from './EvidenceDrawer.vue'
import { useAiStatus } from './useAiStatus'

/**
 * AI 解读（AI-16、AI-24、AI-25）：结论都能点回统计结果，没通过数字校验的标红。
 * 点一条依据，右侧抽屉列出这条结论引用的数字，再从抽屉定位到页面上的统计。
 */
const props = defineProps<{
  surveyId: string
  results: SummaryResult[]
  scope: AnalysisScope
  crosstab: { row: string; column: string } | null
  /** 交叉分析区当前显示的交叉表，抽屉用它显示交叉分析的数字。 */
  crosstabResult: CrosstabResult | null
  /** 组间比较区当前选中的比较和结果（ANA-06）。 */
  comparison?: CompareRequest | null
  comparisonResult?: CompareResult | null
  /** 相关分析区算过的那组变量和结果（ANA-13）。 */
  correlation?: CorrelationRequest | null
  correlationResult?: CorrelationResult | null
}>()

/** 定位后目标卡片保持抬起的时间。 */
const LOCATED_MS = 1600

const { reason, ready } = useAiStatus()
const result = shallowRef<InsightResult | null>(null)
const loading = ref(false)
const failure = ref('')
const drawerOpen = ref(false)
const drawerClaim = shallowRef<InsightClaim | null>(null)
const drawerFocus = ref<string | null>(null)
let latest = 0
let locatedTimer: ReturnType<typeof setTimeout> | undefined

async function run() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  result.value = null
  try {
    const data = await generateInsights(props.surveyId, {
      crosstabs: props.crosstab ? [props.crosstab] : [],
      comparisons: props.comparison ? [props.comparison] : [],
      correlation: props.correlation ?? null,
      versionId: props.scope.versionId,
      filter: props.scope.filter,
      excludeFlagged: props.scope.excludeFlagged,
    })
    if (ticket === latest) result.value = data
  } catch (cause) {
    if (ticket === latest) failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function showEvidence(claim: InsightClaim, id: string) {
  drawerClaim.value = claim
  drawerFocus.value = id
  drawerOpen.value = true
}

/** 关掉抽屉，等它把焦点还回去以后，滚到目标统计、把焦点交给它，并让它抬起一会儿。 */
async function locate(anchor: string) {
  drawerOpen.value = false
  await nextTick()
  const target = document.getElementById(anchor)
  if (!target) return
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  target.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'start' })
  target.focus({ preventScroll: true })
  document.querySelectorAll('.is-located').forEach((element) => element.classList.remove('is-located'))
  target.classList.add('is-located')
  clearTimeout(locatedTimer)
  locatedTimer = setTimeout(() => target.classList.remove('is-located'), LOCATED_MS)
}

/** 数据范围变了，旧解读对应的就不是眼前的数字了。 */
watch([() => props.scope, () => props.crosstab, () => props.comparison, () => props.correlation], () => {
  latest++
  loading.value = false
  failure.value = ''
  result.value = null
  drawerOpen.value = false
})
</script>

<template>
  <section class="panel section sans" aria-labelledby="insight-title">
    <header>
      <div>
        <h2 id="insight-title">AI 解读</h2>
        <p class="muted">模型只读取统计结果，不接触原始答卷。范围包括当前的筛选条件、选中的交叉分析、组间比较和算过的相关分析。</p>
      </div>
      <div class="action">
        <button type="button" class="button button--ink" :disabled="!ready || loading" @click="run">{{ loading ? '生成中' : '生成解读' }}</button>
        <span v-if="!ready" class="muted">{{ reason }}</span>
      </div>
    </header>

    <p v-if="loading" class="waiting" role="status"><RippleMark :size="24" mode="loop" />正在生成解读，可能需要一两分钟。</p>
    <p v-else-if="failure" class="danger" role="alert">{{ failure }}</p>
    <p v-else-if="!result" class="muted">还没有生成解读。</p>
    <div v-else class="outcome">
      <p class="meta">
        <AiMark>{{ result.notice }}</AiMark>
        <span class="mono muted">{{ result.model }}</span>
        <span class="muted">基于 <span class="mono">{{ result.n }}</span> 份答卷</span>
      </p>
      <p v-if="result.claims.length === 0" class="muted">模型没有给出结论。</p>
      <ul v-else class="claims">
        <li v-for="(claim, index) in result.claims" :key="index" :data-status="claim.status">
          <p class="text">{{ claim.text }}</p>
          <p v-if="claimIsUnstable(claim.evidence, result.robustness)" class="unstable">
            <span class="tag">体检：不稳定</span>
            <span class="muted">依据在{{ unstableScenarios(claim.evidence, result.robustness).join('、') }}后有变化，点开依据看各条件下的判定。</span>
          </p>
          <template v-if="claim.status === 'verified'">
            <p v-if="claim.evidence.length" class="evidence">
              <span class="muted">依据</span>
              <button
                v-for="id in claim.evidence"
                :key="id"
                type="button"
                class="chip mono"
                aria-haspopup="dialog"
                :aria-label="`查看依据 ${id} 的统计数字`"
                @click="showEvidence(claim, id)"
              >
                {{ id }}
              </button>
            </p>
          </template>
          <template v-else>
            <p class="danger strong">没有通过数字校验</p>
            <ul class="problems">
              <li v-for="problem in claim.problems" :key="problem">{{ problem }}</li>
            </ul>
          </template>
        </li>
      </ul>
    </div>

    <EvidenceDrawer
      v-model="drawerOpen"
      :claim="drawerClaim"
      :focus-id="drawerFocus"
      :results="results"
      :crosstab="crosstabResult"
      :comparison="comparisonResult"
      :correlation="correlationResult"
      :n="result?.n ?? 0"
      :robustness="result?.robustness"
      @locate="locate"
    />
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
  font-size: var(--text-sm);
}

header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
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
  flex-direction: column;
  align-items: flex-end;
  gap: var(--space-1);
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

/* 解读出来时整体淡入一次。 */
.outcome {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  animation: outcome-in var(--dur) var(--ease-out) backwards;
}

@keyframes outcome-in {
  from {
    opacity: 0;
    transform: translateY(var(--space-1));
  }
}

.strong {
  font-weight: 600;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
}

.claims {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 0;
  margin: 0;
  list-style: none;
}

.claims > li {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  box-shadow: var(--elev-2);
}

.claims > li[data-status='rejected'] {
  border-color: var(--danger);
  background: var(--danger-tint);
  box-shadow: none;
}

.text {
  font-family: var(--font-serif);
  font-size: var(--text-body);
  overflow-wrap: anywhere;
}

.evidence {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
}

.chip {
  min-height: 24px;
  padding: 0 var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-xs);
  overflow-wrap: anywhere;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out);
}

.chip:hover {
  background: var(--secondary);
  border-color: var(--clay);
}

/* ANA-19：依据里有不稳定的结果时提醒读者，判定由统计引擎给出，不由模型决定。 */
.unstable {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
}

.tag {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  background: var(--warning-tint);
  color: var(--warning);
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

.problems {
  padding-left: var(--space-5);
  margin: 0;
  font-size: var(--text-label);
  color: var(--danger);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }

  .action {
    align-items: flex-start;
  }
}
</style>
