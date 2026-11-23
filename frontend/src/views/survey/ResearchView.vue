<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import FrameworkClassify from '@/ai/FrameworkClassify.vue'
import { getPlanVariables, type PlanVariables } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import PlanEditor from '@/plan/PlanEditor.vue'
import { allItems, nextId } from '@/editor/operations'
import { useEditorStore } from '@/stores/editor'
import type { Item, PlannedAnalysis, ResearchQuestion } from '@/protocol/survey'

/** 研究问题（RES-01～03）：先写下要回答的问题，再看每道题有没有对应的问题。计划分析见 RES-06。 */
const route = useRoute()
const store = useEditorStore()
const surveyId = String(route.params.surveyId)
const failure = ref('')

const definition = computed(() => store.definition)
const questions = computed(() => definition.value?.researchQuestions ?? [])
const items = computed(() => (definition.value ? allItems(definition.value).filter((item) => item.code) : []))
const isResearch = computed(() => definition.value?.meta.kind === 'research')
/** 计划分析的可选变量按服务器上的草稿算，自动保存、重新检查后刷新。 */
const planVariables = shallowRef<PlanVariables | null>(null)

async function loadPlanVariables() {
  try {
    planVariables.value = await getPlanVariables(surveyId)
  } catch {
    planVariables.value = null
  }
}

function planWarnings(question: ResearchQuestion): string[] {
  return (store.report?.diagnostics ?? [])
    .filter((entry) => entry.code === 'RES-06' && entry.location.kind === 'rq' && entry.location.id === question.id)
    .map((entry) => entry.message)
}

function setAnalyses(id: string, analyses: PlannedAnalysis[]) {
  store.mutate((draft) => {
    const question = draft.researchQuestions?.find((candidate) => candidate.id === id)
    if (!question) return
    if (analyses.length) question.analyses = analyses
    else delete question.analyses
  })
}

watch(() => store.report, () => void loadPlanVariables())

function itemsOf(question: ResearchQuestion): Item[] {
  return items.value.filter((item) => item.rq?.includes(question.id))
}

const orphans = computed(() => {
  const flagged = new Set((store.report?.diagnostics ?? []).filter((entry) => entry.code === 'RES-03' && entry.location.kind === 'item').map((entry) => entry.location.id))
  return items.value.filter((item) => flagged.has(item.id))
})

function addQuestion() {
  store.mutate((draft) => {
    const list = draft.researchQuestions ?? []
    draft.researchQuestions = [...list, { id: nextId('rq', list.map((question) => question.id)), text: '' }]
  })
}

function updateQuestion(id: string, patch: Partial<ResearchQuestion>) {
  store.mutate((draft) => {
    const question = draft.researchQuestions?.find((candidate) => candidate.id === id)
    if (!question) return
    Object.assign(question, patch)
    if (patch.analysisPlan === '') delete question.analysisPlan
  }, `rq:${id}`)
}

function removeQuestion(id: string) {
  store.mutate((draft) => {
    draft.researchQuestions = (draft.researchQuestions ?? []).filter((question) => question.id !== id)
    if (draft.researchQuestions.length === 0) delete draft.researchQuestions
    allItems(draft).forEach((item) => {
      if (!item.rq) return
      item.rq = item.rq.filter((value) => value !== id)
      if (item.rq.length === 0) delete item.rq
    })
  })
}

function toggle(item: Item, questionId: string, checked: boolean) {
  store.mutate((draft) => {
    const target = allItems(draft).find((candidate) => candidate.id === item.id)
    if (!target) return
    const list = new Set(target.rq ?? [])
    if (checked) list.add(questionId)
    else list.delete(questionId)
    if (list.size > 0) target.rq = [...list]
    else delete target.rq
  })
}

function makeResearch() {
  store.mutate((draft) => {
    draft.meta.kind = 'research'
  })
}

onMounted(async () => {
  try {
    if (store.surveyId !== surveyId || !store.definition) await store.load(surveyId)
    else await store.runCheck()
    void loadPlanVariables()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
})

onBeforeUnmount(() => void store.flush())
</script>

<template>
  <p v-if="failure" class="failure sans" role="alert">{{ failure }}</p>
  <div v-if="definition" class="research">
    <header>
      <h1>研究问题</h1>
      <p class="lead sans">先写下这份问卷要回答什么，再逐题对照。答不了任何研究问题的题，也许不该问。</p>
    </header>

    <div v-if="!isResearch" class="section banner sans">
      <span>这份问卷是普通调查，不做研究问题检查。</span>
      <button type="button" class="button button--ghost" @click="makeResearch">改成研究问卷</button>
    </div>

    <section class="section list" aria-label="研究问题">
      <article v-for="(question, index) in questions" :key="question.id" class="raised card">
        <div class="head sans">
          <span class="tag">研究问题 {{ index + 1 }}</span>
          <span class="count" :data-empty="itemsOf(question).length === 0">{{ itemsOf(question).length === 0 ? '还没有题目' : `${itemsOf(question).length} 道题` }}</span>
          <button type="button" class="link" @click="removeQuestion(question.id)">删除</button>
        </div>
        <label class="field sans">
          <span>问题</span>
          <textarea rows="2" :value="question.text" placeholder="例如：不同年级的同学对 AI 的依赖程度是否不同？" @input="updateQuestion(question.id, { text: ($event.target as HTMLTextAreaElement).value })" />
        </label>
        <label class="field sans">
          <span>打算怎么分析</span>
          <input :value="question.analysisPlan ?? ''" placeholder="预先写下分析方法，避免看到数据后才决定" @input="updateQuestion(question.id, { analysisPlan: ($event.target as HTMLInputElement).value })" />
        </label>
        <PlanEditor
          :analyses="question.analyses ?? []"
          :variables="planVariables"
          :warnings="planWarnings(question)"
          :question-label="question.text || `研究问题 ${index + 1}`"
          @change="setAnalyses(question.id, $event)"
        />
      </article>
      <button type="button" class="add sans" @click="addQuestion">添加研究问题</button>
    </section>

    <section v-if="questions.length && items.length">
      <h2>题目对照</h2>
      <p v-if="orphans.length" class="warning sans">{{ orphans.length }} 道题没有对应研究问题：{{ orphans.map((item) => item.code).join('、') }}</p>
      <div class="section table-wrap sans">
        <table>
          <thead>
            <tr>
              <th scope="col">题目</th>
              <th v-for="(question, index) in questions" :key="question.id" scope="col" :title="question.text">问题 {{ index + 1 }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in items" :key="item.id">
              <th scope="row">{{ item.title || item.code }}</th>
              <td v-for="question in questions" :key="question.id">
                <input type="checkbox" :aria-label="`${item.code} 对应 ${question.text}`" :checked="item.rq?.includes(question.id)" @change="toggle(item, question.id, ($event.target as HTMLInputElement).checked)" />
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <FrameworkClassify :survey-id="surveyId" />
  </div>
</template>

<style scoped>
.research {
  display: flex;
  flex-direction: column;
  gap: var(--space-6);
}

h1 {
  font-size: var(--text-h2);
  line-height: 1.25;
}

h2 {
  margin-bottom: var(--space-3);
  font-size: var(--text-h3);
}

.lead {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-4);
  font-size: var(--text-sm);
}

.list {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
}

.card {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
}

.head {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  font-size: var(--text-label);
}

.tag {
  font-weight: 500;
  color: var(--primary-strong);
}

.count {
  flex: 1;
  color: var(--ink-muted);
}

.count[data-empty='true'] {
  color: var(--warning);
}

.link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--danger);
  cursor: pointer;
}

.link:hover {
  text-decoration: underline;
}

.field {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: var(--text-label);
}

.field > span {
  font-weight: 500;
}

input:not([type='checkbox']),
textarea {
  width: 100%;
  min-height: 36px;
  padding: var(--space-2);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-sm);
  resize: vertical;
}

.add {
  min-height: 40px;
  border: 1px dashed var(--ink-muted);
  border-radius: var(--radius);
  background: transparent;
  font-size: var(--text-sm);
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.add:hover {
  background: var(--secondary);
}

.warning {
  margin-bottom: var(--space-3);
  font-size: var(--text-sm);
  color: var(--warning);
}

.table-wrap {
  overflow-x: auto;
}

tbody tr {
  transition: background-color var(--dur-fast) var(--ease-out);
}

tbody tr:hover {
  background: var(--secondary);
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--line);
  text-align: center;
  font-weight: 400;
  white-space: nowrap;
}

thead th {
  font-weight: 500;
}

/* 题目列是文字，表头和内容一样靠左。 */
thead th:first-child {
  text-align: left;
}

tbody th {
  max-width: 28rem;
  overflow: hidden;
  text-align: left;
  text-overflow: ellipsis;
}

tr:last-child th,
tr:last-child td {
  border-bottom: 0;
}

.failure {
  color: var(--danger);
}
</style>
