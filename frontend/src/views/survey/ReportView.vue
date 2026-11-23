<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import { generateInsights, type InsightResult } from '@/api/ai'
import { downloadPackage, getReport, type ResearchReport } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { formatCount, formatDateTime } from '@/analysis/format'
import AiMark from '@/ai/AiMark.vue'
import { useAiStatus } from '@/ai/useAiStatus'
import PlannedItem from '@/report/PlannedItem.vue'
import ReportItem from '@/report/ReportItem.vue'
import ShareDialog from '@/report/ShareDialog.vue'
import { getSharedReport } from '@/api/shares'
import { fileClaims, provenanceLine } from '@/report/report'

/**
 * 研究报告（RES-04、RPT-04，页面 P-40）：按研究问题分章，每道题写明来源、为什么问、统计结果和结论体检。
 * AI 解读按需生成，只把通过数字校验的结论归到对应的研究问题下。打印或存为 PDF 用浏览器完成。
 */
const route = useRoute()
/** 只读分享（RPT-05）时从公开接口读，隐藏 AI 解读和管理操作，只留打印。 */
const props = defineProps<{ shareToken?: string }>()
const shared = computed(() => !!props.shareToken)
const surveyId = String(route.params.surveyId ?? '')
const shareOpen = ref(false)
const { ready, reason } = useAiStatus()

const report = shallowRef<ResearchReport | null>(null)
const loading = ref(true)
const failure = ref('')
const excludeFlagged = ref(false)
const insight = shallowRef<InsightResult | null>(null)
const insightBusy = ref(false)
const insightFailure = ref('')
const packageBusy = ref(false)
const packageNote = ref('')

/** 某个研究问题下的计划分析，按书写顺序。 */
function plannedOf(rq: string) {
  return (report.value?.planned ?? []).filter((entry) => entry.rq === rq)
}

const filed = computed(() => (report.value && insight.value ? fileClaims(insight.value.claims, report.value) : null))
const scope = computed(() => {
  const data = report.value
  if (!data) return ''
  const versions = data.versions.map((number) => `v${number}`).join('、')
  return `${formatCount(data.n)} 份答卷 · ${versions}${data.versions.length > 1 ? '（合并可比的版本）' : ''} · ${data.excludeFlagged ? '已排除可疑答卷' : '含可疑答卷'}`
})

async function load() {
  loading.value = true
  failure.value = ''
  insight.value = null
  try {
    report.value = props.shareToken ? await getSharedReport(props.shareToken) : await getReport(surveyId, { excludeFlagged: excludeFlagged.value })
  } catch (cause) {
    report.value = null
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

async function interpret() {
  insightBusy.value = true
  insightFailure.value = ''
  try {
    // 计划分析（RES-06）作为证据一起交给模型，结论能引用到按计划做的检验
    const planned = report.value?.plannedRequests
    insight.value = await generateInsights(surveyId, {
      crosstabs: planned?.crosstabs ?? [],
      comparisons: planned?.comparisons ?? [],
      correlation: planned?.correlation ?? null,
      excludeFlagged: excludeFlagged.value,
    })
  } catch (cause) {
    insightFailure.value = (cause as ApiError).message
  } finally {
    insightBusy.value = false
  }
}

async function downloadReproducible() {
  packageBusy.value = true
  packageNote.value = ''
  try {
    const name = await downloadPackage(surveyId, { excludeFlagged: excludeFlagged.value, crosstabs: [], comparisons: [], correlation: null })
    packageNote.value = `已下载 ${name}`
  } catch (cause) {
    packageNote.value = (cause as ApiError).message
  } finally {
    packageBusy.value = false
  }
}

/** 打印前切到浅色主题，打印完换回来；深色背景打出来既费墨也看不清。 */
function printReport() {
  const root = document.documentElement
  const previous = root.getAttribute('data-theme')
  root.setAttribute('data-theme', 'light')
  const restore = () => {
    if (previous) root.setAttribute('data-theme', previous)
    else root.removeAttribute('data-theme')
    window.removeEventListener('afterprint', restore)
  }
  window.addEventListener('afterprint', restore)
  window.print()
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <p class="kicker sans">研究报告</p>
        <h1>{{ report?.title ?? '研究报告' }}</h1>
        <p v-if="report" class="meta sans">{{ scope }}<template v-if="report.filter"> · 筛选：<span class="mono">{{ report.filter }}</span></template> · 生成于 {{ formatDateTime(report.generatedAt) }}</p>
      </div>
      <div class="actions sans" data-print="hide">
        <template v-if="!shared">
          <label class="toggle">
            <input v-model="excludeFlagged" type="checkbox" @change="load" />
            <span>排除可疑答卷</span>
          </label>
          <button type="button" class="button button--ghost" :disabled="!report || packageBusy" @click="downloadReproducible">{{ packageBusy ? '打包中' : '下载可复现包' }}</button>
          <button type="button" class="button button--ghost" :disabled="!report" @click="shareOpen = true">分享只读链接</button>
        </template>
        <button type="button" class="button button--ink" :disabled="!report" @click="printReport">打印或存为 PDF</button>
      </div>
    </header>
    <p v-if="packageNote" class="note sans" role="status" data-print="hide">{{ packageNote }}</p>
    <ShareDialog v-if="!shared && report" v-model="shareOpen" :survey-id="surveyId" :exclude-flagged="excludeFlagged" :responses="report.n" />
    <p v-if="shared" class="note sans">这是一份只读分享的研究报告，只有统计结果，不含原始答卷。</p>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading" kind="loading" />
    <template v-else-if="report">
      <section class="section block" aria-labelledby="method-title">
        <h2 id="method-title">方法和题目来源</h2>
        <p class="sans">{{ provenanceLine(report.provenance) }}。来源由问卷定义算出：量表原题经过逐字核对，AI 草拟的题对照草拟时的题干判断是否修改过。</p>
        <ul v-if="report.scales.length" class="plain sans">
          <li v-for="scale in report.scales" :key="scale.scaleId">{{ scale.name ?? scale.scaleId }}：{{ scale.status === 'intact' ? '完整原题，可以声称使用了这份量表' : '已降级为参照框架，不能声称使用了原量表' }}</li>
        </ul>
        <p class="muted sans">统计结果和分析页相同。结论体检的基线固定包含可疑答卷，换条件后有变化的结果在题目下方标出。</p>
      </section>

      <section v-if="!shared" class="section block" aria-labelledby="ai-title">
        <div class="ai-head">
          <h2 id="ai-title">AI 解读</h2>
          <div class="ai-action sans" data-print="hide">
            <button type="button" class="button button--ghost" :disabled="!ready || insightBusy || report.n === 0" @click="interpret">{{ insightBusy ? '生成中' : insight ? '重新生成' : '生成解读' }}</button>
            <span v-if="!ready" class="muted">{{ reason }}</span>
          </div>
        </div>
        <p class="muted sans">
          模型只读取统计结果，不接触原始答卷。只有通过数字校验的结论才放进报告，按它引用的题归到对应的研究问题下，标注“AI 解读，仅供参考”。
        </p>
        <p v-if="insightFailure" class="danger sans" role="alert">{{ insightFailure }}</p>
        <p v-else-if="filed" class="sans">
          放进报告 {{ insight!.claims.length - filed.rejected }} 条<template v-if="filed.rejected">，另有 {{ filed.rejected }} 条没有通过数字校验，没有放进报告</template>。
        </p>
        <ul v-if="filed?.other.length" class="claims sans">
          <li v-for="claim in filed.other" :key="claim.text"><AiMark>AI 解读</AiMark>{{ claim.text }}</li>
        </ul>
      </section>

      <section v-for="(chapter, index) in report.chapters" :key="chapter.id" class="section chapter print-break" :aria-labelledby="`chapter-${chapter.id}`">
        <p class="kicker sans">研究问题 {{ index + 1 }}</p>
        <h2 :id="`chapter-${chapter.id}`">{{ chapter.text }}</h2>
        <p v-if="chapter.analysisPlan" class="plan sans">分析计划：{{ chapter.analysisPlan }}</p>
        <div v-if="plannedOf(chapter.id).length" class="planned-list">
          <PlannedItem v-for="entry in plannedOf(chapter.id)" :key="entry.key" :entry="entry" :report="report" />
        </div>
        <ul v-if="filed?.byChapter[chapter.id]?.length" class="claims sans">
          <li v-for="claim in filed.byChapter[chapter.id]" :key="claim.text"><AiMark>AI 解读，仅供参考</AiMark>{{ claim.text }}</li>
        </ul>
        <div class="items">
          <ReportItem v-for="item in chapter.items" :key="item.code" :entry="item" :report="report" />
        </div>
      </section>

      <section v-if="report.background.length" class="section chapter print-break" aria-labelledby="background-title">
        <h2 id="background-title">样本构成</h2>
        <p class="muted sans">描述答卷来自哪些人的背景题，不对应研究结论。</p>
        <div class="items">
          <ReportItem v-for="item in report.background" :key="item.code" :entry="item" :report="report" />
        </div>
      </section>

      <section v-if="report.unlinked.length" class="section chapter" aria-labelledby="unlinked-title">
        <h2 id="unlinked-title">没有对应研究问题的题</h2>
        <p class="muted sans">这些题没有挂靠任何研究问题，可以在“研究”页补上，或者考虑删掉。</p>
        <div class="items">
          <ReportItem v-for="item in report.unlinked" :key="item.code" :entry="item" :report="report" />
        </div>
      </section>

      <section v-if="report.empty.length" class="section block" aria-labelledby="empty-title">
        <h2 id="empty-title">还没有题目的研究问题</h2>
        <ul class="plain sans">
          <li v-for="question in report.empty" :key="question.id">{{ question.text }}</li>
        </ul>
      </section>

      <StatusBlock v-if="!report.chapters.length && !report.background.length && !report.unlinked.length" kind="empty" message="这份问卷没有需要作答的题。" />
    </template>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  min-width: 0;
}

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

.kicker {
  margin: 0;
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  overflow-wrap: anywhere;
}

h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.meta,
.muted,
.note {
  margin: 0;
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.block,
.chapter {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-6);
}

.block p {
  margin: 0;
  font-size: var(--text-sm);
}

.plain {
  margin: 0;
  padding-left: 1.2em;
  font-size: var(--text-sm);
}

.ai-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.ai-action {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.plan {
  margin: 0;
  font-size: var(--text-sm);
}

.planned-list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.claims {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
  font-size: var(--text-sm);
}

.claims li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
}

.items {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.danger {
  margin: 0;
  color: var(--danger);
}

@media (max-width: 640px) {
  .block,
  .chapter {
    padding: var(--space-4);
  }
}
</style>
