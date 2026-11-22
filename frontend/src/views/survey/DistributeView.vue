<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import FillLink from '@/analysis/FillLink.vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import {
  createDistribution,
  listDistributions,
  pauseDistribution,
  resumeDistribution,
  type Distribution,
} from '@/api/distributions'
import type { ApiError } from '@/api/http'
import { getSurvey } from '@/api/surveys'
import UiDialog from '@/components/ui/UiDialog.vue'
import QrDialog from '@/distribution/QrDialog.vue'
import SettingsDrawer from '@/distribution/SettingsDrawer.vue'
import { quotaText, scheduleText, statusLabels, statusTone, toggleAction } from '@/distribution/labels'
import { useSurveyStore } from '@/stores/survey'

/** 投放页（P-35，DST-01～08）：一份问卷多个链接，各有起止时间、上限、暂停、密码和重复限制。 */
const route = useRoute()
const store = useSurveyStore()
const surveyId = String(route.params.surveyId)

const loading = ref(true)
const failure = ref('')
const links = ref<Distribution[]>([])
const actionError = ref('')
const busyId = ref<number | null>(null)

const creating = ref(false)
const newName = ref('')
const createError = ref('')
const createBusy = ref(false)

const settingsOpen = ref(false)
const qrOpen = ref(false)
const selected = ref<Distribution | null>(null)

const survey = computed(() => store.current)
const published = computed(() => survey.value !== null && survey.value.state !== 'draft' && Boolean(survey.value.fillCode))

/** 进入时重新取一次状态，别处刚发布或暂停的结果才不会显示旧的。 */
async function load() {
  loading.value = true
  failure.value = ''
  try {
    store.replace(await getSurvey(surveyId))
    links.value = published.value ? await listDistributions(surveyId) : []
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

function replace(updated: Distribution) {
  links.value = links.value.map((link) => (link.id === updated.id ? updated : link))
}

async function toggle(link: Distribution) {
  const action = toggleAction(link)
  if (!action || busyId.value !== null) return
  busyId.value = link.id
  actionError.value = ''
  try {
    replace(action === 'pause' ? await pauseDistribution(link.id) : await resumeDistribution(link.id))
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyId.value = null
  }
}

function openCreate() {
  newName.value = ''
  createError.value = ''
  creating.value = true
}

async function create() {
  const name = newName.value.trim()
  if (!name) {
    createError.value = '请填写链接名称。'
    return
  }
  createBusy.value = true
  createError.value = ''
  try {
    links.value = [...links.value, await createDistribution(surveyId, name)]
    creating.value = false
  } catch (cause) {
    createError.value = (cause as ApiError).message
  } finally {
    createBusy.value = false
  }
}

function openSettings(link: Distribution) {
  selected.value = link
  settingsOpen.value = true
}

function openQr(link: Distribution) {
  selected.value = link
  qrOpen.value = true
}

function repeatText(link: Distribution) {
  return link.repeatLimit === 'device' ? '每台设备一次' : '不限'
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <h1>投放</h1>
        <p class="lead">每个链接各有起止时间、回收上限和访问密码，分析页可以按链接分渠道比较。答卷绑定发布时的版本。</p>
      </div>
      <button v-if="published && !loading && !failure" type="button" class="button button--ink" @click="openCreate">新建链接</button>
    </header>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading" kind="loading" />
    <StatusBlock v-else-if="!published" kind="empty" message="问卷还没有发布，发布后这里会生成填写链接。">
      <RouterLink class="button button--primary" :to="{ name: 'survey-edit', params: route.params }">去编辑和发布</RouterLink>
    </StatusBlock>
    <section v-else class="section list" aria-label="投放链接">
      <p v-if="survey && survey.state !== 'collecting'" class="sans note">
        问卷整体处于“{{ survey.state === 'paused' ? '暂停' : '结束' }}”状态，所有链接都不接受新的作答，到<RouterLink :to="{ name: 'survey-overview', params: route.params }">概览</RouterLink>恢复。
      </p>
      <p v-if="actionError" class="sans action-error" role="alert">{{ actionError }}</p>
      <article v-for="link in links" :key="link.id" class="raised card" :aria-labelledby="`link-${link.id}`">
        <div class="card-head">
          <h2 :id="`link-${link.id}`">{{ link.name }}</h2>
          <span class="pill sans" :data-tone="statusTone(link.status)"><span class="dot" />{{ statusLabels[link.status] }}</span>
        </div>
        <FillLink :code="link.code" />
        <dl class="meta sans">
          <div>
            <dt>已回收 / 上限</dt>
            <dd class="mono">{{ quotaText(link.collected, link.maxResponses) }}</dd>
          </div>
          <div>
            <dt>起止时间</dt>
            <dd>{{ scheduleText(link.opensAt, link.closesAt) }}</dd>
          </div>
          <div>
            <dt>访问密码</dt>
            <dd>{{ link.hasPassword ? '已设置' : '无' }}</dd>
          </div>
          <div>
            <dt>重复限制</dt>
            <dd>{{ repeatText(link) }}</dd>
          </div>
        </dl>
        <div class="actions sans">
          <button
            v-if="toggleAction(link)"
            type="button"
            class="button button--ghost"
            :disabled="busyId === link.id"
            @click="toggle(link)"
          >
            {{ toggleAction(link) === 'pause' ? '暂停收集' : '恢复收集' }}
          </button>
          <button type="button" class="button button--ghost" @click="openSettings(link)">设置</button>
          <button type="button" class="button button--ghost" @click="openQr(link)">二维码</button>
        </div>
      </article>
    </section>

    <UiDialog v-model="creating" title="新建链接" width="26rem" :close-on-scrim="false">
      <form id="create-link" class="create sans" @submit.prevent="create">
        <label class="field">
          <span>链接名称</span>
          <input v-model="newName" type="text" maxlength="100" required placeholder="例如：班级群、公众号" data-autofocus />
        </label>
        <p class="hint">每个链接单独统计，分析页可以按链接比较不同渠道。新链接默认随时可填、不设密码，建好后再设置。</p>
        <p class="form-error" role="alert">{{ createError }}</p>
      </form>
      <template #footer>
        <button type="button" class="button button--ghost" @click="creating = false">取消</button>
        <button type="submit" form="create-link" class="button button--ink" :disabled="createBusy">{{ createBusy ? '创建中' : '创建' }}</button>
      </template>
    </UiDialog>

    <SettingsDrawer v-model="settingsOpen" :distribution="selected" @saved="replace" />
    <QrDialog v-model="qrOpen" :distribution="selected" :survey-title="survey?.title ?? ''" />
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
  gap: var(--space-3) var(--space-5);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.lead {
  max-width: 42rem;
  margin-top: var(--space-1);
  color: var(--ink-muted);
}

.list {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding: var(--space-5);
}

.note,
.action-error {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.action-error {
  color: var(--danger);
}

.card {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-5);
}

.card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

h2 {
  min-width: 0;
  font-size: var(--text-h3);
  overflow-wrap: anywhere;
}

.pill {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  height: 24px;
  padding: 0 9px;
  border-radius: var(--radius-pill);
  background: var(--info-tint);
  color: var(--info);
  font-size: var(--text-xs);
  font-weight: 500;
  white-space: nowrap;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
}

.pill[data-tone='collecting'] {
  background: var(--success-tint);
  color: var(--success);
}

.pill[data-tone='paused'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.pill[data-tone='ended'] {
  background: var(--secondary);
  color: var(--ink-muted);
}

.meta {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(11rem, 1fr));
  gap: var(--space-3) var(--space-5);
  margin: 0;
  font-size: var(--text-sm);
}

.meta dt {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.meta dd {
  margin: 2px 0 0;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
}

.create {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-weight: 500;
}

.field input {
  height: 40px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font: inherit;
  font-weight: 400;
}

.hint {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.form-error {
  min-height: 1.4em;
  color: var(--danger);
}

@media (max-width: 640px) {
  .list,
  .card {
    padding: var(--space-4);
  }
}
</style>
