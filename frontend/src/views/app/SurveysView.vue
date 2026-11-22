<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import AiDraftPanel from '@/ai/AiDraftPanel.vue'
import PagerBar from '@/analysis/PagerBar.vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { formatCount, formatDateTime } from '@/analysis/format'
import { canDeleteSurvey } from '@/analysis/labels'
import type { ApiError } from '@/api/http'
import { createSurvey, deleteSurvey, duplicateSurvey, listSurveys, restoreSurvey, type Page, type PurgeRecord, type SurveyDetail, type SurveySummary } from '@/api/surveys'
import StatePill from '@/components/StatePill.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import ImportSurveyDialog from '@/exchange/ImportSurveyDialog.vue'
import PurgeLog from '@/trash/PurgeLog.vue'
import PurgeSurveyDialog from '@/trash/PurgeSurveyDialog.vue'
import { usePackStore } from '@/stores/packs'
import { stateLabels } from '@/stores/survey'

const PAGE_SIZE = 20
const SEARCH_DELAY = 300

const props = defineProps<{ trashed: boolean }>()
const router = useRouter()
const packs = usePackStore()

const query = ref('')
const state = ref('')
const page = ref(1)
const list = ref<Page<SurveySummary> | null>(null)
const loading = ref(true)
const failure = ref('')
const notice = ref('')
const actionError = ref('')
const busyId = ref<number | null>(null)

const creating = ref(false)
const drafting = ref(false)
const newTitle = ref('')
const newKind = ref('survey')
const createError = ref('')
const createBusy = ref(false)

/** 弹窗退场动画期间还要显示问卷标题，所以开关和对象分开存。 */
const deleting = ref<SurveySummary | null>(null)
const deleteOpen = ref(false)
const deleteError = ref('')

let latest = 0
let searchTimer: ReturnType<typeof setTimeout> | null = null

const filtered = computed(() => query.value.trim() !== '' || state.value !== '')
const stateOptions = Object.entries(stateLabels)

function deleteBlockedReason(survey: SurveySummary): string {
  return canDeleteSurvey(survey.state) ? '' : `${stateLabels[survey.state]}的问卷不能删除，请先结束收集。`
}

async function load() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  try {
    const result = await listSurveys({
      q: query.value.trim() || undefined,
      state: props.trashed ? undefined : state.value || undefined,
      trashed: props.trashed || undefined,
      page: page.value,
      pageSize: PAGE_SIZE,
    })
    if (ticket !== latest) return
    const lastPage = Math.max(1, Math.ceil(result.total / PAGE_SIZE))
    if (result.items.length === 0 && page.value > lastPage) {
      page.value = lastPage
      await load()
      return
    }
    list.value = result
  } catch (cause) {
    if (ticket === latest) failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function reloadFromFirstPage() {
  page.value = 1
  void load()
}

function clearSearchTimer() {
  if (searchTimer !== null) clearTimeout(searchTimer)
  searchTimer = null
}

function onSearchInput() {
  clearSearchTimer()
  searchTimer = setTimeout(reloadFromFirstPage, SEARCH_DELAY)
}

function clearFilters() {
  clearSearchTimer()
  query.value = ''
  state.value = ''
  reloadFromFirstPage()
}

watch(
  () => props.trashed,
  () => {
    list.value = null
    notice.value = ''
    actionError.value = ''
    clearFilters()
  },
)

function goTo(next: number) {
  page.value = next
  void load()
}

function openCreate() {
  newTitle.value = ''
  newKind.value = 'survey'
  createError.value = ''
  creating.value = true
  void packs.ensure()
}

/** AI 起草的内容多，放在抽屉里；从新建弹窗切过来时先关掉弹窗。 */
function openDraft() {
  creating.value = false
  drafting.value = true
}

/** 从 JSON 文件导入（MGT-15），导入后直接去编辑器。 */
const importing = ref(false)

function openImport() {
  creating.value = false
  importing.value = true
}

function onImported(survey: SurveyDetail) {
  void router.push({ name: 'survey-edit', params: { surveyId: survey.id } })
}

async function create() {
  const title = newTitle.value.trim()
  if (!title) {
    createError.value = '请填写问卷标题'
    return
  }
  createBusy.value = true
  createError.value = ''
  try {
    const created = await createSurvey({ title, kind: newKind.value })
    creating.value = false
    void router.push({ name: 'survey-edit', params: { surveyId: created.id } })
  } catch (cause) {
    createError.value = (cause as ApiError).message
  } finally {
    createBusy.value = false
  }
}

async function runRowAction(id: number, action: () => Promise<string>) {
  busyId.value = id
  notice.value = ''
  actionError.value = ''
  try {
    notice.value = await action()
    await load()
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyId.value = null
  }
}

function duplicate(survey: SurveySummary) {
  void runRowAction(survey.id, async () => {
    const copy = await duplicateSurvey(survey.id)
    return `已复制为“${copy.title}”`
  })
}

function restore(survey: SurveySummary) {
  void runRowAction(survey.id, async () => {
    await restoreSurvey(survey.id)
    return `已恢复“${survey.title}”`
  })
}

function askDelete(survey: SurveySummary) {
  deleteError.value = ''
  deleting.value = survey
  deleteOpen.value = true
}

async function confirmDelete() {
  const survey = deleting.value
  if (!survey) return
  busyId.value = survey.id
  deleteError.value = ''
  try {
    await deleteSurvey(survey.id)
    deleteOpen.value = false
    notice.value = `“${survey.title}”已移入回收站`
    actionError.value = ''
    await load()
  } catch (cause) {
    deleteError.value = (cause as ApiError).message
  } finally {
    busyId.value = null
  }
}

/** 彻底删除（MGT-16）：只在回收站里有。删完刷新列表和删除记录。 */
const purging = ref<SurveySummary | null>(null)
const purgeOpen = ref(false)
const purgeLog = ref<InstanceType<typeof PurgeLog> | null>(null)

function askPurge(survey: SurveySummary) {
  purging.value = survey
  purgeOpen.value = true
}

async function onPurged(record: PurgeRecord) {
  notice.value = `“${record.title}”已彻底删除。删除记录在页面下方。`
  actionError.value = ''
  await Promise.all([load(), purgeLog.value?.load()])
}

onMounted(() => {
  void load()
  void packs.ensure()
})
onBeforeUnmount(clearSearchTimer)
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <h1>{{ trashed ? '回收站' : '工作台' }}</h1>
        <p class="lead">{{ trashed ? '移入回收站的问卷可以在这里恢复。' : '管理你的问卷，查看回收情况。' }}</p>
      </div>
      <div v-if="!trashed" class="head-actions">
        <button type="button" class="button button--ghost" @click="openDraft">用 AI 起草</button>
        <button type="button" class="button button--primary" @click="openCreate">新建问卷</button>
      </div>
    </header>

    <div class="filters sans">
      <input v-model="query" type="search" placeholder="按标题搜索" aria-label="按标题搜索" @input="onSearchInput" />
      <select v-if="!trashed" v-model="state" aria-label="按状态筛选" @change="reloadFromFirstPage">
        <option value="">全部状态</option>
        <option v-for="[value, label] in stateOptions" :key="value" :value="value">{{ label }}</option>
      </select>
    </div>

    <p v-if="notice" class="notice sans" role="status">{{ notice }}</p>
    <p v-if="actionError" class="action-error sans" role="alert">{{ actionError }}</p>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !list" kind="loading" />
    <template v-else-if="list">
      <StatusBlock v-if="list.items.length === 0 && filtered" kind="empty" message="没有符合条件的问卷。">
        <button type="button" class="button button--ghost" @click="clearFilters">清除筛选</button>
      </StatusBlock>
      <StatusBlock v-else-if="list.items.length === 0 && trashed" kind="empty" message="回收站是空的。">
        <RouterLink class="button button--ghost" to="/app">返回工作台</RouterLink>
      </StatusBlock>
      <StatusBlock v-else-if="list.items.length === 0" kind="empty" message="还没有问卷，从新建第一份开始。">
        <button type="button" class="button button--ink" @click="openCreate">新建第一份问卷</button>
      </StatusBlock>

      <section v-else class="section list" :aria-busy="loading">
        <div class="scroll" tabindex="0" role="region" aria-label="问卷列表，可横向滚动">
          <table>
            <thead class="sans">
              <tr>
                <th scope="col">问卷</th>
                <th scope="col">状态</th>
                <th scope="col" class="num">答卷</th>
                <th scope="col">更新时间</th>
                <th scope="col">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="survey in list.items" :key="survey.id">
                <td class="title-cell">
                  <RouterLink v-if="!trashed" class="title" :to="{ name: 'survey-overview', params: { surveyId: survey.id } }">{{ survey.title }}</RouterLink>
                  <span v-else class="title">{{ survey.title }}</span>
                  <span class="kind sans">{{ packs.label(survey.kind) }}</span>
                </td>
                <td><StatePill :state="survey.state" /></td>
                <td class="num mono">{{ formatCount(survey.responseCount) }}</td>
                <td class="time mono">{{ formatDateTime(survey.updatedAt) }}</td>
                <td class="sans">
                  <div v-if="trashed" class="actions">
                    <button type="button" class="act" :disabled="busyId === survey.id" @click="restore(survey)">恢复</button>
                    <button type="button" class="act act--danger" :disabled="busyId === survey.id" @click="askPurge(survey)">彻底删除</button>
                  </div>
                  <template v-else>
                    <div class="actions">
                      <RouterLink class="act" :to="{ name: 'survey-overview', params: { surveyId: survey.id } }">进入</RouterLink>
                      <button type="button" class="act" :disabled="busyId === survey.id" @click="duplicate(survey)">复制</button>
                      <button
                        type="button"
                        class="act act--danger"
                        :disabled="!canDeleteSurvey(survey.state) || busyId === survey.id"
                        :title="deleteBlockedReason(survey) || undefined"
                        @click="askDelete(survey)"
                      >
                        删除
                      </button>
                    </div>
                    <p v-if="deleteBlockedReason(survey)" class="blocked">{{ deleteBlockedReason(survey) }}</p>
                  </template>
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

    <UiDialog v-model="creating" title="新建问卷" :close-on-scrim="false">
      <form id="create-survey" class="form" @submit.prevent="create">
        <label class="field">
          <span>问卷标题</span>
          <input v-model="newTitle" type="text" maxlength="200" required data-autofocus />
        </label>
        <fieldset>
          <legend>问卷类型</legend>
          <!-- 类型来自后端注册的场景包（PKG-01），每个包带自己的起始内容。 -->
          <label v-for="pack in packs.packs ?? []" :key="pack.kind" class="kind-option">
            <input v-model="newKind" type="radio" :value="pack.kind" />
            <span><strong>{{ pack.label }}</strong>{{ pack.summary }}</span>
          </label>
          <p v-if="!packs.packs && !packs.failure" class="kind-loading sans">正在读取问卷类型</p>
          <p v-if="packs.failure" class="form-error" role="alert">
            问卷类型没有读取成功：{{ packs.failure }}
            <button type="button" class="act" @click="packs.ensure()">重试</button>
          </p>
        </fieldset>
        <p v-if="createError" class="form-error" role="alert">{{ createError }}</p>
        <p class="switch-mode">还没想好题目？<RouterLink class="act" to="/app/templates" @click="creating = false">从模板开始</RouterLink>，或者<button type="button" class="act" @click="openDraft">改用 AI 起草</button>。已经有问卷文件？<button type="button" class="act" @click="openImport">从 JSON 文件导入</button></p>
      </form>
      <template #footer>
        <button type="button" class="button button--ghost" @click="creating = false">取消</button>
        <button type="submit" form="create-survey" class="button button--ink" :disabled="createBusy || !packs.packs">{{ createBusy ? '创建中' : '创建并编辑' }}</button>
      </template>
    </UiDialog>

    <PurgeLog v-if="trashed" ref="purgeLog" />

    <ImportSurveyDialog v-model="importing" @imported="onImported" />
    <PurgeSurveyDialog v-model="purgeOpen" :survey="purging" @purged="onPurged" />

    <UiDrawer v-model="drafting" title="用 AI 起草问卷" :close-on-scrim="false">
      <AiDraftPanel @cancel="drafting = false" />
    </UiDrawer>

    <UiDialog v-model="deleteOpen" title="移入回收站" :close-on-scrim="false">
      <p>“{{ deleting?.title }}”会移入回收站，之后可以在回收站恢复。</p>
      <p v-if="deleteError" class="form-error" role="alert">{{ deleteError }}</p>
      <template #footer>
        <button type="button" class="button button--ghost" data-autofocus @click="deleteOpen = false">取消</button>
        <button type="button" class="button button--ink" :disabled="busyId === deleting?.id" @click="confirmDelete">移入回收站</button>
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

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-4);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.head-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.lead {
  margin-top: var(--space-1);
  color: var(--ink-muted);
}

.filters {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.filters input,
.filters select,
.field input {
  height: 40px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-size: var(--text-sm);
}

.filters input {
  flex: 1 1 14rem;
  min-width: 0;
  max-width: 24rem;
}

.notice,
.action-error {
  font-size: var(--text-label);
}

.notice {
  color: var(--success);
}

.action-error,
.form-error {
  color: var(--danger);
}

.list {
  min-width: 0;
}

.list {
  transition: opacity var(--dur) var(--ease-out);
}

.list[aria-busy='true'] {
  opacity: 0.6;
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 48rem;
  border-collapse: collapse;
}

th {
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--line);
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
  text-align: left;
  white-space: nowrap;
}

td {
  padding: var(--space-3) var(--space-4);
  border-bottom: 1px solid var(--line);
  vertical-align: middle;
}

tbody tr {
  transition: background-color var(--dur-fast) var(--ease-out);
}

tbody tr:hover {
  background: var(--secondary);
}

.num {
  text-align: right;
}

td.num,
.time {
  font-size: var(--text-sm);
}

.time {
  white-space: nowrap;
}

.title-cell {
  max-width: 24rem;
}

.title {
  display: block;
  color: var(--ink);
  overflow-wrap: anywhere;
}

a.title:hover {
  color: var(--primary-strong);
}

.kind {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.actions {
  display: flex;
  gap: var(--space-3);
}

.act {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-label);
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
}

.act:hover:not(:disabled) {
  text-decoration: underline;
}

.act--danger {
  color: var(--danger);
}

.act:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.blocked {
  margin-top: 2px;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.pager-wrap {
  padding: var(--space-3) var(--space-4);
}

.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-weight: 500;
}

fieldset {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  border: 0;
}

legend {
  padding: 0;
  margin-bottom: var(--space-2);
  font-weight: 500;
}

.kind-option {
  display: flex;
  gap: var(--space-2);
  align-items: flex-start;
  color: var(--ink-muted);
  font-size: var(--text-label);
  cursor: pointer;
}

.kind-option input {
  margin-top: 4px;
}

.kind-option strong {
  display: block;
  color: var(--ink);
  font-size: var(--text-sm);
  font-weight: 500;
}

.kind-loading {
  color: var(--ink-muted);
  font-size: var(--text-label);
}

.switch-mode {
  font-size: var(--text-label);
  color: var(--ink-muted);
}
</style>
