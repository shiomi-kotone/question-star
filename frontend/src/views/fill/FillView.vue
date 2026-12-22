<script setup lang="ts">
// 对应功能：FIL-01 手机优先、DST-09 URL 参数
import { copyText, randomUUID } from '@/platform'
import { computed, onBeforeUnmount, onMounted, provide, ref, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  askInterview,
  assignSession,
  autosaveSession,
  checkQuota,
  getChallenge,
  getForm,
  issueReceipt,
  startSession,
  submitSession,
  verifyPassword,
  type AssessmentResult,
  type Echo,
  type PublicForm,
} from '@/api/fill'
import { solve } from '@/fill/humanCheck'
import type { ApiError } from '@/api/http'
import RippleMark from '@/components/ui/RippleMark.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import {
  closedMessage as describeClosed,
  forgetPass,
  loadPass,
  QUOTA_FULL_MESSAGE,
  rosterDisclosure,
  savePass,
  startFailure,
  VERSION_CHANGED_MESSAGE,
  verifyFailure,
} from '@/fill/access'
import { reportHeight } from '@/fill/embed'
import FillForm from '@/fill/FillForm.vue'
import EchoReport from '@/fill/EchoReport.vue'
import ResultReport from '@/fill/ResultReport.vue'
import { interviewContextKey } from '@/fill/interview'
import { displayReceipt, forgetReceipt, loadReceipt, receiptDisclosure, receiptDoneNote, receiptPolicy, saveReceipt } from '@/fill/receipt'
import { createRunner, type FillRunner } from '@/fill/runner'
import { fillThemeId, safeRedirectUrl } from '@/fill/theme'
import type { Value } from '@/engine/types'
import type { Ending } from '@/protocol/survey'

type Phase = 'loading' | 'closed' | 'password' | 'welcome' | 'filling' | 'done' | 'error'

const AUTOSAVE_DELAY = 1500

const route = useRoute()
const code = String(route.params.code)
/** 名单链接的个人码（DST-12），公开链接为 null。 */
const invite = typeof route.params.invite === 'string' && route.params.invite ? route.params.invite : null
/** 嵌入别的网页时（DST-15）去掉外边距，并把高度告诉外层页面。 */
const embedded = route.query.embed === '1'
/** 本机保存会话和回执码的键：个人链接按个人码分开，同一台设备上两个人的会话和回执码互不覆盖（外审第 4 条）。 */
const storeKey = invite ? `${code}.${invite}` : code
const tokenKey = `wenqu.fill.${storeKey}`

const phase = ref<Phase>('loading')
const form = shallowRef<PublicForm | null>(null)
const runner = shallowRef<FillRunner | null>(null)
const sessionId = ref('')
const failure = ref('')
const submitError = ref('')
const submitting = ref(false)
/** 人机验证（SEC-02）：开始作答时就在后台解题，提交时带上；没开时为 null。 */
let humanCheck: Promise<{ challenge: string; nonce: string } | null> | null = null
const humanAbort = new AbortController()
const humanVerifying = ref(false)

function startHumanCheck(session: string) {
  if (form.value?.definition?.settings?.humanCheck !== true) {
    humanCheck = null
    return
  }
  humanCheck = getChallenge(session).then(async (issued) => {
    if (!issued.required || !issued.challenge) return null
    return { challenge: issued.challenge, nonce: await solve(issued.challenge, issued.difficulty, humanAbort.signal) }
  })
  // 先吞掉错误，提交时再处理，避免未捕获的 Promise 报错
  humanCheck.catch(() => undefined)
}
const saveHint = ref('')
const ending = ref<Ending | null>(null)
const resuming = ref(false)
/** 回执码（FIL-14）：换设备弹窗里的码、完成页上的码。码只在本机短暂保存，提交后显示一次就清掉。 */
const handoffOpen = ref(false)
const handoffCode = ref('')
const handoffError = ref('')
const handoffBusy = ref(false)
const doneReceipt = ref('')
/** 结果页（PKG-06），测评提交后由服务端算出。 */
const doneResult = shallowRef<AssessmentResult | null>(null)
/** 回声（FIL-16），开启了才有。 */
const doneEcho = shallowRef<Echo | null>(null)
const copied = ref(false)
/** 访问密码（DST-07）：通行令牌放在内存，同时尽量存进 sessionStorage，刷新后不用重输。 */
const pass = ref<string | null>(loadPass(code))
const password = ref('')
const passwordError = ref('')
const verifying = ref(false)
/** 开始作答被拒时（已提交过、已满等）的提示，覆盖按状态生成的文案。 */
const closedOverride = ref('')
const startError = ref('')
const starting = ref(false)
let startedAt = Date.now()
let saveTimer: ReturnType<typeof setTimeout> | null = null

const closedMessage = computed(() => closedOverride.value || describeClosed(form.value?.status, form.value?.opensAt))
/** 填写端配色（THM-04）；问卷没设置或打不开时用默认主题。 */
const themeId = computed(() => fillThemeId(form.value?.definition))
const redirectTarget = computed(() => safeRedirectUrl(ending.value?.redirectUrl))

/** 透明声明（FIL-17）：说明文字由问卷的实际设置生成，不由作者手写。 */
const disclosure = computed(() => {
  const anonymity = form.value?.definition?.settings?.anonymity ?? 'confidential'
  if (anonymity === 'anonymous') {
    return { records: '你的答案和填写时长', omits: '姓名、账号、设备信息和 IP 地址' }
  }
  if (anonymity === 'identified') {
    return { records: '你的答案、填写时长，以及问卷中要求填写的身份信息', omits: 'IP 地址' }
  }
  // 名单链接（DST-12）：答卷和名单上的人对应，就不能再说“不记录姓名”。
  if (form.value?.roster === 'linked') {
    return { records: '你的答案、填写时长、一个不可反查身份的设备标记，以及这份答卷对应名单上的你', omits: '账号和 IP 地址' }
  }
  return { records: '你的答案、填写时长和一个不可反查身份的设备标记', omits: '姓名、账号和 IP 地址' }
})

/** AI-11：访谈题的追问。不可用时访谈题就是普通多行文本框。 */
provide(interviewContextKey, {
  enabled: () => form.value?.interviewEnabled === true && sessionId.value !== '',
  ask: (body) => askInterview(sessionId.value, body),
})

const hasInterview = computed(() => (form.value?.definition?.blocks ?? []).some((block) => block.items.some((item) => item.type === 'ai.interview')))
/** 透明声明：问卷里有访谈题且追问可用时才说。 */
const interviewLine = computed(() =>
  hasInterview.value && form.value?.interviewEnabled ? '部分开放题会把你的回答发送给 AI，用来生成一两句追问，不会发送你的其他答案' : '',
)

const policy = computed(() => receiptPolicy(form.value?.definition))
/** 透明声明：个人链接记了什么（DST-12）。 */
const rosterLine = computed(() => rosterDisclosure(form.value?.roster))
const receiptLine = computed(() => receiptDisclosure(policy.value))

const hidden = computed(() => {
  const values: Record<string, Value> = {}
  for (const field of form.value?.definition?.hiddenFields ?? []) {
    const value = route.query[field.name]
    if (field.source === 'url' && typeof value === 'string') values[field.name] = value
  }
  return values
})

function newToken(): string {
  return randomUUID()
}

/** 这台设备的随机标记。匿名问卷由后端直接忽略，其他问卷只存它的哈希（SEC-12）。 */
function deviceId(): string | undefined {
  try {
    let id = localStorage.getItem('wenqu.device')
    if (!id) {
      id = newToken()
      localStorage.setItem('wenqu.device', id)
    }
    return id
  } catch {
    return undefined
  }
}

/** 本地存储用不了时只记在页面里，刷新后就没有了。 */
let pageToken: string | null = null

function savedToken(): string | null {
  try {
    return localStorage.getItem(tokenKey)
  } catch {
    return pageToken
  }
}

function rememberToken(token: string) {
  pageToken = token
  try {
    localStorage.setItem(tokenKey, token)
  } catch {
    // 无法使用本地存储时只是不能断点续答。
  }
}

function forgetToken() {
  pageToken = null
  try {
    localStorage.removeItem(tokenKey)
  } catch {
    // 同上。
  }
}

async function open() {
  try {
    // 带上本机已有的会话：续答（包括凭回执码换设备）按“已经在填的人”的规则判断，不会被个人码、上限、密码挡住。
    form.value = await getForm(code, pass.value, invite, savedToken())
    if (form.value.status === 'password_required') {
      // 带着的令牌失效了（过期、作者改了密码、服务重启），重新输入。
      if (pass.value) forgetPass(code)
      pass.value = null
      phase.value = 'password'
      return
    }
    if (form.value.status !== 'open' || !form.value.definition) {
      phase.value = 'closed'
      return
    }
    resuming.value = savedToken() !== null
    phase.value = 'welcome'
  } catch (cause) {
    failure.value = (cause as ApiError).message
    phase.value = 'error'
  }
}

async function unlock() {
  if (verifying.value) return
  passwordError.value = ''
  if (!password.value) {
    passwordError.value = '请输入访问密码。'
    return
  }
  verifying.value = true
  try {
    const granted = await verifyPassword(code, password.value)
    pass.value = granted.token
    savePass(code, granted.token, granted.expiresAt)
    password.value = ''
    await open()
  } catch (cause) {
    passwordError.value = verifyFailure(cause as ApiError)
  } finally {
    verifying.value = false
  }
}

async function begin() {
  if (starting.value) return
  starting.value = true
  startError.value = ''
  try {
    await startFilling()
  } finally {
    starting.value = false
  }
}

async function startFilling() {
  const definition = form.value?.definition
  const compiled = form.value?.compiled
  if (!definition || !compiled) return
  const token = savedToken() ?? newToken()
  rememberToken(token)
  try {
    const session = await startSession(code, token, hidden.value, deviceId(), pass.value, invite)
    // 个人链接在别的设备上开始过：服务端接着那一份，这台设备以后也用它。
    if (session.sessionId !== token) rememberToken(session.sessionId)
    if (session.state !== 'in_progress') {
      forgetToken()
      forgetReceipt(storeKey)
      resuming.value = false
      return startFilling()
    }
    if (session.versionId !== form.value?.versionId) {
      // 会话绑定的版本和页面手上的不同（打开页面后作者发布了新版，或者接上了别的设备开始的旧版）：
      // 按会话重新取问卷，说明可能也变了，回到欢迎页让填写者看过再继续（MGT-06）。
      await open()
      startError.value = VERSION_CHANGED_MESSAGE
      return
    }
    sessionId.value = session.sessionId
    startHumanCheck(session.sessionId)
    const created = createRunner(definition, compiled, {
      assignments: session.assignments,
      // 用服务端定下的隐藏字段走流程（名单列、链接名称都在里面），和提交时服务端重放的一致（外审第 1 条）。
      hidden: session.hidden ?? hidden.value,
      seed: session.sessionId,
      initialAnswers: session.answers,
      // 随机分组走到时才由服务端分配（LOG-15）。
      resolveAssignment: (answers) => assignSession(session.sessionId, answers),
      // 配额（DST-10）：翻过有配额题的页之前问一次，名额满了就结束。
      checkpoint: form.value?.quota
        ? {
            ...form.value.quota,
            run: async (answers) => {
              const checked = await checkQuota(session.sessionId, answers)
              if (checked.screened) screenOut()
              return !checked.screened
            },
          }
        : undefined,
    })
    // 问卷一开头就是随机分组时，第一页之前就要分好。
    if (created.pages.value.length === 0 && created.pending.value !== null) await created.resolvePending()
    runner.value = created
    startedAt = Date.now()
    phase.value = 'filling'
  } catch (cause) {
    const outcome = startFailure(cause as ApiError)
    if (outcome.kind === 'password') {
      forgetPass(code)
      pass.value = null
      phase.value = 'password'
    } else if (outcome.kind === 'closed') {
      // 没开始过的 token 留着也没用；开始过的（在别处续答）不会走到这里。
      forgetToken()
      closedOverride.value = outcome.message
      phase.value = 'closed'
    } else {
      startError.value = outcome.message
    }
  }
}

watch(
  () => runner.value?.answers.value,
  () => {
    if (phase.value !== 'filling') return
    if (saveTimer !== null) clearTimeout(saveTimer)
    saveTimer = setTimeout(() => void autosave(), AUTOSAVE_DELAY)
  },
)

async function autosave() {
  if (!runner.value) return
  try {
    await autosaveSession(sessionId.value, runner.value.answers.value)
    saveHint.value = '已自动保存'
  } catch {
    saveHint.value = '暂存失败，答案还在这台设备上'
  }
}

async function submit() {
  if (!runner.value || !form.value?.definition) return
  if (saveTimer !== null) clearTimeout(saveTimer)
  submitting.value = true
  submitError.value = ''
  try {
    const body = { answers: runner.value.answers.value, path: runner.value.path.value, durationMs: Date.now() - startedAt }
    let result
    try {
      result = await submitSession(sessionId.value, { ...body, ...(await humanCheckFor()) })
    } catch (first) {
      // 题目过期（比如后端重启过）：重新领一道再交一次
      if ((first as ApiError).code !== 'HUMAN_CHECK_FAILED' || !humanCheck) throw first
      startHumanCheck(sessionId.value)
      result = await submitSession(sessionId.value, { ...body, ...(await humanCheckFor()) })
    }
    if (result.screened) {
      screenOut()
      return
    }
    ending.value = form.value.definition.endings.find((candidate) => candidate.id === result.ending) ?? null
    // 新发的码优先；作答中已经领过码的，用本机保存的那个。显示一次后不再留在本机。
    doneReceipt.value = result.receipt ?? (result.receiptIssued ? (loadReceipt(storeKey) ?? '') : '')
    doneResult.value = result.result ?? null
    doneEcho.value = result.echo ?? null
    forgetReceipt(storeKey)
    forgetToken()
    phase.value = 'done'
    window.scrollTo({ top: 0 })
    // 有回执码或结果页时不自动跳走，否则填写者来不及抄码、看结果；完成页上给出跳转链接。
    // 跳转前再查一次地址（THM-05）：编译器已拦 javascript: 之类的地址，旧版本的问卷也挡在这里。
    const target = safeRedirectUrl(ending.value?.redirectUrl)
    if (target && !doneReceipt.value && !doneResult.value && !doneEcho.value) window.location.href = target
  } catch (cause) {
    const error = cause as ApiError
    if (error.code === 'ANSWER_INVALID') {
      // FIL-04：服务端给了逐题的问题时标到题目上，翻到第一道所在的页
      const located = runner.value.showServerProblems(error.details ?? [])
      submitError.value = located > 0 ? `有 ${located} 道题需要修改，已经在题目下方标出。` : '有些答案没有通过校验，请检查后再提交。'
    } else {
      submitError.value = error.message
    }
  } finally {
    submitting.value = false
  }
}

/** 名额已满（DST-10）：这次作答已经结束，服务端没有留下答案，本机也忘掉会话。 */
function screenOut() {
  if (saveTimer !== null) clearTimeout(saveTimer)
  saveTimer = null
  forgetToken()
  forgetReceipt(storeKey)
  closedOverride.value = QUOTA_FULL_MESSAGE
  phase.value = 'closed'
  window.scrollTo({ top: 0 })
}

/** 等后台的人机验证算完；通常作答期间早就算好了。 */
async function humanCheckFor(): Promise<{ humanCheck?: { challenge: string; nonce: string } }> {
  if (!humanCheck) return {}
  humanVerifying.value = true
  try {
    const solved = await humanCheck
    return solved ? { humanCheck: solved } : {}
  } finally {
    humanVerifying.value = false
  }
}

/** 换设备继续：每次获取都会让旧码失效。 */
async function handoff() {
  if (handoffBusy.value) return
  handoffBusy.value = true
  handoffError.value = ''
  try {
    if (saveTimer !== null) {
      clearTimeout(saveTimer)
      saveTimer = null
      await autosave()
    }
    const { code: receipt } = await issueReceipt(sessionId.value)
    handoffCode.value = receipt
    saveReceipt(storeKey, receipt)
  } catch (cause) {
    handoffCode.value = ''
    handoffError.value = (cause as ApiError).message
  } finally {
    handoffBusy.value = false
    handoffOpen.value = true
  }
}

async function copyReceipt() {
  copied.value = await copyText(doneReceipt.value)
}

let stopReporting: (() => void) | null = null
const mainElement = ref<HTMLElement | null>(null)

onMounted(() => {
  void open()
  if (embedded && mainElement.value) stopReporting = reportHeight(window, mainElement.value)
})
onBeforeUnmount(() => {
  stopReporting?.()
  humanAbort.abort()
  if (saveTimer !== null) clearTimeout(saveTimer)
})
</script>

<template>
  <main ref="mainElement" class="fill" :class="{ embedded }" :data-fill-theme="themeId">
    <div class="sheet">
      <p v-if="phase === 'loading'" class="status loading sans" role="status"><RippleMark :size="24" />正在打开问卷</p>

      <template v-else-if="phase === 'error'">
        <h1>暂时打不开</h1>
        <p class="status sans">{{ failure }}</p>
      </template>

      <template v-else-if="phase === 'closed'">
        <h1>{{ form?.title || '问卷不可填写' }}</h1>
        <p class="status sans">{{ closedMessage }}</p>
      </template>

      <section v-else-if="phase === 'password'" class="welcome">
        <h1>{{ form?.title || '问卷' }}</h1>
        <p class="lead">这份问卷需要访问密码，请向发放问卷的人询问。</p>
        <form class="password sans" @submit.prevent="unlock">
          <label for="fill-password">访问密码</label>
          <input
            id="fill-password"
            v-model="password"
            type="password"
            autocomplete="off"
            maxlength="64"
            :aria-invalid="passwordError ? 'true' : undefined"
            aria-describedby="fill-password-error"
          />
          <p id="fill-password-error" class="password-error" role="alert">{{ passwordError }}</p>
          <button type="submit" class="button button--primary start" :disabled="verifying">{{ verifying ? '正在验证' : '继续' }}</button>
        </form>
      </section>

      <section v-else-if="phase === 'welcome' && form?.definition" class="welcome">
        <h1>{{ form.definition.meta.title }}</h1>
        <p v-if="form.definition.meta.description" class="lead">{{ form.definition.meta.description }}</p>
        <dl class="disclosure sans">
          <dt>这份问卷会记录</dt>
          <dd>{{ disclosure.records }}</dd>
          <dt>不会记录</dt>
          <dd>{{ disclosure.omits }}</dd>
          <template v-if="receiptLine">
            <dt>回执码</dt>
            <dd>{{ receiptLine }}</dd>
          </template>
          <template v-if="interviewLine">
            <dt>AI 追问</dt>
            <dd>{{ interviewLine }}</dd>
          </template>
          <template v-if="rosterLine">
            <dt>个人链接</dt>
            <dd>{{ rosterLine }}</dd>
          </template>
        </dl>
        <p class="note sans">以上内容由问卷的实际设置自动生成</p>
        <p v-if="startError" class="start-error sans" role="alert">{{ startError }}</p>
        <button type="button" class="button button--primary start sans" :disabled="starting" @click="begin">{{ resuming ? '继续填写' : '开始填写' }}</button>
        <RouterLink v-if="policy.enabled" class="text-link sans" to="/receipt">有回执码？</RouterLink>
      </section>

      <FillForm
        v-else-if="phase === 'filling' && runner && form?.definition"
        :definition="form.definition"
        :runner="runner"
        :save-hint="saveHint"
        :submitting="submitting"
        :submit-error="submitError"
        @submit="submit"
      />
      <p v-if="phase === 'filling' && policy.enabled" class="handoff sans">
        <button type="button" class="text-button" :disabled="handoffBusy" @click="handoff">换设备继续</button>
      </p>

      <section v-else-if="phase === 'done'" class="done">
        <RippleMark class="done-mark" :size="48" mode="once" label="提交成功" />
        <h1>{{ ending?.title ?? '感谢参与' }}</h1>
        <p v-if="ending?.body" class="lead">{{ ending.body }}</p>
        <ResultReport v-if="doneResult" :result="doneResult" />
        <EchoReport v-if="doneEcho" :echo="doneEcho" :can-return="!!doneReceipt" />
        <div v-if="doneReceipt" class="receipt sans" role="group" aria-labelledby="done-receipt-title">
          <p id="done-receipt-title" class="receipt-label">你的回执码</p>
          <p class="receipt-code mono">{{ displayReceipt(doneReceipt) }}</p>
          <button type="button" class="button button--ghost copy" @click="copyReceipt">{{ copied ? '已复制' : '复制' }}</button>
          <p class="receipt-note">{{ receiptDoneNote(policy) }}</p>
          <RouterLink class="text-link" to="/receipt">以后在回执查询页（/receipt）输入它</RouterLink>
        </div>
        <a v-if="(doneReceipt || doneResult || doneEcho) && redirectTarget" class="button button--ghost sans" :href="redirectTarget">继续</a>
      </section>
    </div>

    <UiDialog v-model="handoffOpen" title="换设备继续" width="26rem">
      <template v-if="handoffCode">
        <p class="dialog-code mono">{{ displayReceipt(handoffCode) }}</p>
        <p>在另一台设备打开 <RouterLink to="/receipt">/receipt</RouterLink> 输入回执码即可接着填。重新获取会让旧码失效。</p>
      </template>
      <p v-else role="alert">{{ handoffError }}</p>
      <template #footer>
        <button type="button" class="button button--ink" data-autofocus @click="handoffOpen = false">知道了</button>
      </template>
    </UiDialog>
  </main>
</template>

<style scoped>
.fill {
  display: flex;
  justify-content: center;
  min-height: 100vh;
  padding: var(--space-6) var(--space-5);
}

/* 嵌入时高度跟着内容走，由外层页面调整 iframe 的高度。 */
.fill.embedded {
  min-height: 0;
  padding: var(--space-4);
}

.sheet {
  width: 100%;
  max-width: 34rem;
}

h1 {
  font-size: var(--text-h2);
  line-height: 1.3;
}

.status {
  margin-top: var(--space-3);
  color: var(--ink-muted);
}

.loading {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.welcome,
.done {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding-top: var(--space-6);
}

.lead {
  color: var(--ink-muted);
}

.done-mark {
  align-self: flex-start;
}

.disclosure {
  margin: 0;
  font-size: var(--text-sm);
}

.disclosure dt {
  font-weight: 600;
}

.disclosure dd {
  margin: 2px 0 var(--space-3);
  color: var(--ink-muted);
}

.note {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.start {
  height: 48px;
  font-size: var(--text-body);
}

/* 密码页和欢迎页同样克制：一个输入框、一个按钮，不加阴影层次。 */
.password {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.password label {
  font-size: var(--text-sm);
  font-weight: 600;
}

.password input {
  height: 48px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font: inherit;
}

.password input[aria-invalid='true'] {
  border-color: var(--danger);
}

.password-error,
.start-error {
  min-height: 1.4em;
  font-size: var(--text-sm);
  color: var(--danger);
}

.text-link {
  align-self: flex-start;
  color: var(--ink-muted);
  font-size: var(--text-sm);
  text-underline-offset: 3px;
}

.text-link:hover {
  color: var(--ink);
}

/* 填写区外的低调文字按钮，不加底色和阴影。 */
.handoff {
  margin-top: var(--space-6);
  text-align: center;
}

.text-button {
  padding: var(--space-1) var(--space-2);
  border: 0;
  background: transparent;
  color: var(--ink-muted);
  font: inherit;
  font-size: var(--text-sm);
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
  transition: color var(--dur-fast) var(--ease-out);
}

.text-button:hover:not(:disabled) {
  color: var(--ink);
}

.text-button:disabled {
  cursor: progress;
}

/* 完成页的回执码：顶部色条突出，不加阴影层次。 */
.receipt {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-5);
  background: var(--surface);
  border: 1px solid var(--line);
  border-top: 3px solid var(--clay);
  border-radius: var(--radius);
}

.receipt-label {
  font-size: var(--text-xs);
  font-weight: 600;
  color: var(--ink-muted);
}

.receipt-code,
.dialog-code {
  font-size: var(--text-h3);
  font-weight: 600;
  line-height: 1.4;
  word-break: keep-all;
  overflow-wrap: anywhere;
}

.copy {
  align-self: flex-start;
}

.receipt-note {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}
</style>
