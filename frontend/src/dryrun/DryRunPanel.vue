<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { DRY_RUN_COUNTS, downloadDryRun, runDryRun, type DryRunReport } from '@/api/dryrun'
import type { ApiError } from '@/api/http'
import RippleMark from '@/components/ui/RippleMark.vue'
import {
  analysisText,
  armsText,
  collectedCount,
  exportText,
  outcomeStrip,
  SEVERITY_LABELS,
  severityTone,
  sortItems,
  splitFindings,
  verdictSentence,
} from './dryrun'

/**
 * 发布前空跑（CHK-18）：按当前草稿生成模拟答卷，用正式提交的同一套规则校验，再交给统计和导出跑一遍。
 * 放在抽屉里，打开时自动跑一次。模拟答卷不写数据库。
 */
const props = defineProps<{ surveyId: string }>()
const emit = defineEmits<{ locate: [itemId: string] }>()

const count = ref<number>(100)
const report = shallowRef<DryRunReport | null>(null)
const loading = ref(false)
const failure = ref('')
const downloading = ref<'' | 'csv' | 'xlsx'>('')
const downloadFailure = ref('')
let latest = 0

const groups = computed(() => (report.value ? splitFindings(report.value.findings) : { attention: [], notes: [] }))
const items = computed(() => (report.value ? sortItems(report.value.items) : []))
const testable = computed(() => report.value?.comparisons.filter((entry) => entry.testable) ?? [])

async function run() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  downloadFailure.value = ''
  try {
    const data = await runDryRun(props.surveyId, { count: count.value })
    if (ticket === latest) report.value = data
  } catch (cause) {
    if (ticket === latest) {
      report.value = null
      failure.value = (cause as ApiError).message
    }
  } finally {
    if (ticket === latest) loading.value = false
  }
}

async function download(format: 'csv' | 'xlsx') {
  if (!report.value) return
  downloading.value = format
  downloadFailure.value = ''
  try {
    await downloadDryRun(props.surveyId, { count: report.value.count, seed: report.value.seed, format })
  } catch (cause) {
    downloadFailure.value = (cause as ApiError).message
  } finally {
    downloading.value = ''
  }
}

onMounted(() => void run())
</script>

<template>
  <div class="dry-run sans">
    <p class="intro">
      按问卷流程生成一批模拟答卷，用和正式提交相同的规则校验，再交给统计和导出走一遍，提前发现填不下去的题、永远不出现的题和跑不通的分析。模拟答卷只在内存里，不写入数据库，不影响答卷和分析页。
    </p>

    <div class="controls">
      <label>
        <span>模拟份数</span>
        <select v-model.number="count" :disabled="loading">
          <option v-for="option in DRY_RUN_COUNTS" :key="option" :value="option">{{ option }} 份</option>
        </select>
      </label>
      <button type="button" class="button button--ink" :disabled="loading" @click="run">{{ loading ? '空跑中' : report ? '换一批再跑' : '开始空跑' }}</button>
    </div>

    <p v-if="loading && !report" class="waiting" role="status"><RippleMark :size="24" mode="loop" />正在生成模拟答卷。</p>
    <p v-else-if="failure" class="danger" role="alert">{{ failure }}</p>

    <div v-else-if="report" class="outcome" :aria-busy="loading">
      <p class="lead">{{ verdictSentence(report) }}</p>
      <ul class="strip" aria-label="模拟答卷的结果">
        <li v-for="entry in outcomeStrip(report)" :key="entry.key" :data-key="entry.key">
          <span>{{ entry.label }}</span>
          <span class="mono">{{ entry.count }}</span>
        </li>
      </ul>

      <ol v-if="groups.attention.length" class="findings">
        <li v-for="(finding, index) in groups.attention" :key="index" class="finding raised">
          <span class="tag" :data-tone="severityTone(finding.severity)">{{ SEVERITY_LABELS[finding.severity] }}</span>
          <p>{{ finding.message }}</p>
          <button v-if="finding.itemId" type="button" class="button button--ghost locate" @click="emit('locate', finding.itemId)">定位到这道题</button>
        </li>
      </ol>
      <ul v-if="groups.notes.length" class="notes">
        <li v-for="(finding, index) in groups.notes" :key="index">
          <span class="tag" data-tone="info">{{ SEVERITY_LABELS[finding.severity] }}</span>
          <span>{{ finding.message }}</span>
          <button v-if="finding.itemId" type="button" class="link" @click="emit('locate', finding.itemId)">定位</button>
        </li>
      </ul>

      <section class="block" aria-labelledby="dry-pipeline">
        <h3 id="dry-pipeline">走通的环节</h3>
        <dl class="facts">
          <div>
            <dt>统计</dt>
            <dd :data-ok="report.analysis.ok">{{ analysisText(report) }}</dd>
          </div>
          <div>
            <dt>导出</dt>
            <dd :data-ok="report.export.ok">{{ exportText(report) }}</dd>
          </div>
          <div v-for="group in report.groups" :key="group.code">
            <dt>随机分组 <span class="mono">{{ group.code }}</span></dt>
            <dd>{{ armsText(group.arms) }}</dd>
          </div>
          <div v-if="report.flags.length">
            <dt>质量标记</dt>
            <dd>{{ report.flags.map((flag) => `${flag.label} ${flag.count} 份`).join('，') }}</dd>
          </div>
        </dl>
        <p class="muted">
          模拟作答者里故意放了约 5% 拒绝知情同意、10% 答错注意力题、5% 连选同一档、5% 答题过快，用来确认这些分支和质量标记能触发，比例不代表真实人群。答案是均匀随机的，统计值没有意义，不要拿它下结论。
        </p>
        <div v-if="report.export.ok && collectedCount(report) > 0" class="downloads">
          <button type="button" class="button button--ghost" :disabled="downloading !== ''" @click="download('csv')">
            {{ downloading === 'csv' ? '正在下载' : '下载模拟数据（CSV）' }}
          </button>
          <button type="button" class="button button--ghost" :disabled="downloading !== ''" @click="download('xlsx')">
            {{ downloading === 'xlsx' ? '正在下载' : '下载模拟数据（Excel）' }}
          </button>
          <span class="muted">列和正式导出一样，可以先用它写好分析脚本。种子 <span class="mono">{{ report.seed }}</span></span>
        </div>
        <p v-if="downloadFailure" class="danger" role="alert">{{ downloadFailure }}</p>
      </section>

      <section v-if="testable.length" class="block" aria-labelledby="dry-compare">
        <h3 id="dry-compare">可以做的实验分析</h3>
        <p class="muted">按随机分组比较这些数值结果（组间比较，ANA-06），模拟数据下每组的份数：</p>
        <ul class="plain">
          <li v-for="entry in testable" :key="`${entry.group}:${entry.outcome}`">
            <span>{{ entry.outcomeLabel }}</span>
            <span class="mono muted">{{ armsText(entry.arms) }}</span>
          </li>
        </ul>
      </section>

      <section v-if="report.researchQuestions.length" class="block" aria-labelledby="dry-rq">
        <h3 id="dry-rq">研究问题</h3>
        <ul class="plain">
          <li v-for="question in report.researchQuestions" :key="question.id">
            <span>{{ question.text }}</span>
            <span class="mono muted">{{ question.items }} 道题，{{ question.answers }} 个回答</span>
          </li>
        </ul>
      </section>

      <details class="block coverage">
        <summary>题目和结束页的覆盖情况</summary>
        <div class="scroll" tabindex="0" role="region" aria-label="题目覆盖表，可横向滚动">
          <table>
            <thead>
              <tr>
                <th scope="col" class="stub">题目</th>
                <th scope="col">出现</th>
                <th scope="col">作答</th>
                <th scope="col">校验拒绝</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in items" :key="item.id" :data-unseen="item.shown === 0">
                <th scope="row" class="stub"><span class="mono">{{ item.code }}</span> {{ item.title }}</th>
                <td class="mono">{{ item.shown }}</td>
                <td class="mono">{{ item.answered }}</td>
                <td class="mono">{{ item.rejected }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <ul class="plain">
          <li v-for="ending in report.endings" :key="ending.id">
            <span>结束页：{{ ending.title }}</span>
            <span class="mono muted">{{ ending.count }} 份</span>
          </li>
        </ul>
      </details>
    </div>
  </div>
</template>

<style scoped>
.dry-run,
.outcome {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  font-size: var(--text-sm);
}

.intro,
.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.controls {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-3);
}

label {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-size: var(--text-label);
}

select {
  height: 40px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font-size: var(--text-label);
}

.waiting {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  color: var(--ink-muted);
}

.danger {
  color: var(--danger);
}

.outcome {
  transition: opacity var(--dur) var(--ease-out);
}

.outcome[aria-busy='true'] {
  opacity: 0.6;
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

.strip li[data-key='stuck'] {
  color: var(--danger);
}

.findings {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 0;
  margin: 0;
  list-style: none;
}

/* 浮起层：每个要处理的发现是一张卡。 */
.finding {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  overflow-wrap: anywhere;
}

.notes {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: var(--text-label);
}

.notes li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1) var(--space-2);
  overflow-wrap: anywhere;
}

.tag {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  padding: 2px 10px;
  border-radius: var(--radius-pill);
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

.tag[data-tone='danger'] {
  background: var(--danger-tint);
  color: var(--danger);
}

.tag[data-tone='warning'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.tag[data-tone='info'] {
  background: var(--info-tint);
  color: var(--info);
}

.link {
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary-strong);
  font: inherit;
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}

.block {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-4);
  border-top: 1px solid var(--line);
}

h3 {
  font-size: var(--text-sm);
  font-weight: 600;
}

.facts {
  display: flex;
  flex-direction: column;
  margin: 0;
}

.facts > div {
  display: grid;
  grid-template-columns: minmax(6rem, 9rem) minmax(0, 1fr);
  gap: var(--space-3);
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

dd[data-ok='false'] {
  color: var(--danger);
}

.downloads {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
}

.plain {
  display: flex;
  flex-direction: column;
  padding: 0;
  margin: 0;
  list-style: none;
}

.plain li {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--line-soft);
  font-size: var(--text-label);
  overflow-wrap: anywhere;
}

.coverage summary {
  font-size: var(--text-label);
  color: var(--ink-muted);
  cursor: pointer;
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 24rem;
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

tr[data-unseen='true'] {
  color: var(--warning);
}

.stub {
  white-space: normal;
  text-align: left;
  overflow-wrap: anywhere;
}

/* 等宽字体没有中文字形，单位回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}
</style>
