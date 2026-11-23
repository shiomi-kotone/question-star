<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import {
  getPairedPartners,
  getPairedVariables,
  runPaired,
  type AnalysisScope,
  type PairedPartner,
  type PairedResult,
  type PairedVariables,
} from '@/api/analysis'
import type { ApiError } from '@/api/http'
import StatusBlock from './StatusBlock.vue'
import { formatDecimal, formatPValue } from './format'
import { defaultCodeItem, effectText, matchingSummary, nearNote, outcomeSentence, signed, statisticText } from './paired'

/**
 * 前后测追踪（PKG-05）：选同一个人名下的另一份问卷作另一次测量，用匿名配对码对上同一个人，比较两边都有的数值结果。
 * 配对和检验都由后端算（WavePairing、PairedComparison），不经过 AI；选择不保存。
 */
const props = defineProps<{ surveyId: string; scope: AnalysisScope }>()

const MAX = 12
const partners = shallowRef<PairedPartner[]>([])
const partnersFailed = ref('')
const partnerId = ref<number | null>(null)
const role = ref<'post' | 'pre'>('post')
const variables = shallowRef<PairedVariables | null>(null)
const variablesFailed = ref('')
const code = ref('')
const partnerCode = ref('')
const chosen = ref<string[]>([])
const acceptNear = ref(false)
const result = shallowRef<PairedResult | null>(null)
const loading = ref(false)
const failure = ref('')
let latest = 0

const ready = computed(() => partnerId.value !== null && !!code.value && !!partnerCode.value && chosen.value.length > 0)
const hint = computed(() => (result.value ? nearNote(result.value.matching, result.value.acceptNear) : ''))

async function loadPartners() {
  partnersFailed.value = ''
  try {
    partners.value = await getPairedPartners(props.surveyId)
  } catch (cause) {
    partnersFailed.value = (cause as ApiError).message
  }
}

async function loadVariables() {
  variables.value = null
  result.value = null
  variablesFailed.value = ''
  if (partnerId.value === null) return
  try {
    const data = await getPairedVariables(props.surveyId, partnerId.value)
    variables.value = data
    code.value = defaultCodeItem(data.codeItems)
    partnerCode.value = defaultCodeItem(data.partnerCodeItems)
    chosen.value = data.outcomes.slice(0, 5).map((entry) => entry.code)
  } catch (cause) {
    variablesFailed.value = (cause as ApiError).message
  }
}

function toggle(id: string, checked: boolean) {
  if (checked && chosen.value.length >= MAX) return
  chosen.value = checked ? [...chosen.value, id] : chosen.value.filter((entry) => entry !== id)
}

async function run() {
  if (!ready.value || partnerId.value === null) return
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  try {
    const data = await runPaired(props.surveyId, {
      partnerId: partnerId.value,
      role: role.value,
      code: code.value,
      partnerCode: partnerCode.value,
      outcomes: [...chosen.value],
      acceptNear: acceptNear.value,
      excludeFlagged: !!props.scope.excludeFlagged,
    })
    if (ticket === latest) result.value = data
  } catch (cause) {
    if (ticket === latest) failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

watch(partnerId, () => void loadVariables())
watch(
  () => props.scope.excludeFlagged,
  () => {
    if (result.value) void run()
  },
)
onMounted(() => void loadPartners())
</script>

<template>
  <section id="paired-panel" class="panel section" tabindex="-1" aria-labelledby="paired-title">
    <header>
      <h2 id="paired-title">前后测对比</h2>
      <p class="sans">
        同一批人填了两次问卷（比如课程开始和结束时）。两份问卷各放一道“配对码”题，让填写者写一个只有自己知道的码，系统按码对上同一个人，
        再比较两次的数值结果。不用收集姓名学号。
      </p>
    </header>

    <StatusBlock v-if="partnersFailed" kind="error" :message="partnersFailed" @retry="loadPartners" />
    <StatusBlock v-else-if="partners.length === 0" kind="empty" message="你名下还没有另一份已发布的问卷。把另一次测量的问卷发布后，可以在这里配对比较。" />
    <template v-else>
      <div class="pickers sans">
        <div class="row">
          <label>
            <span>另一次测量</span>
            <select v-model="partnerId">
              <option :value="null" disabled>请选择问卷</option>
              <option v-for="partner in partners" :key="partner.id" :value="partner.id">{{ partner.title }}</option>
            </select>
          </label>
          <fieldset class="role">
            <legend>这份问卷是</legend>
            <label class="radio"><input v-model="role" type="radio" value="post" />后测</label>
            <label class="radio"><input v-model="role" type="radio" value="pre" />前测</label>
          </fieldset>
        </div>

        <StatusBlock v-if="variablesFailed" kind="error" :message="variablesFailed" @retry="loadVariables" />
        <template v-else-if="variables">
          <StatusBlock
            v-if="!variables.codeItems.length || !variables.partnerCodeItems.length"
            kind="empty"
            message="两份问卷都要有一道单行文本题作配对码（编辑器里勾选“这是前后测配对码”）。"
          />
          <StatusBlock v-else-if="!variables.outcomes.length" kind="empty" message="两份问卷没有共同的数值结果。要比较的题在两份问卷里要用相同的变量名。" />
          <template v-else>
            <div class="row">
              <label>
                <span>这份问卷的配对码</span>
                <select v-model="code">
                  <option v-for="item in variables.codeItems" :key="item.code" :value="item.code">{{ item.code }} · {{ item.title }}{{ item.tagged ? '（配对码）' : '' }}</option>
                </select>
              </label>
              <label>
                <span>另一份的配对码</span>
                <select v-model="partnerCode">
                  <option v-for="item in variables.partnerCodeItems" :key="item.code" :value="item.code">{{ item.code }} · {{ item.title }}{{ item.tagged ? '（配对码）' : '' }}</option>
                </select>
              </label>
            </div>
            <fieldset class="variables">
              <legend>比较哪些结果（{{ chosen.length }} / {{ MAX }}，两份问卷变量名相同的数值结果）</legend>
              <div class="chips">
                <label v-for="entry in variables.outcomes" :key="entry.code" class="chip" :class="{ on: chosen.includes(entry.code) }">
                  <input type="checkbox" :checked="chosen.includes(entry.code)" :disabled="!chosen.includes(entry.code) && chosen.length >= MAX"
                         @change="toggle(entry.code, ($event.target as HTMLInputElement).checked)" />
                  {{ entry.label }}
                </label>
              </div>
            </fieldset>
            <div class="row run">
              <label class="check"><input v-model="acceptNear" type="checkbox" />采纳近似配对（只差一个字符）</label>
              <button type="button" class="button button--ink" :disabled="!ready || loading" @click="run">{{ loading ? '计算中' : '配对比较' }}</button>
            </div>
          </template>
        </template>
      </div>

      <StatusBlock v-if="failure" kind="error" :message="failure" @retry="run" />
      <div v-else-if="result" class="result raised" :aria-busy="loading">
        <p class="scope sans">
          前测“{{ result.pre.title }}” v{{ result.pre.versionNumber }}（{{ result.pre.responses }} 份）→ 后测“{{ result.post.title }}” v{{ result.post.versionNumber }}（{{ result.post.responses }} 份）
          · {{ result.excludeFlagged ? '已排除可疑答卷' : '含可疑答卷' }}
        </p>
        <p class="sans summary">{{ matchingSummary(result.matching) }}</p>
        <p v-if="hint" class="sans hint">{{ hint }}</p>
        <ul v-if="result.matching.nearCandidates.length" class="near sans" aria-label="只差一个字符的码">
          <li v-for="pair in result.matching.nearCandidates" :key="pair.pre"><span class="mono">{{ pair.pre }}</span> ↔ <span class="mono">{{ pair.post }}</span></li>
        </ul>
        <details v-if="result.matching.unmatchedPre || result.matching.unmatchedPost" class="sans unmatched">
          <summary>没配上的码</summary>
          <p v-if="result.matching.unmatchedPreCodes.length">前测：<span class="mono">{{ result.matching.unmatchedPreCodes.join('、') }}</span></p>
          <p v-if="result.matching.unmatchedPostCodes.length">后测：<span class="mono">{{ result.matching.unmatchedPostCodes.join('、') }}</span></p>
        </details>

        <div class="table-wrap" tabindex="0" role="region" aria-label="配对比较结果，可横向滚动">
          <table class="sans">
            <thead>
              <tr>
                <th scope="col">结果</th>
                <th scope="col" class="num">配对</th>
                <th scope="col" class="num">前测</th>
                <th scope="col" class="num">后测</th>
                <th scope="col" class="num">差值 [95% CI]</th>
                <th scope="col">检验</th>
                <th scope="col" class="num">p（Holm）</th>
                <th scope="col">效应量</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="outcome in result.outcomes" :key="outcome.id" :class="{ significant: outcome.significant }">
                <th scope="row">{{ outcome.label }}</th>
                <td class="mono num">{{ outcome.n }}</td>
                <td class="mono num">{{ formatDecimal(outcome.preMean) }}</td>
                <td class="mono num">{{ formatDecimal(outcome.postMean) }}</td>
                <td class="mono num nowrap">
                  {{ signed(outcome.difference) }}<span v-if="outcome.ciLow !== null" class="ci"> [{{ formatDecimal(outcome.ciLow) }}, {{ formatDecimal(outcome.ciHigh) }}]</span>
                </td>
                <td class="mono nowrap">{{ statisticText(outcome) }}</td>
                <td class="mono num nowrap">{{ formatPValue(outcome.pValue) }}（{{ formatPValue(outcome.pHolm) }}）</td>
                <td class="nowrap">{{ effectText(outcome) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <ul class="sentences sans">
          <li v-for="outcome in result.outcomes" :key="outcome.id">
            {{ outcomeSentence(outcome) }}<span v-for="note in outcome.notes" :key="note" class="note">{{ note }}</span>
          </li>
        </ul>
        <p class="caveat sans">差值是后测减前测，只用两次都答了这一项的配对。前后差异不等于干预的效果：没有对照组时，时间推移、练习效应、回归均值都可能带来变化。</p>
      </div>
    </template>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
}

h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

header p {
  margin-top: var(--space-1);
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.pickers {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.row {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-3) var(--space-4);
}

.row > label {
  display: flex;
  flex: 1 1 14rem;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

select {
  min-height: 36px;
  max-width: 100%;
  padding: var(--space-1) 10px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-weight: 400;
}

fieldset {
  margin: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}

legend {
  margin-bottom: var(--space-1);
  padding: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

.role {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
}

.role legend {
  width: 100%;
}

.radio,
.check {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  font-size: var(--text-label);
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-2);
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  max-width: 100%;
  padding: 2px var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  font-size: var(--text-label);
  cursor: pointer;
  overflow-wrap: anywhere;
}

.chip:hover {
  background: var(--secondary);
}

.chip.on {
  border-color: var(--ink);
}

.run {
  justify-content: space-between;
}

.result {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-4);
}

.scope,
.caveat,
.unmatched,
.near {
  margin: 0;
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.summary {
  margin: 0;
  font-size: var(--text-sm);
}

.hint {
  margin: 0;
  color: var(--warning);
  font-size: var(--text-sm);
}

.near {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-4);
  padding: 0;
  list-style: none;
}

.unmatched summary {
  cursor: pointer;
}

.unmatched p {
  margin: var(--space-1) 0 0;
  overflow-wrap: anywhere;
}

.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.table-wrap {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 42rem;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--line);
  text-align: left;
}

thead th {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

tbody th {
  font-weight: 500;
  overflow-wrap: anywhere;
}

.num {
  text-align: right;
}

.nowrap {
  white-space: nowrap;
}

.ci {
  color: var(--ink-muted);
}

tr.significant th {
  color: var(--primary-strong);
}

.sentences {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding-left: 1.2em;
  font-size: var(--text-sm);
}

.note {
  margin-left: var(--space-2);
  color: var(--ink-muted);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }
}
</style>
