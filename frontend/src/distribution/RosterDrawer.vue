<script setup lang="ts">
import { computed, ref, shallowRef, useId, watch } from 'vue'
import type { Distribution } from '@/api/distributions'
import type { ApiError } from '@/api/http'
import {
  deleteInvitee,
  getRoster,
  importRosterExcel,
  importRosterText,
  markReminded,
  resetInviteeCode,
  restoreInvitee,
  revokeInvitee,
  type Invitee,
  type Roster,
} from '@/api/roster'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import {
  DEFAULT_REMINDER,
  fillReminder,
  importProblems,
  inviteeStatusLabels,
  isEmail,
  linkTable,
  mailtoHref,
  outcomeLabels,
  personalLink,
  remindable,
  reminderText,
} from './roster'

/**
 * 名单链接（DST-11、12、14）：导入名单、每人一个个人链接、看谁填完了、提醒没填完的人。
 * 系统不发信：提醒文字复制出去，或者在你自己的邮件程序里打开，发完点“记为已提醒”。
 */
const props = defineProps<{ distribution: Distribution | null; surveyTitle: string }>()
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ changed: [] }>()

type View = 'list' | 'import' | 'remind'
type Filter = 'all' | 'unfinished' | 'finished' | 'revoked'

const id = useId()
const view = ref<View>('list')
const roster = shallowRef<Roster | null>(null)
const loading = ref(false)
const failure = ref('')
const notice = ref('')
const filter = ref<Filter>('all')
const busyId = ref<number | null>(null)
const confirmingDelete = ref<number | null>(null)

const pasted = ref('')
const file = ref<File | null>(null)
const importing = ref(false)
const problems = ref<string[]>([])

const template = ref(DEFAULT_REMINDER)
const subject = ref('')
const selected = ref<number[]>([])
const marking = ref(false)

const origin = location.origin
const code = computed(() => roster.value?.distributionCode ?? props.distribution?.code ?? '')
const invitees = computed(() => roster.value?.invitees ?? [])
const shown = computed(() =>
  invitees.value.filter((invitee) => {
    if (filter.value === 'unfinished') return remindable(invitee)
    if (filter.value === 'finished') return invitee.status === 'finished'
    if (filter.value === 'revoked') return invitee.status === 'revoked'
    return true
  }),
)
const waiting = computed(() => invitees.value.filter(remindable))
const chosen = computed(() => waiting.value.filter((invitee) => selected.value.includes(invitee.id)))

watch(open, (isOpen) => {
  if (!isOpen || !props.distribution) return
  view.value = 'list'
  filter.value = 'all'
  notice.value = ''
  subject.value = `提醒：${props.surveyTitle || '问卷'}`
  void load()
})

async function load() {
  if (!props.distribution) return
  loading.value = true
  failure.value = ''
  try {
    roster.value = await getRoster(props.distribution.id)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

function link(invitee: Pick<Invitee, 'code'>) {
  return personalLink(origin, code.value, invitee.code)
}

function message(invitee: Invitee) {
  return fillReminder(template.value, { name: invitee.label, title: props.surveyTitle, link: link(invitee), closesAt: props.distribution?.closesAt ?? null })
}

async function copy(text: string, done: string) {
  try {
    await navigator.clipboard.writeText(text)
    notice.value = done
  } catch {
    notice.value = '浏览器不允许自动复制，请换个浏览器或手动复制'
  }
}

function replaceOne(updated: Invitee) {
  if (!roster.value) return
  roster.value = { ...roster.value, invitees: roster.value.invitees.map((invitee) => (invitee.id === updated.id ? updated : invitee)) }
}

async function act(invitee: Invitee, action: 'revoke' | 'restore' | 'reset') {
  busyId.value = invitee.id
  notice.value = ''
  try {
    const call = action === 'revoke' ? revokeInvitee : action === 'restore' ? restoreInvitee : resetInviteeCode
    replaceOne(await call(invitee.id))
    if (action === 'reset') notice.value = `${invitee.label} 的个人链接换好了，旧链接已经失效`
    if (action !== 'reset') {
      await load()
      emit('changed')
    }
  } catch (cause) {
    notice.value = (cause as ApiError).message
  } finally {
    busyId.value = null
  }
}

async function remove(invitee: Invitee) {
  if (confirmingDelete.value !== invitee.id) {
    confirmingDelete.value = invitee.id
    return
  }
  busyId.value = invitee.id
  try {
    await deleteInvitee(invitee.id)
    await load()
    emit('changed')
  } catch (cause) {
    notice.value = (cause as ApiError).message
  } finally {
    busyId.value = null
    confirmingDelete.value = null
  }
}

function startImport() {
  pasted.value = ''
  file.value = null
  problems.value = []
  view.value = 'import'
}

function pickFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0] ?? null
}

async function runImport() {
  if (!props.distribution || importing.value) return
  if (!file.value && !pasted.value.trim()) {
    problems.value = ['粘贴名单或选一个 Excel 文件。']
    return
  }
  importing.value = true
  problems.value = []
  try {
    const result = file.value ? await importRosterExcel(props.distribution.id, file.value) : await importRosterText(props.distribution.id, pasted.value)
    roster.value = result.roster
    const parts = [`导入了 ${result.added} 人`]
    if (result.skipped.length > 0) parts.push(`${result.skipped.length} 人已经在名单里，跳过`)
    if (result.unusedColumns.length > 0) parts.push(`“${result.unusedColumns.join('”“')}”列会保存，但问卷里没有同名的名单字段，不会带进答卷`)
    notice.value = parts.join('；')
    view.value = 'list'
    emit('changed')
  } catch (cause) {
    const error = cause as ApiError
    problems.value = importProblems(error.details)
    if (problems.value.length === 0) problems.value = [error.message]
  } finally {
    importing.value = false
  }
}

function startRemind() {
  selected.value = waiting.value.map((invitee) => invitee.id)
  notice.value = ''
  view.value = 'remind'
}

async function markDone() {
  if (!props.distribution || chosen.value.length === 0 || marking.value) return
  marking.value = true
  try {
    roster.value = await markReminded(props.distribution.id, chosen.value.map((invitee) => invitee.id))
    notice.value = `记下了：提醒了 ${chosen.value.length} 人`
    view.value = 'list'
  } catch (cause) {
    notice.value = (cause as ApiError).message
  } finally {
    marking.value = false
  }
}

function canDelete(invitee: Invitee) {
  return invitee.status === 'pending' || invitee.status === 'opened'
}
</script>

<template>
  <UiDrawer v-model="open" :title="distribution ? `名单 · ${distribution.name}` : '名单'" width="40rem">
    <div class="roster sans">
      <p v-if="failure" class="error" role="alert">{{ failure }}</p>
      <p v-else-if="loading && !roster" class="muted" role="status">正在读取名单</p>

      <template v-else-if="roster && view === 'list'">
        <dl class="summary">
          <div><dt>名单</dt><dd class="mono">{{ roster.summary.total }}</dd></div>
          <div><dt>已完成</dt><dd class="mono">{{ roster.summary.finished }}</dd></div>
          <div><dt>填写中</dt><dd class="mono">{{ roster.summary.started }}</dd></div>
          <div><dt>打开过</dt><dd class="mono">{{ roster.summary.opened }}</dd></div>
          <div><dt>未打开</dt><dd class="mono">{{ roster.summary.pending }}</dd></div>
        </dl>
        <p v-if="roster.anonymous" class="note">匿名问卷：名单只记谁填完了，看不到哪一份答卷是谁的，时间只记到天。填写者打开链接时也会看到这句说明。</p>
        <p v-else class="note">每个人的答卷会和名单上的人对应，填写者打开链接时会看到这句说明。</p>
        <p v-if="roster.inviteFields.length > 0 && !roster.anonymous" class="note">名单里的“{{ roster.inviteFields.join('”“') }}”列会带进答卷，分析时可以按它分组。</p>
        <p v-else-if="roster.inviteFields.length > 0" class="note">
          名单里的“{{ roster.inviteFields.join('”“') }}”列会带进答卷，但匿名问卷只带至少 5 人相同的取值（比如班级），像学号这样一人一个的值不会带进去，免得凭它认出是谁。
        </p>

        <div class="toolbar">
          <button type="button" class="button button--ink" @click="startImport">导入名单</button>
          <button type="button" class="button button--ghost" :disabled="waiting.length === 0" @click="startRemind">提醒没填完的人（{{ waiting.length }}）</button>
          <button
            type="button"
            class="button button--ghost"
            :disabled="invitees.length === 0"
            @click="copy(linkTable(invitees.filter((invitee) => invitee.status !== 'revoked'), origin, code), '已复制每人一行的名字和个人链接，可以粘贴到表格里')"
          >
            复制全部个人链接
          </button>
        </div>
        <p class="feedback" aria-live="polite">{{ notice }}</p>

        <template v-if="invitees.length > 0">
          <label class="filter">
            <span>显示</span>
            <select v-model="filter">
              <option value="all">全部</option>
              <option value="unfinished">没填完</option>
              <option value="finished">已完成</option>
              <option value="revoked">已停用</option>
            </select>
          </label>
          <ul class="people" :aria-label="`名单，${shown.length} 人`">
            <li v-for="invitee in shown" :key="invitee.id" class="person">
              <div class="who">
                <strong>{{ invitee.label }}</strong>
                <span class="pill" :data-status="invitee.status">{{ inviteeStatusLabels[invitee.status] }}</span>
                <span v-if="invitee.outcome && invitee.outcome !== 'submitted'" class="muted">{{ outcomeLabels[invitee.outcome] }}</span>
              </div>
              <p class="detail muted">
                <span v-if="invitee.contact">{{ invitee.contact }}</span>
                <span v-for="(value, key) in invitee.attributes" :key="key">{{ key }}：{{ value }}</span>
                <span v-if="remindable(invitee)">{{ reminderText(invitee) }}</span>
              </p>
              <div class="row-actions">
                <button v-if="invitee.status !== 'revoked'" type="button" class="text-button" @click="copy(link(invitee), `已复制 ${invitee.label} 的个人链接`)">复制链接</button>
                <button v-if="invitee.status !== 'finished' && invitee.status !== 'revoked'" type="button" class="text-button" :disabled="busyId === invitee.id" @click="act(invitee, 'reset')">换链接</button>
                <button v-if="invitee.status === 'revoked'" type="button" class="text-button" :disabled="busyId === invitee.id" @click="act(invitee, 'restore')">恢复</button>
                <button v-else-if="invitee.status !== 'finished'" type="button" class="text-button" :disabled="busyId === invitee.id" @click="act(invitee, 'revoke')">停用</button>
                <button v-if="canDelete(invitee)" type="button" class="text-button danger" :disabled="busyId === invitee.id" @click="remove(invitee)">
                  {{ confirmingDelete === invitee.id ? '再点一次删除' : '删除' }}
                </button>
              </div>
            </li>
          </ul>
        </template>
        <p v-else class="muted">名单是空的。导入后每人会有一个只属于自己的链接，同一个链接只能提交一次，换设备打开会接着上次的答案。</p>
      </template>

      <form v-else-if="roster && view === 'import'" :id="`${id}-import`" class="import" @submit.prevent="runImport">
        <label class="field">
          <span>粘贴名单</span>
          <textarea v-model="pasted" class="mono" rows="9" :disabled="file !== null" placeholder="姓名	邮箱	班级&#10;张三	zhang@example.com	一班&#10;李四		二班" data-autofocus />
        </label>
        <p class="hint">
          可以直接从 Excel 复制粘贴。第一行是表头，第一列是名字或学号（名单里不能重复）；“邮箱”“手机”之类的列是联系方式，只在你自己的邮件程序里用；
          其他列会存下来，和问卷里来源为“名单”的同名隐藏字段对上时带进答卷。已经在名单里的名字会跳过。
        </p>
        <label class="field">
          <span>或者上传 Excel</span>
          <input type="file" accept=".xlsx,.xls" @change="pickFile" />
        </label>
        <ul v-if="problems.length > 0" class="problems" role="alert">
          <li v-for="problem in problems" :key="problem">{{ problem }}</li>
        </ul>
      </form>

      <template v-else-if="roster && view === 'remind'">
        <p class="note">系统不会替你发信。勾选要提醒的人，复制提醒文字发到群里或私信，或者用邮件程序打开；发完点“记为已提醒”，名单上会记下次数和时间。</p>
        <label class="field">
          <span>提醒文字</span>
          <textarea v-model="template" rows="4" maxlength="1000" />
        </label>
        <p class="hint">可以用 {名字} {问卷} {链接} {截止}，每个人会换成自己的。</p>
        <label class="field">
          <span>邮件标题</span>
          <input v-model="subject" type="text" maxlength="100" />
        </label>
        <p v-if="chosen[0]" class="preview">{{ message(chosen[0]) }}</p>
        <ul class="people" aria-label="要提醒的人">
          <li v-for="invitee in waiting" :key="invitee.id" class="person pick">
            <label class="who">
              <input v-model="selected" type="checkbox" :value="invitee.id" />
              <strong>{{ invitee.label }}</strong>
              <span class="pill" :data-status="invitee.status">{{ inviteeStatusLabels[invitee.status] }}</span>
            </label>
            <p class="detail muted"><span>{{ reminderText(invitee) }}</span></p>
            <div class="row-actions">
              <button type="button" class="text-button" @click="copy(message(invitee), `已复制给 ${invitee.label} 的提醒`)">复制</button>
              <a v-if="isEmail(invitee.contact)" class="text-button" :href="mailtoHref(invitee.contact, subject, message(invitee))">用邮件打开</a>
            </div>
          </li>
        </ul>
        <p class="feedback" aria-live="polite">{{ notice }}</p>
      </template>
    </div>

    <template v-if="view !== 'list'" #footer>
      <template v-if="view === 'import'">
        <button type="button" class="button button--ghost" @click="view = 'list'">返回名单</button>
        <button type="submit" :form="`${id}-import`" class="button button--ink" :disabled="importing">{{ importing ? '导入中' : '导入' }}</button>
      </template>
      <template v-else-if="view === 'remind'">
        <button type="button" class="button button--ghost" @click="view = 'list'">返回名单</button>
        <button type="button" class="button button--ghost" :disabled="chosen.length === 0" @click="copy(chosen.map(message).join('\n\n'), `已复制 ${chosen.length} 条提醒`)">
          复制所选的提醒
        </button>
        <button type="button" class="button button--ink" :disabled="chosen.length === 0 || marking" @click="markDone">记为已提醒（{{ chosen.length }}）</button>
      </template>
    </template>
  </UiDrawer>
</template>

<style scoped>
.roster {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(5.5rem, 1fr));
  gap: var(--space-2);
  margin: 0;
}

.summary div {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius);
  background: var(--surface-sunken);
}

.summary dt {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.summary dd {
  margin: 0;
  font-size: var(--text-h3);
}

.note,
.hint {
  color: var(--ink-muted);
}

.hint {
  font-size: var(--text-xs);
}

.toolbar,
.row-actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.feedback {
  min-height: 1.4em;
  color: var(--ink-muted);
}

.error,
.danger {
  color: var(--danger);
}

.muted {
  color: var(--ink-muted);
}

.filter {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.people {
  display: flex;
  flex-direction: column;
  padding: 0;
  margin: 0;
  list-style: none;
  border-top: 1px solid var(--line);
}

.person {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 2px var(--space-3);
  padding: var(--space-2) var(--space-2);
  border-bottom: 1px solid var(--line);
}

.person:hover {
  background: var(--secondary);
}

.who {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
  min-width: 0;
}

.who strong {
  overflow-wrap: anywhere;
}

.detail {
  display: flex;
  flex-wrap: wrap;
  gap: 2px var(--space-3);
  grid-column: 1;
  font-size: var(--text-xs);
}

.row-actions {
  grid-column: 2;
  grid-row: 1 / span 2;
  align-items: center;
  justify-content: flex-end;
}

.pill {
  padding: 1px 8px;
  border-radius: var(--radius-pill);
  background: var(--info-tint);
  color: var(--info);
  font-size: var(--text-xs);
  font-weight: 500;
}

.pill[data-status='finished'] {
  background: var(--success-tint);
  color: var(--success);
}

.pill[data-status='started'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.pill[data-status='pending'],
.pill[data-status='revoked'] {
  background: var(--secondary);
  color: var(--ink-muted);
}

.text-button {
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary);
  font: inherit;
  font-size: var(--text-xs);
  cursor: pointer;
  text-decoration: none;
}

.text-button:disabled {
  color: var(--ink-muted);
  cursor: default;
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-weight: 500;
}

.field textarea,
.field input[type='text'],
select {
  min-width: 0;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font: inherit;
  font-weight: 400;
}

.import {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.problems {
  padding-left: var(--space-5);
  margin: 0;
  color: var(--danger);
}

.preview {
  padding: var(--space-3);
  border-left: 2px solid var(--line);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

@media (max-width: 480px) {
  .person {
    grid-template-columns: minmax(0, 1fr);
  }

  .row-actions {
    grid-column: 1;
    grid-row: auto;
    justify-content: flex-start;
  }
}
</style>
