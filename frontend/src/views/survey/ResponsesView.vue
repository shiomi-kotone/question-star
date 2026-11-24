<script setup lang="ts">
// 对应功能：RSP-04 答卷状态
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import ExportDialog from '@/analysis/ExportDialog.vue'
import PagerBar from '@/analysis/PagerBar.vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import AiMark from '@/ai/AiMark.vue'
import { blockLabel, buildAnswerList, describeAssignments, endingLabel, rawAnswerList } from '@/analysis/answers'
import { formatDateTime, formatDuration, MISSING } from '@/analysis/format'
import { responseStateFilters, responseStateLabels } from '@/analysis/labels'
import { qualityLabel, qualityNote } from '@/analysis/quality'
import { batchResponses, getResponse, invalidateResponse, listResponses, restoreResponse, type ResponseDetail, type ResponseSummary } from '@/api/analysis'
import UiDialog from '@/components/ui/UiDialog.vue'
import type { ApiError } from '@/api/http'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { getDraft, type Page } from '@/api/surveys'
import type { SurveyDefinition } from '@/protocol/survey'

const PAGE_SIZE = 20

const route = useRoute()
const surveyId = String(route.params.surveyId)

const state = ref('')
const page = ref(1)
const list = shallowRef<Page<ResponseSummary> | null>(null)
const exporting = ref(false)
const loading = ref(true)
const failure = ref('')
let latest = 0

const openNumber = ref<number | null>(null)
const detail = shallowRef<ResponseDetail | null>(null)
const detailLoading = ref(false)
const detailError = ref('')
const definition = shallowRef<SurveyDefinition | null>(null)
const definitionMissing = ref(false)
const changing = ref(false)
const changeError = ref('')
/** 批量操作（RSP-06）：选中的答卷编号，跨页保留，换状态筛选时清空。 */
const selected = ref<Set<number>>(new Set())
const batchOpen = ref(false)
const batchBusy = ref(false)
const batchNote = ref('')
const pageIds = computed(() => list.value?.items.map((row) => row.id) ?? [])
const allOnPage = computed(() => pageIds.value.length > 0 && pageIds.value.every((id) => selected.value.has(id)))
const poorOnPage = computed(() => list.value?.items.filter((row) => row.quality?.level === 'poor').map((row) => row.id) ?? [])

function toggleRow(id: number, checked: boolean) {
  const next = new Set(selected.value)
  if (checked) next.add(id)
  else next.delete(id)
  selected.value = next
}

function togglePage(checked: boolean) {
  const next = new Set(selected.value)
  pageIds.value.forEach((id) => (checked ? next.add(id) : next.delete(id)))
  selected.value = next
}

function selectPoor() {
  selected.value = new Set([...selected.value, ...poorOnPage.value])
}

async function runBatch(action: 'invalidate' | 'restore') {
  batchBusy.value = true
  batchNote.value = ''
  try {
    const result = await batchResponses(surveyId, action, [...selected.value])
    const verb = action === 'invalidate' ? '标记无效' : '恢复'
    batchNote.value = result.skipped ? `已${verb} ${result.changed} 份，${result.skipped} 份当前状态不能${verb}，没有改动。` : `已${verb} ${result.changed} 份。`
    selected.value = new Set()
    batchOpen.value = false
    await load()
  } catch (cause) {
    batchNote.value = (cause as ApiError).message
  } finally {
    batchBusy.value = false
  }
}
let openedId: number | null = null
let latestDetail = 0

const answers = computed(() => {
  const current = detail.value
  if (!current) return []
  return definition.value ? buildAnswerList(definition.value, current.answers, current.path) : rawAnswerList(current.answers)
})

const assignments = computed(() => (detail.value ? describeAssignments(definition.value, detail.value.assignments) : []))
const ending = computed(() => endingLabel(definition.value, detail.value?.ending ?? null))
const canInvalidate = computed(() => detail.value?.state === 'submitted' || detail.value?.state === 'flagged')
const canRestore = computed(() => detail.value?.state === 'invalid')

/** 抽屉开关跟着“打开的是第几份”走；抽屉自己关闭（按钮、Esc、点遮罩）时同样清理状态。 */
const drawerOpen = computed({
  get: () => openNumber.value !== null,
  set: (value) => {
    if (!value) close()
  },
})

function rowNumber(index: number) {
  return (page.value - 1) * PAGE_SIZE + index + 1
}

function stateLabel(value: string) {
  return responseStateLabels[value] ?? value
}

async function load() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  try {
    const result = await listResponses(surveyId, { state: state.value || undefined, page: page.value, pageSize: PAGE_SIZE })
    if (ticket !== latest) return
    list.value = result
  } catch (cause) {
    if (ticket === latest) failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function setState(value: string) {
  state.value = value
  page.value = 1
  selected.value = new Set()
  void load()
}

function goTo(next: number) {
  page.value = next
  void load()
}

async function ensureDefinition() {
  if (definition.value) return
  try {
    definition.value = (await getDraft(surveyId)).definition
    definitionMissing.value = false
  } catch {
    definitionMissing.value = true
  }
}

async function loadDetail(id: number) {
  const ticket = ++latestDetail
  detailLoading.value = true
  detailError.value = ''
  try {
    const [data] = await Promise.all([getResponse(id), ensureDefinition()])
    if (ticket === latestDetail) detail.value = data
  } catch (cause) {
    if (ticket === latestDetail) detailError.value = (cause as ApiError).message
  } finally {
    if (ticket === latestDetail) detailLoading.value = false
  }
}

function open(row: ResponseSummary, index: number) {
  openedId = row.id
  openNumber.value = rowNumber(index)
  detail.value = null
  changeError.value = ''
  void loadDetail(row.id)
}

function close() {
  latestDetail++
  openedId = null
  openNumber.value = null
  detail.value = null
}

function retryDetail() {
  if (openedId !== null) void loadDetail(openedId)
}

async function change(action: (id: number) => Promise<void>) {
  if (!detail.value) return
  const id = detail.value.id
  changing.value = true
  changeError.value = ''
  try {
    await action(id)
    await Promise.all([loadDetail(id), load()])
  } catch (cause) {
    changeError.value = (cause as ApiError).message
  } finally {
    changing.value = false
  }
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <h1>答卷</h1>
        <p class="lead">点击一行查看完整答案、路径和质量标记。</p>
      </div>
      <button type="button" class="button button--ghost sans" @click="exporting = true">导出</button>
    </header>

    <ExportDialog v-model="exporting" :survey-id="surveyId" />

    <div class="filters sans" role="group" aria-label="按状态筛选">
      <button v-for="option in responseStateFilters" :key="option.value" type="button" :aria-pressed="state === option.value" @click="setState(option.value)">{{ option.label }}</button>
    </div>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !list" kind="loading" ripple message="正在读取答卷" />
    <template v-else-if="list">
      <StatusBlock v-if="list.items.length === 0 && state" kind="empty" ripple message="这个状态下没有答卷。">
        <button type="button" class="button button--ink" @click="setState('')">查看全部</button>
      </StatusBlock>
      <StatusBlock v-else-if="list.items.length === 0" kind="empty" ripple message="还没有答卷。发布问卷并分享链接后，答卷会出现在这里。">
        <RouterLink class="button button--ink" :to="{ name: 'survey-distribute', params: route.params }">去投放</RouterLink>
      </StatusBlock>

      <section v-else class="section list" :aria-busy="loading">
        <div class="batch sans" role="group" aria-label="批量操作">
          <template v-if="selected.size">
            <span>已选 <span class="mono">{{ selected.size }}</span> 份</span>
            <button type="button" class="button button--ghost" @click="batchOpen = true">标记无效</button>
            <button type="button" class="button button--ghost" :disabled="batchBusy" @click="runBatch('restore')">恢复</button>
            <button type="button" class="link" @click="selected = new Set()">取消选择</button>
          </template>
          <span v-else class="hint">勾选答卷可以批量标记无效或恢复。</span>
          <button v-if="poorOnPage.length" type="button" class="link" @click="selectPoor">选中本页高度存疑的 {{ poorOnPage.length }} 份</button>
          <span v-if="batchNote" class="note" role="status">{{ batchNote }}</span>
        </div>
        <UiDialog v-model="batchOpen" title="批量标记无效" :close-on-scrim="false">
          <p>把选中的 {{ selected.size }} 份答卷标记为无效？无效答卷不计入统计和导出，随时可以恢复。已经无效或还没完成的会跳过。</p>
          <template #footer>
            <button type="button" class="button button--ghost" data-autofocus @click="batchOpen = false">取消</button>
            <button type="button" class="button button--ink" :disabled="batchBusy" @click="runBatch('invalidate')">标记无效</button>
          </template>
        </UiDialog>

        <div class="scroll" tabindex="0" role="region" aria-label="答卷列表，可横向滚动">
          <table class="sans">
            <thead>
              <tr>
                <th scope="col" class="pick"><input type="checkbox" :checked="allOnPage" aria-label="选中本页全部答卷" @change="togglePage(($event.target as HTMLInputElement).checked)" /></th>
                <th scope="col">序号</th>
                <th scope="col">状态</th>
                <th scope="col">提交时间</th>
                <th scope="col" class="num">用时</th>
                <th scope="col" class="num">版本</th>
                <th scope="col">质量</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(row, index) in list.items" :key="row.id" class="row" @click="open(row, index)">
                <td class="pick" @click.stop><input type="checkbox" :checked="selected.has(row.id)" :aria-label="`选中第 ${rowNumber(index)} 份答卷`" @change="toggleRow(row.id, ($event.target as HTMLInputElement).checked)" /></td>
                <td><button type="button" class="seq mono" :aria-label="`查看第 ${rowNumber(index)} 份答卷`">{{ rowNumber(index) }}</button></td>
                <td><span class="state" :data-state="row.state">{{ stateLabel(row.state) }}</span></td>
                <td class="mono nowrap">{{ formatDateTime(row.submittedAt) }}</td>
                <td class="mono num nowrap">{{ formatDuration(row.durationMs) }}</td>
                <td class="mono num">{{ row.versionNumber === null ? MISSING : `v${row.versionNumber}` }}</td>
                <td class="flags">
                  <span class="grade" :data-level="row.quality?.level ?? 'ok'">{{ qualityLabel(row.quality) }}</span>
                  <span v-if="row.flags.length" class="flag-text">{{ row.flags.map((flag) => flag.message).join('；') }}</span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <div class="pager-wrap">
          <PagerBar :page="page" :page-size="PAGE_SIZE" :total="list.total" @change="goTo" />
        </div>
      </section>
    </template>

    <UiDrawer v-model="drawerOpen" width="36rem">
      <template #title>第 <span class="mono">{{ openNumber }}</span> 份答卷</template>

      <StatusBlock v-if="detailError" kind="error" :message="detailError" @retry="retryDetail" />
      <StatusBlock v-else-if="!detail" kind="loading" ripple message="正在读取这份答卷" />
      <div v-else class="detail">
        <dl class="meta">
          <div><dt>状态</dt><dd><span class="state" :data-state="detail.state">{{ stateLabel(detail.state) }}</span></dd></div>
          <div><dt>开始</dt><dd class="mono">{{ formatDateTime(detail.startedAt) }}</dd></div>
          <div><dt>提交</dt><dd class="mono">{{ formatDateTime(detail.submittedAt) }}</dd></div>
          <div><dt>用时</dt><dd class="mono">{{ formatDuration(detail.durationMs) }}</dd></div>
          <div><dt>版本</dt><dd class="mono">{{ detail.versionNumber === null ? MISSING : `v${detail.versionNumber}` }}</dd></div>
          <div v-if="ending"><dt>结束页</dt><dd>{{ ending }}</dd></div>
        </dl>

        <section>
          <h3>质量</h3>
          <p class="grade-line"><span class="grade" :data-level="detail.quality?.level ?? 'ok'">{{ qualityLabel(detail.quality) }}</span>{{ qualityNote(detail.quality) }}</p>
          <ul v-if="detail.flags.length" class="flag-list">
            <li v-for="flag in detail.flags" :key="flag.code"><span class="mono code">{{ flag.code }}</span>{{ flag.message }}</li>
          </ul>
        </section>

        <section v-if="assignments.length">
          <h3>随机分组</h3>
          <ul class="plain">
            <li v-for="entry in assignments" :key="entry.key"><span class="mono code">{{ entry.name }}</span>{{ entry.value }}</li>
          </ul>
        </section>

        <section>
          <h3>路径</h3>
          <p v-if="detail.path.length" class="path">{{ detail.path.map((id) => blockLabel(definition, id)).join(' → ') }}</p>
          <p v-else class="hint">没有记录路径。</p>
        </section>

        <section>
          <h3>答案</h3>
          <p v-if="definitionMissing" class="error">没有取到问卷定义，下面显示变量名和原始值。</p>
          <p v-if="answers.length === 0" class="hint">这份答卷没有答案。</p>
          <ol class="answers">
            <li v-for="entry in answers" :key="entry.key">
              <p class="question">{{ entry.title }}<span v-if="entry.orphan" class="hint">（当前草稿里没有这道题）</span></p>
              <p v-if="entry.view.kind === 'empty'" class="hint">未作答</p>
              <p v-else-if="entry.view.kind === 'text'" class="answer">{{ entry.view.text }}</p>
              <div v-else-if="entry.view.kind === 'interview'" class="interview">
                <p class="answer">{{ entry.view.text }}</p>
                <dl class="turns">
                  <div v-for="(turn, index) in entry.view.turns" :key="index" class="turn">
                    <dt><AiMark>AI 追问 · <span class="mono">{{ turn.model }}</span></AiMark><span class="turn-question">{{ turn.question }}</span></dt>
                    <dd :class="turn.answer === null ? 'hint' : 'answer'">{{ turn.answer ?? '（跳过）' }}</dd>
                  </div>
                </dl>
              </div>
              <dl v-else class="matrix">
                <div v-for="(line, index) in entry.view.rows" :key="index"><dt>{{ line.label }}</dt><dd>{{ line.value }}</dd></div>
              </dl>
            </li>
          </ol>
        </section>
      </div>

      <template v-if="detail && (canInvalidate || canRestore)" #footer>
        <div class="change">
          <p v-if="changeError" class="error" role="alert">{{ changeError }}</p>
          <span class="hint">标记无效的答卷不计入统计，可以恢复。</span>
          <button v-if="canInvalidate" type="button" class="button button--ghost" :disabled="changing" @click="change(invalidateResponse)">标记无效</button>
          <button v-if="canRestore" type="button" class="button button--ghost" :disabled="changing" @click="change(restoreResponse)">恢复</button>
        </div>
      </template>
    </UiDrawer>
  </div>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位“份”“秒”回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  min-width: 0;
}

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.lead {
  margin-top: var(--space-1);
  color: var(--ink-muted);
}

.filters {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.filters button {
  height: 32px;
  padding: 0 var(--space-3);
  border: 0;
  border-radius: var(--radius);
  background: var(--secondary);
  font-size: var(--text-label);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.filters button[aria-pressed='true'] {
  background: var(--ink);
  color: var(--on-primary);
}

.list {
  min-width: 0;
}

.list {
  transition: opacity var(--dur) var(--ease-out);
}

/* 换状态或翻页时旧列表先变淡，新数据回来再恢复。 */
.list[aria-busy='true'] {
  opacity: 0.6;
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 44rem;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--line);
  text-align: left;
}

th {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

.num {
  text-align: right;
}

.nowrap {
  white-space: nowrap;
}

.row {
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.row:hover {
  background: var(--secondary);
}

.seq {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-label);
  cursor: pointer;
}

.state {
  color: var(--success);
  font-weight: 500;
  white-space: nowrap;
}

.state[data-state='flagged'] {
  color: var(--warning);
}

.state[data-state='invalid'] {
  color: var(--danger);
}

.state[data-state='in_progress'],
.state[data-state='abandoned'] {
  color: var(--ink-muted);
}

.flags {
  max-width: 20rem;
  overflow-wrap: anywhere;
}

/* 质量等级（SEC-07）：正常用弱化的字色，存疑和高度存疑用警示色，高度存疑再加粗。只是标记，不用红色。 */
.grade {
  display: inline-block;
  margin-right: var(--space-2);
  padding: 0 var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--secondary);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  line-height: 1.8;
  white-space: nowrap;
}

.grade[data-level='doubtful'],
.grade[data-level='poor'] {
  color: var(--warning);
}

.grade[data-level='poor'] {
  font-weight: 600;
}

.flag-text {
  color: var(--warning);
}

.grade-line {
  margin: 0 0 var(--space-2);
}

.batch {
  display: flex;
  padding: var(--space-3) var(--space-4) 0;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  font-size: var(--text-label);
}

.batch .hint {
  color: var(--ink-muted);
}

.batch .note {
  color: var(--ink-muted);
}

.link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-label);
  cursor: pointer;
}

.pick {
  width: 2.5rem;
  padding-right: 0;
}

.pager-wrap {
  padding: var(--space-3) var(--space-4);
}

.detail {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  animation: detail-in var(--dur) var(--ease-out) backwards;
}

/* 答卷内容到了以后淡入，替换掉加载状态。 */
@keyframes detail-in {
  from {
    opacity: 0;
  }
}

h3 {
  margin-bottom: var(--space-2);
  font-size: var(--text-sm);
  font-weight: 600;
}

.meta,
.matrix {
  margin: 0;
}

.meta > div,
.matrix > div {
  display: flex;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-1) 0;
  border-bottom: 1px solid var(--line-soft);
}

dt {
  color: var(--ink-muted);
}

dd {
  margin: 0;
  text-align: right;
  overflow-wrap: anywhere;
}

.change {
  display: flex;
  flex: 1;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2) var(--space-3);
}

.change .hint {
  margin-right: auto;
}

.hint {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.error {
  flex-basis: 100%;
  font-size: var(--text-label);
  color: var(--danger);
}

.flag-list,
.plain,
.answers {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  list-style: none;
}

.flag-list li {
  color: var(--warning);
}

.code {
  margin-right: var(--space-2);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.path {
  overflow-wrap: anywhere;
}

.answers {
  gap: var(--space-4);
}

.question {
  font-family: var(--font-serif);
  overflow-wrap: anywhere;
}

.answer {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  color: var(--ink-soft);
  font-weight: 500;
}

/* AI 访谈题的追问记录（AI-13）：用缩进和细线区分，不加底色。 */
.interview,
.turns {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
}

.turn {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding-left: var(--space-3);
  border-left: 2px solid var(--line);
}

.turn dt {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.turn-question {
  font-family: var(--font-serif);
  overflow-wrap: anywhere;
}

.turn dt {
  color: var(--ink);
}

.turn dd {
  margin: 0;
  text-align: left;
  white-space: pre-wrap;
}
</style>
