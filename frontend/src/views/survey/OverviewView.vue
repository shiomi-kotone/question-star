<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import EventFeed from '@/analysis/EventFeed.vue'
import FillLink from '@/analysis/FillLink.vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import TrendChart from '@/analysis/TrendChart.vue'
import { formatCount, formatDuration, formatPercent } from '@/analysis/format'
import { actionLabels, surveyStateNotes } from '@/analysis/labels'
import { getOverview, getTrend, type SurveyOverview, type TrendDay } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import { changeSurveyState, downloadSurveyFile, getDraft, listVersions, rollbackVersion, type LifecycleAction, type VersionKey, type VersionSummary } from '@/api/surveys'
import StatePill from '@/components/StatePill.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { useEditorStore } from '@/stores/editor'
import VersionCompare from '@/versions/VersionCompare.vue'
import { checkTemplate, saveTemplate, type TemplateCheck } from '@/api/templates'
import { checkSummary, factLine } from '@/templates/facts'
import { useSurveyStore } from '@/stores/survey'

const route = useRoute()
const router = useRouter()
const editor = useEditorStore()
const store = useSurveyStore()
const surveyId = String(route.params.surveyId)

const overview = shallowRef<SurveyOverview | null>(null)
const versions = shallowRef<VersionSummary[]>([])
const loading = ref(true)
const failure = ref('')
const busy = ref(false)
const actionError = ref('')
const TREND_DAYS = 30
const trend = shallowRef<TrendDay[] | null>(null)
const trendError = ref('')
const feed = ref<InstanceType<typeof EventFeed> | null>(null)

const survey = computed(() => store.current)
const isDraft = computed(() => survey.value?.state === 'draft')
const actions = computed(() => (survey.value?.actions ?? []).filter((action): action is LifecycleAction => action !== 'publish'))

const isEmpty = computed(() => {
  const data = overview.value
  return data !== null && data.started + data.invalid + data.withdrawn === 0
})

/**
 * 和水流页的数字同名同口径（后端用同一套分类规则）。“开始”写在完成率下面，
 * 能看出完成率怎么来的，也凑成六格，宽屏一行、窄屏两三行都排得齐。
 */
const counts = computed(() => {
  const data = overview.value
  if (!data) return []
  const completed = data.submitted + data.flagged
  return [
    { label: '完成', value: formatCount(completed), hint: data.flagged > 0 ? `其中可疑 ${formatCount(data.flagged)}` : '' },
    { label: '拒绝知情同意', value: formatCount(data.declined), hint: data.screened > 0 ? `另有配额已满 ${formatCount(data.screened)}` : '' },
    { label: '流失', value: formatCount(data.dropped), danger: data.dropped > 0 },
    { label: '填写中', value: formatCount(data.active), hint: `${data.activeWindowMinutes} 分钟内还有动作` },
    { label: '完成率', value: formatPercent(data.completionRate), hint: `完成 ${formatCount(completed)} / 开始 ${formatCount(data.started)}` },
    { label: '中位用时', value: formatDuration(data.medianDurationMs) },
  ]
})

/** 统计块里数字用大号等宽字，“分”“秒”这类中文单位用小号无衬线，否则“2 分 57 秒”在六格一行时放不下。 */
function valueParts(value: string): Array<{ text: string; unit: boolean }> {
  return value
    .split(/\s*([一-鿿]+)\s*/)
    .map((text, index) => ({ text, unit: index % 2 === 1 }))
    .filter((part) => part.text !== '')
}

/** 不算开始的答卷单独说一句。 */
const excluded = computed(() => {
  const data = overview.value
  if (!data) return ''
  const parts = [data.invalid > 0 && `${formatCount(data.invalid)} 份已标记为无效`, data.withdrawn > 0 && `${formatCount(data.withdrawn)} 份已被填写者撤回`].filter(Boolean)
  return parts.length ? `另有 ${parts.join('，')}，不计入统计。` : ''
})

function formatTime(value: string) {
  return new Date(value).toLocaleString('zh-CN', { hour12: false })
}

/** 趋势单独加载，失败只影响这一块，不挡住上面的数字。 */
async function loadTrend() {
  trendError.value = ''
  try {
    trend.value = await getTrend(surveyId, TREND_DAYS)
  } catch (cause) {
    trendError.value = (cause as ApiError).message
  }
}

async function load() {
  void loadTrend()
  loading.value = true
  failure.value = ''
  try {
    ;[overview.value, versions.value] = await Promise.all([getOverview(surveyId), listVersions(surveyId)])
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

async function run(action: LifecycleAction) {
  busy.value = true
  actionError.value = ''
  try {
    store.replace(await changeSurveyState(surveyId, action))
    void feed.value?.reload()
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}

/** 版本对比（MGT-10）：抽屉里任选两个版本，草稿也算。 */
const compareOpen = ref(false)
const compareFrom = ref<VersionKey>('published')
const compareTo = ref<VersionKey>('draft')

function openCompare(from: VersionKey, to: VersionKey) {
  compareFrom.value = from
  compareTo.value = to
  compareOpen.value = true
}

/** 和上一版对比；第一版没有上一版，就和草稿比。 */
function compareWithPrevious(version: VersionSummary) {
  const previous = versions.value.find((candidate) => candidate.number === version.number - 1)
  if (previous) openCompare(previous.number, version.number)
  else openCompare(version.number, 'draft')
}

/** 版本回滚（MGT-11）：把发布版本的内容恢复成草稿。发布版本和答卷都不动。 */
const rollbackTarget = shallowRef<VersionSummary | null>(null)
const rollbackOpen = ref(false)
const rollbackBusy = ref(false)
const rollbackError = ref('')

function askRollback(version: VersionSummary) {
  rollbackTarget.value = version
  rollbackError.value = ''
  rollbackOpen.value = true
}

async function confirmRollback() {
  const target = rollbackTarget.value
  if (!target) return
  rollbackBusy.value = true
  rollbackError.value = ''
  try {
    // 编辑器里可能还有没保存的修改，先存上再按最新的修订号恢复。
    if (editor.surveyId === surveyId) await editor.flush()
    const draft = await getDraft(surveyId)
    await rollbackVersion(surveyId, target.number, draft.revision)
    await editor.load(surveyId)
    rollbackOpen.value = false
    void router.push({ name: 'survey-edit', params: route.params })
  } catch (cause) {
    rollbackError.value = (cause as ApiError).message
  } finally {
    rollbackBusy.value = false
  }
}

/** 存为模板（MGT-14）：先检查会去掉什么、有没有个人信息，再存。 */
const templateOpen = ref(false)
const templateName = ref('')
const templateDescription = ref('')
const templateSource = ref<'draft' | 'published'>('draft')
const templateShared = ref(false)
const templateCheck = shallowRef<TemplateCheck | null>(null)
const templateError = ref('')
const templateBusy = ref(false)
const templateSaved = ref('')

function openTemplate() {
  templateName.value = survey.value?.title ?? ''
  templateDescription.value = ''
  templateSource.value = survey.value?.publishedVersion != null ? 'published' : 'draft'
  templateShared.value = false
  templateSaved.value = ''
  templateOpen.value = true
  void runTemplateCheck()
}

function templateRequest() {
  return { name: templateName.value.trim() || (survey.value?.title ?? ''), description: templateDescription.value.trim() || undefined,
    source: templateSource.value, shared: templateShared.value }
}

async function runTemplateCheck() {
  templateCheck.value = null
  templateError.value = ''
  try {
    templateCheck.value = await checkTemplate(surveyId, templateRequest())
  } catch (cause) {
    templateError.value = (cause as ApiError).message
  }
}

async function confirmTemplate() {
  templateBusy.value = true
  templateError.value = ''
  try {
    const saved = await saveTemplate(surveyId, templateRequest())
    templateSaved.value = saved.name
  } catch (cause) {
    templateError.value = (cause as ApiError).message
  } finally {
    templateBusy.value = false
  }
}

/** 导出 JSON（MGT-15）：当前发布版或草稿；历史版本在版本历史里单独导出。 */
const exportOpen = ref(false)
const exportSource = ref<'draft' | 'published'>('draft')
const exportError = ref('')
const exportBusy = ref(false)

function openExport() {
  exportSource.value = survey.value?.publishedVersion != null ? 'published' : 'draft'
  exportError.value = ''
  exportOpen.value = true
}

async function confirmExport() {
  exportBusy.value = true
  exportError.value = ''
  try {
    await downloadSurveyFile(surveyId, exportSource.value)
    exportOpen.value = false
  } catch (cause) {
    exportError.value = (cause as ApiError).message
  } finally {
    exportBusy.value = false
  }
}

async function exportVersion(version: VersionSummary) {
  actionError.value = ''
  try {
    await downloadSurveyFile(surveyId, version.number)
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  }
}

onMounted(() => void load())
</script>

<template>
  <div v-if="survey" class="page">
    <header>
      <h1>概览</h1>
    </header>

    <section class="section status" aria-label="问卷状态">
      <div class="status-line">
        <StatePill :state="survey.state" />
        <span class="sans note">{{ surveyStateNotes[survey.state] }}</span>
        <span v-if="survey.publishedVersion !== null" class="sans note">当前版本 <span class="mono">v{{ survey.publishedVersion }}</span></span>
      </div>

      <div v-if="isDraft" class="guide sans">
        <p>先把题目编辑好，通过编译检查后就能发布，发布后会生成填写链接。</p>
        <div class="buttons">
          <RouterLink class="button button--primary" :to="{ name: 'survey-edit', params: route.params }">去编辑和发布</RouterLink>
          <RouterLink class="button button--ghost" :to="{ name: 'survey-preview', params: route.params }">预览</RouterLink>
        </div>
      </div>

      <FillLink v-if="survey.fillCode && !isDraft" :code="survey.fillCode" />

      <div class="buttons sans">
        <button v-for="action in actions" :key="action" type="button" class="button button--ghost" :disabled="busy" @click="run(action)">{{ actionLabels[action] }}</button>
        <button type="button" class="button button--ghost" @click="openTemplate">存为模板</button>
        <button type="button" class="button button--ghost" @click="openExport">导出 JSON</button>
      </div>
      <p v-if="actionError" class="error sans" role="alert">{{ actionError }}</p>
    </section>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading" kind="loading" />
    <StatusBlock
      v-else-if="isEmpty"
      kind="empty"
      :message="isDraft ? '发布后，这里会显示回收数字。' : '还没有答卷。把填写链接发出去，这里会显示回收数字。'"
    />
    <template v-else-if="overview">
      <section class="section stats" aria-label="回收概况">
        <div v-for="count in counts" :key="count.label" class="stat">
          <p class="value mono" :class="{ danger: count.danger }">
            <template v-for="(part, index) in valueParts(count.value)" :key="index">
              <span v-if="part.unit" class="unit sans">{{ part.text }}</span>
              <template v-else>{{ part.text }}</template>
            </template>
          </p>
          <p class="label sans">{{ count.label }}</p>
          <p v-if="count.hint" class="hint sans">{{ count.hint }}</p>
        </div>
      </section>
      <p class="note sans">
        全部版本合计，不含测试答卷。分类和<RouterLink :to="{ name: 'survey-stream', params: route.params }">水流</RouterLink>页相同；水流页按单个版本统计，只有一个版本时两边数字一致。
        <template v-if="excluded">{{ excluded }}</template>
      </p>

      <section class="section trend" aria-labelledby="trend-title">
        <h2 id="trend-title">回收趋势</h2>
        <p class="note sans">每天开始和完成的答卷数，最近 {{ TREND_DAYS }} 天，口径同上。开始按开始时间计，完成按提交时间计。</p>
        <StatusBlock v-if="trendError" kind="error" :message="trendError" @retry="loadTrend" />
        <StatusBlock v-else-if="!trend" kind="loading" />
        <template v-else-if="trend.length">
          <p v-if="trend.length < 2" class="note sans">答卷目前都在同一天，再过几天才看得出趋势。</p>
          <TrendChart :days="trend" />
        </template>
        <p v-else class="note sans">还没有计入统计的答卷。</p>
      </section>
    </template>

    <section v-if="versions.length" class="section versions sans" aria-label="版本历史">
      <div class="versions-head">
        <h2>版本历史</h2>
        <button type="button" class="act" @click="openCompare(survey.publishedVersion ?? versions[0].number, 'draft')">草稿改了什么</button>
      </div>
      <p class="note">每次发布都保存一份不可变的版本，答卷绑定填写时的版本。对比时按“新旧答卷还能不能放在一起分析”给改动分级。</p>
      <div v-for="version in versions" :key="version.id" class="version">
        <span class="mono">v{{ version.number }}</span>
        <span>{{ formatTime(version.publishedAt) }}</span>
        <span class="mono count">{{ formatCount(version.responseCount) }} 份答卷</span>
        <span class="version-actions">
          <button type="button" class="act" @click="compareWithPrevious(version)">{{ version.number > 1 ? '和上一版对比' : '和草稿对比' }}</button>
          <button type="button" class="act" @click="askRollback(version)">恢复为草稿</button>
          <button type="button" class="act" @click="exportVersion(version)">导出</button>
        </span>
      </div>
    </section>

    <EventFeed ref="feed" :survey-id="surveyId" />

    <UiDialog v-model="templateOpen" title="存为模板" :close-on-scrim="false">
      <div v-if="templateSaved" class="template-done sans">
        <p>已存为模板“{{ templateSaved }}”。{{ templateShared ? '所有登录的用户都能在模板中心看到它。' : '只有你能看到它，可以在模板中心改成共享。' }}</p>
        <RouterLink class="button button--ink" to="/app/templates">去模板中心</RouterLink>
      </div>
      <form v-else id="save-template" class="template-form sans" @submit.prevent="confirmTemplate">
        <label class="field">
          <span>模板名称</span>
          <input v-model="templateName" type="text" maxlength="100" required data-autofocus />
        </label>
        <label class="field">
          <span>说明（选填）</span>
          <textarea v-model="templateDescription" rows="2" maxlength="500" placeholder="这个模板适合什么场景" />
        </label>
        <fieldset class="field">
          <legend>用哪个版本</legend>
          <label class="choice"><input v-model="templateSource" type="radio" value="published" :disabled="survey.publishedVersion === null" @change="runTemplateCheck" /> 当前发布的版本<template v-if="survey.publishedVersion !== null"> v{{ survey.publishedVersion }}</template></label>
          <label class="choice"><input v-model="templateSource" type="radio" value="draft" @change="runTemplateCheck" /> 草稿</label>
        </fieldset>
        <label class="choice"><input v-model="templateShared" type="checkbox" /> 共享给所有登录的用户</label>
        <div class="template-check" aria-live="polite">
          <p v-if="!templateCheck && !templateError" class="note">正在检查…</p>
          <template v-else-if="templateCheck">
            <p>{{ checkSummary(templateCheck.report.removed, templateCheck.report.findings) }}</p>
            <ul v-if="templateCheck.report.removed.length" class="list">
              <li v-for="entry in templateCheck.report.removed" :key="entry">去掉{{ entry }}</li>
            </ul>
            <ul v-if="templateCheck.report.findings.length" class="list findings">
              <li v-for="(finding, index) in templateCheck.report.findings" :key="index">{{ finding.where }}有{{ finding.kind }} <span class="mono">{{ finding.masked }}</span></li>
            </ul>
            <p v-if="templateCheck.report.findings.length" class="note">个人信息不会自动删除。确实不该留在模板里的，先回编辑器改掉再存。</p>
            <p class="note mono">{{ factLine(templateCheck.facts) }}<template v-if="templateCheck.facts.scales.length"> · {{ templateCheck.facts.scales.join('、') }}</template></p>
            <p v-if="templateCheck.facts.errors" class="error" role="alert">这个版本还有 {{ templateCheck.facts.errors }} 个错误，不能存为模板。</p>
          </template>
        </div>
        <p v-if="templateError" class="error" role="alert">{{ templateError }}</p>
      </form>
      <template v-if="!templateSaved" #footer>
        <button type="button" class="button button--ghost" @click="templateOpen = false">取消</button>
        <button type="submit" form="save-template" class="button button--ink" :disabled="templateBusy || !templateCheck || templateCheck.facts.errors > 0">{{ templateBusy ? '保存中' : '存为模板' }}</button>
      </template>
    </UiDialog>

    <UiDialog v-model="exportOpen" title="导出 JSON" :close-on-scrim="false">
      <form id="export-file" class="template-form sans" @submit.prevent="confirmExport">
        <p>文件里是问卷定义：题目、逻辑、研究设计和量表来源，附带校验和，导入时能看出导出后有没有被改过。不含答卷和投放链接。</p>
        <fieldset class="field">
          <legend>导出哪个版本</legend>
          <label class="choice"><input v-model="exportSource" type="radio" value="published" :disabled="survey.publishedVersion === null" /> 当前发布的版本<template v-if="survey.publishedVersion !== null"> v{{ survey.publishedVersion }}</template></label>
          <label class="choice"><input v-model="exportSource" type="radio" value="draft" /> 草稿</label>
        </fieldset>
        <p class="note">更早的版本在版本历史里单独导出。导入时到工作台点“新建问卷”，选“从 JSON 文件导入”。</p>
        <p v-if="exportError" class="error" role="alert">{{ exportError }}</p>
      </form>
      <template #footer>
        <button type="button" class="button button--ghost" @click="exportOpen = false">取消</button>
        <button type="submit" form="export-file" class="button button--ink" :disabled="exportBusy" data-autofocus>{{ exportBusy ? '导出中' : '下载文件' }}</button>
      </template>
    </UiDialog>

    <UiDrawer v-model="compareOpen" title="版本对比">
      <VersionCompare :survey-id="surveyId" :versions="versions" :from="compareFrom" :to="compareTo" />
    </UiDrawer>

    <UiDialog v-model="rollbackOpen" title="恢复为草稿" :close-on-scrim="false">
      <p>草稿会换成 v{{ rollbackTarget?.number }} 的内容，当前草稿里还没发布的修改会被覆盖。</p>
      <p class="note">已发布的版本和答卷都不受影响；恢复后需要再次发布才生效。</p>
      <p v-if="rollbackError" class="error sans" role="alert">{{ rollbackError }}</p>
      <template #footer>
        <button type="button" class="button button--ghost" data-autofocus @click="rollbackOpen = false">取消</button>
        <button type="button" class="button button--ink" :disabled="rollbackBusy" @click="confirmRollback">{{ rollbackBusy ? '恢复中' : '恢复并去编辑' }}</button>
      </template>
    </UiDialog>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  min-width: 0;
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.status {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding: var(--space-6);
}

.status-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
}

.note {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.guide {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.buttons {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.error {
  font-size: var(--text-label);
  color: var(--danger);
}

/* 六格：宽屏一行，中等宽度两行三格，手机三行两格，不留单独一格。 */
.stats {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  overflow: hidden;
}

@media (max-width: 1199px) {
  .stats {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 599px) {
  .stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.stat {
  padding: var(--space-5) var(--space-6);
  margin: 0 -1px -1px 0;
  border-right: 1px solid var(--line);
  border-bottom: 1px solid var(--line);
}

.value {
  font-size: var(--text-h2);
  font-weight: 700;
  line-height: 1.2;
  white-space: nowrap;
}

.label {
  margin-top: var(--space-1);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.hint {
  margin-top: 2px;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.value.danger {
  color: var(--danger);
}

.unit {
  margin: 0 var(--space-1);
  font-size: var(--text-sm);
  font-weight: 500;
}

.unit:last-child {
  margin-right: 0;
}

.note a {
  color: var(--primary);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.trend {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-5) var(--space-6);
}

.trend h2 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

.versions {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-5) var(--space-6);
  font-size: var(--text-sm);
}

.versions h2 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

.version {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-4);
  padding-top: var(--space-2);
  border-top: 1px solid var(--line);
}

.version .count {
  margin-left: auto;
  color: var(--ink-muted);
}

.template-form,
.template-done {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.template-form .field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  border: 0;
  font-weight: 500;
}

.template-form legend {
  padding: 0;
  margin-bottom: var(--space-1);
}

.choice {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-weight: 400;
}

.template-check {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
  font-size: var(--text-sm);
}

.template-check .list {
  margin: 0;
  padding-left: 1.2em;
}

.template-check .findings li::marker {
  color: var(--warning);
}

.template-done .button {
  align-self: flex-start;
}

.versions-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-2);
}

.version-actions {
  display: flex;
  gap: var(--space-3);
}

.act {
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary);
  font: inherit;
  font-size: var(--text-label);
  cursor: pointer;
}

.act:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

@media (max-width: 640px) {
  .status {
    padding: var(--space-4);
  }

  .stat {
    padding: var(--space-4);
  }

  .trend {
    padding: var(--space-4);
  }

  .value {
    font-size: var(--text-h3);
  }
}
</style>
