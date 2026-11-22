<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import type { ApiError } from '@/api/http'
import RippleMark from '@/components/ui/RippleMark.vue'
import { DEFAULT_FILL_THEME, FILL_THEMES, fillThemeId, safeRedirectUrl } from '@/fill/theme'
import type { Ending, SurveySettings } from '@/protocol/survey'
import '@/questions/widgets/widgets.css'
import { useEditorStore } from '@/stores/editor'
import { useSurveyStore } from '@/stores/survey'

/** 外观（P-33，THM-01～05）：欢迎页、填写方式、结束页和配色主题。改的是草稿，重新发布后生效。 */
const route = useRoute()
const store = useEditorStore()
const surveys = useSurveyStore()
const surveyId = String(route.params.surveyId)
const failure = ref('')

type Screen = 'welcome' | 'question' | 'ending'
const screen = ref<Screen>('welcome')
const previewEndingId = ref<string | null>(null)

const definition = computed(() => store.definition)
const settings = computed<SurveySettings>(() => definition.value?.settings ?? {})
const endings = computed(() => definition.value?.endings ?? [])
const published = computed(() => (surveys.current?.publishedVersion ?? null) !== null)
const receiptEnabled = computed(() => settings.value.receipt?.enabled === true)

const rawThemeId = computed(() => settings.value.themeId)
const themeId = computed(() => fillThemeId(definition.value))
const unknownTheme = computed(() => (rawThemeId.value && rawThemeId.value !== themeId.value ? rawThemeId.value : null))

const singleMode = computed(() => settings.value.displayMode === 'single')
const showProgress = computed(() => settings.value.showProgress !== false)
const showNumber = computed(() => settings.value.showQuestionNumber !== false)
const allowBack = computed(() => settings.value.allowBack !== false)

const previewEnding = computed<Ending | null>(
  () => endings.value.find((ending) => ending.id === previewEndingId.value) ?? endings.value[0] ?? null,
)

/** 示意题：只用于预览，不写进问卷。 */
const sampleChoices = [
  { value: '1', label: '每天都用' },
  { value: '2', label: '每周几次' },
  { value: '3', label: '很少用' },
]
const sampleSelected = ref('2')

function updateMeta(field: 'title' | 'description', value: string) {
  store.mutate((draft) => {
    if (field === 'description' && value === '') delete draft.meta.description
    else draft.meta[field] = value
  }, `meta:${field}`)
}

function updateSetting<K extends keyof SurveySettings>(key: K, value: SurveySettings[K]) {
  store.mutate((draft) => {
    draft.settings = { ...(draft.settings ?? {}), [key]: value }
  })
}

function chooseTheme(id: string) {
  store.mutate((draft) => {
    const next = { ...(draft.settings ?? {}) }
    if (id === DEFAULT_FILL_THEME) delete next.themeId
    else next.themeId = id
    draft.settings = next
  })
}

function updateEnding(id: string, field: 'title' | 'body' | 'redirectUrl', value: string, coalesce = true) {
  store.mutate(
    (draft) => {
      const ending = draft.endings.find((candidate) => candidate.id === id)
      if (!ending) return
      if (field !== 'title' && value === '') delete ending[field]
      else ending[field] = value
    },
    coalesce ? `ending:${id}:${field}` : null,
  )
}

/** 离开输入框时去掉首尾空白，和编译器、填写端的判断保持一致。 */
function trimRedirect(ending: Ending) {
  const value = ending.redirectUrl ?? ''
  if (value !== value.trim()) updateEnding(ending.id, 'redirectUrl', value.trim(), false)
}

/** 前端提示，只是辅助；真正拦发布的是编译器 CHK-22。 */
function redirectHint(url: string | undefined): string | null {
  if (!url || url.trim() === '') return null
  if (safeRedirectUrl(url)) return null
  const scheme = /^\s*([a-z][a-z0-9+.-]*):/i.exec(url)?.[1]?.toLowerCase()
  if (scheme && scheme !== 'http' && scheme !== 'https') {
    return `只能用 http 或 https。“${scheme}:”这类地址会在填写者的浏览器里执行代码或打开本地内容，发布时会被拦下。`
  }
  return '地址要写完整，以 http:// 或 https:// 开头，例如 https://example.com/thanks'
}

function redirectHost(url: string | undefined): string | null {
  const safe = safeRedirectUrl(url)
  return safe ? new URL(safe).host : null
}

/** 编译器给结束页的诊断（CHK-22 等），显示在对应结束页下。 */
function diagnosticsOf(id: string) {
  return (store.report?.diagnostics ?? []).filter((entry) => entry.location.kind === 'ending' && entry.location.id === id)
}

function showEnding(id: string) {
  previewEndingId.value = id
  screen.value = 'ending'
}

onMounted(async () => {
  try {
    if (store.surveyId !== surveyId || !store.definition) await store.load(surveyId)
    else await store.runCheck()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
})

onBeforeUnmount(() => void store.flush())
</script>

<template>
  <p v-if="failure" class="failure sans" role="alert">{{ failure }}</p>
  <div v-if="definition" class="appearance">
    <header>
      <h1>外观</h1>
      <p class="lead sans">填写者看到的欢迎页、填写方式、结束页和配色。<template v-if="published">修改保存在草稿里，重新发布后生效。</template></p>
    </header>

    <div class="layout">
      <div class="forms sans">
        <section class="section group" aria-labelledby="theme-welcome">
          <h2 id="theme-welcome">欢迎页</h2>
          <div class="raised card" @focusin="screen = 'welcome'">
            <label class="field">
              <span>标题</span>
              <input :value="definition.meta.title" maxlength="120" @input="updateMeta('title', ($event.target as HTMLInputElement).value)" />
            </label>
            <label class="field">
              <span>欢迎语</span>
              <textarea rows="4" :value="definition.meta.description ?? ''" placeholder="说明这份问卷的目的、大约需要多久" @input="updateMeta('description', ($event.target as HTMLTextAreaElement).value)" />
            </label>
            <p class="hint">记录了什么、不记录什么由问卷的实际设置自动生成，显示在欢迎语下面，这里不用写。</p>
          </div>
        </section>

        <section class="section group" aria-labelledby="theme-mode">
          <h2 id="theme-mode">填写方式</h2>
          <div class="raised card" @focusin="screen = 'question'">
            <fieldset class="options">
              <legend>呈现</legend>
              <label class="option" :class="{ 'is-on': !singleMode }">
                <input type="radio" name="display-mode" value="page" :checked="!singleMode" @change="updateSetting('displayMode', 'page')" />
                <span><strong>整页</strong><small>一个题组一页</small></span>
              </label>
              <label class="option" :class="{ 'is-on': singleMode }">
                <input type="radio" name="display-mode" value="single" :checked="singleMode" @change="updateSetting('displayMode', 'single')" />
                <span><strong>逐题</strong><small>一页只放一道题，适合手机</small></span>
              </label>
            </fieldset>
            <div class="checks">
              <label class="check"><input type="checkbox" :checked="showProgress" @change="updateSetting('showProgress', ($event.target as HTMLInputElement).checked)" />显示进度</label>
              <label class="check"><input type="checkbox" :checked="showNumber" @change="updateSetting('showQuestionNumber', ($event.target as HTMLInputElement).checked)" />显示题号</label>
              <label class="check"><input type="checkbox" :checked="allowBack" @change="updateSetting('allowBack', ($event.target as HTMLInputElement).checked)" />允许返回上一页</label>
            </div>
          </div>
        </section>

        <section class="section group" aria-labelledby="theme-endings">
          <h2 id="theme-endings">结束页 <span class="count">{{ endings.length }}</span></h2>
          <p class="hint">
            跳转地址只接受 http 或 https。启用回执码时完成页不自动跳转，改为“继续”链接，免得填写者来不及记下回执码。<template v-if="receiptEnabled">这份问卷已启用回执码。</template>
          </p>
          <p v-if="endings.length === 0" class="hint">还没有结束页，在流程页添加。</p>
          <article v-for="ending in endings" :key="ending.id" class="raised card" @focusin="showEnding(ending.id)">
            <p class="ending-id mono">{{ ending.id }}</p>
            <label class="field">
              <span>标题</span>
              <input :value="ending.title" :aria-invalid="ending.title.trim() === '' ? 'true' : undefined" @input="updateEnding(ending.id, 'title', ($event.target as HTMLInputElement).value)" />
            </label>
            <p v-if="ending.title.trim() === ''" class="problem">标题不能为空</p>
            <label class="field">
              <span>正文</span>
              <textarea rows="3" :value="ending.body ?? ''" placeholder="例如：感谢参与，结果汇总后会发到课题组邮箱" @input="updateEnding(ending.id, 'body', ($event.target as HTMLTextAreaElement).value)" />
            </label>
            <label class="field">
              <span>完成后跳转（可选）</span>
              <input
                type="url"
                inputmode="url"
                spellcheck="false"
                placeholder="https://"
                :value="ending.redirectUrl ?? ''"
                :aria-invalid="redirectHint(ending.redirectUrl) ? 'true' : undefined"
                :aria-describedby="redirectHint(ending.redirectUrl) ? `redirect-${ending.id}` : undefined"
                @input="updateEnding(ending.id, 'redirectUrl', ($event.target as HTMLInputElement).value)"
                @blur="trimRedirect(ending)"
              />
            </label>
            <p v-if="redirectHint(ending.redirectUrl)" :id="`redirect-${ending.id}`" class="problem" role="alert">{{ redirectHint(ending.redirectUrl) }}</p>
            <ul v-if="diagnosticsOf(ending.id).length" class="diagnostics">
              <li v-for="entry in diagnosticsOf(ending.id)" :key="entry.code + entry.message" :data-severity="entry.severity">{{ entry.code }} {{ entry.message }}</li>
            </ul>
          </article>
        </section>

        <section class="section group" aria-labelledby="theme-palette">
          <h2 id="theme-palette">配色主题</h2>
          <div class="raised card">
            <fieldset class="options options--grid">
              <legend class="sr-only">配色主题</legend>
              <label v-for="theme in FILL_THEMES" :key="theme.id" class="option" :class="{ 'is-on': themeId === theme.id }">
                <input type="radio" name="fill-theme" :value="theme.id" :checked="themeId === theme.id" @change="chooseTheme(theme.id)" />
                <span class="swatch" :data-fill-theme="theme.id" aria-hidden="true"><i class="dot dot--primary" /><i class="dot dot--clay" /><i class="dot dot--surface" /></span>
                <span><strong>{{ theme.label }}</strong><small>{{ theme.description }}</small></span>
              </label>
            </fieldset>
            <p v-if="unknownTheme" class="problem">草稿里的主题“{{ unknownTheme }}”不存在，填写端会用默认主题。选一个预设即可修正。</p>
            <p class="hint">只换强调色和选中底色，浅色、深色下主按钮文字的对比度都不低于 4.5:1。不提供头图和 Logo：它们要上传存储图片，离线演示时外链图片也打不开。</p>
          </div>
        </section>
      </div>

      <aside class="section preview-pane" aria-label="外观预览">
        <div class="preview-head sans">
          <h2>预览</h2>
          <div class="tabs" role="group" aria-label="预览页面">
            <button type="button" :aria-pressed="screen === 'welcome'" @click="screen = 'welcome'">欢迎页</button>
            <button type="button" :aria-pressed="screen === 'question'" @click="screen = 'question'">题目</button>
            <button type="button" :aria-pressed="screen === 'ending'" @click="screen = 'ending'">结束页</button>
          </div>
        </div>

        <div class="phone" :data-fill-theme="themeId">
          <section v-if="screen === 'welcome'" class="p-welcome">
            <h1 :data-empty="definition.meta.title.trim() === '' ? 'true' : undefined">{{ definition.meta.title.trim() || '未命名问卷' }}</h1>
            <p v-if="definition.meta.description" class="p-lead">{{ definition.meta.description }}</p>
            <dl class="p-disclosure sans">
              <dt>这份问卷会记录</dt>
              <dd>按问卷设置自动生成</dd>
            </dl>
            <button type="button" class="button button--primary p-start sans" tabindex="-1">开始填写</button>
          </section>

          <section v-else-if="screen === 'question'" class="p-form">
            <div v-if="showProgress" class="p-progress sans">
              <div class="p-bar"><div class="p-bar-fill" :style="{ width: singleMode ? '80%' : '60%' }" /></div>
              <p>{{ singleMode ? '还剩 1 题 · 不到 1 分钟' : '还剩 2 题 · 不到 1 分钟' }}</p>
            </div>
            <h1 v-if="!singleMode" class="p-block-title">日常使用</h1>
            <div class="p-questions">
              <section class="p-question">
                <h2 class="p-title"><span v-if="showNumber" class="p-number mono">1</span>你多久用一次 AI 工具？<span class="p-required" aria-label="必答">*</span></h2>
                <fieldset class="q-fieldset">
                  <legend class="q-sr">你多久用一次 AI 工具？</legend>
                  <div class="q-options">
                    <label v-for="choice in sampleChoices" :key="choice.value" class="q-option" :class="{ 'is-on': sampleSelected === choice.value }">
                      <input v-model="sampleSelected" type="radio" name="theme-sample" :value="choice.value" tabindex="-1" />
                      <span>{{ choice.label }}</span>
                    </label>
                  </div>
                </fieldset>
              </section>
              <section v-if="!singleMode" class="p-question">
                <h2 class="p-title"><span v-if="showNumber" class="p-number mono">2</span>主要用来做什么？</h2>
                <div class="q-input p-input" aria-hidden="true" />
              </section>
            </div>
            <div class="p-actions sans">
              <button v-if="allowBack" type="button" class="button button--ghost p-nav" tabindex="-1">上一页</button>
              <button type="button" class="button button--primary p-nav p-primary" tabindex="-1">提交</button>
            </div>
          </section>

          <section v-else class="p-done">
            <template v-if="previewEnding">
              <RippleMark class="p-mark" :size="40" mode="static" />
              <h1 :data-empty="previewEnding.title.trim() === '' ? 'true' : undefined">{{ previewEnding.title.trim() || '未填写标题' }}</h1>
              <p v-if="previewEnding.body" class="p-lead">{{ previewEnding.body }}</p>
              <template v-if="redirectHost(previewEnding.redirectUrl)">
                <a v-if="receiptEnabled" class="button button--ghost sans" tabindex="-1">继续</a>
                <p v-else class="p-note sans">提交后跳转到 {{ redirectHost(previewEnding.redirectUrl) }}</p>
              </template>
              <p v-else-if="previewEnding.redirectUrl" class="p-note p-note--bad sans">跳转地址不合格，填写端不会跳转</p>
            </template>
            <p v-else class="p-note sans">还没有结束页</p>
          </section>
        </div>
        <p v-if="screen === 'ending' && endings.length > 1" class="preview-foot sans">共 {{ endings.length }} 个结束页，点左侧某个结束页可切换预览。</p>
        <p class="preview-foot sans">深色效果跟随顶栏的深浅色切换。</p>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.appearance {
  display: flex;
  flex-direction: column;
  gap: var(--space-6);
}

h1 {
  font-size: var(--text-h2);
  line-height: 1.25;
}

h2 {
  font-size: var(--text-h3);
}

.lead {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-6);
  align-items: start;
}

@media (min-width: 960px) {
  .layout {
    grid-template-columns: minmax(0, 1fr) 22rem;
  }

  .preview-pane {
    position: sticky;
    top: calc(var(--topbar-height) + var(--space-4));
  }
}

.forms {
  display: flex;
  flex-direction: column;
  gap: var(--space-6);
  min-width: 0;
}

.group {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
}

.count {
  margin-left: var(--space-1);
  font-family: var(--font-sans);
  font-size: var(--text-sm);
  font-weight: 400;
  color: var(--ink-muted);
}

.card {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-4);
  min-width: 0;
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

.field input,
.field textarea {
  width: 100%;
  min-width: 0;
  min-height: 36px;
  padding: var(--space-2);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  color: var(--ink);
  font-size: var(--text-sm);
  resize: vertical;
}

.field [aria-invalid='true'] {
  border-color: var(--danger);
}

.hint {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.problem {
  margin-top: calc(var(--space-2) * -1);
  font-size: var(--text-label);
  color: var(--danger);
}

.ending-id {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.diagnostics {
  margin: 0;
  padding: 0;
  list-style: none;
  font-size: var(--text-label);
}

.diagnostics [data-severity='error'] {
  color: var(--danger);
}

.diagnostics [data-severity='warning'] {
  color: var(--warning);
}

.diagnostics [data-severity='hint'] {
  color: var(--info);
}

.options {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(12rem, 1fr));
  gap: var(--space-2);
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}

.options legend {
  margin-bottom: var(--space-2);
  font-size: var(--text-label);
  font-weight: 500;
}

.option {
  display: flex;
  align-items: center;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out);
}

.option:hover {
  background: var(--secondary);
}

.option.is-on {
  border-color: var(--ink);
}

.option input {
  flex: none;
  margin: 0;
  accent-color: var(--ink);
}

.option strong,
.option small {
  display: block;
}

.option strong {
  font-size: var(--text-sm);
  font-weight: 500;
}

.option small {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.swatch {
  display: flex;
  flex: none;
}

.dot {
  width: 18px;
  height: 18px;
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
}

.dot + .dot {
  margin-left: -6px;
}

.dot--primary {
  background: var(--primary);
}

.dot--clay {
  background: var(--clay);
}

.dot--surface {
  background: var(--surface);
}

.checks {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-5);
}

.check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}

/* 预览 */
.preview-pane {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
  padding: var(--space-4);
}

.preview-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.tabs {
  display: flex;
  gap: 2px;
  padding: 2px;
  border-radius: var(--radius);
  background: var(--surface-sunken);
  box-shadow: var(--elev-sunken);
}

.tabs button {
  padding: var(--space-1) var(--space-2);
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-muted);
  font-size: var(--text-label);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.tabs button:hover {
  color: var(--ink);
}

.tabs button[aria-pressed='true'] {
  background: var(--surface-raised);
  color: var(--ink);
  box-shadow: var(--elev-2);
}

/* 手机宽度的小预览：填写端是纸面，不加阴影层次。 */
.phone {
  width: 100%;
  max-width: 20rem;
  min-height: 30rem;
  align-self: center;
  padding: var(--space-5) var(--space-4);
  overflow: hidden;
  background: var(--bg);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  color: var(--ink);
  pointer-events: none;
}

/* 示意题可以点，演示选中态。 */
.phone .q-option {
  pointer-events: auto;
}

.phone h1 {
  font-size: var(--text-h3);
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.phone h1[data-empty='true'] {
  color: var(--ink-muted);
}

.p-welcome,
.p-done {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.p-lead {
  font-size: var(--text-sm);
  color: var(--ink-muted);
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.p-mark {
  align-self: flex-start;
}

.p-disclosure {
  margin: 0;
  font-size: var(--text-xs);
}

.p-disclosure dt {
  font-weight: 600;
}

.p-disclosure dd {
  margin: 2px 0 0;
  color: var(--ink-muted);
}

.p-start {
  height: 44px;
}

.p-form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.p-progress p {
  margin-top: var(--space-2);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.p-bar {
  height: 4px;
  overflow: hidden;
  background: var(--secondary);
  border-radius: 2px;
}

.p-bar-fill {
  height: 100%;
  background: var(--clay);
  border-radius: 2px;
  transition: width var(--dur) var(--ease-out);
}

.p-block-title {
  font-size: var(--text-body);
}

.p-questions {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.p-title {
  margin-bottom: var(--space-2);
  font-size: var(--text-body);
  line-height: 1.6;
}

.p-number {
  margin-right: var(--space-2);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.p-required {
  margin-left: var(--space-1);
  color: var(--danger);
}

.p-input {
  height: 44px;
}

.p-actions {
  display: flex;
  gap: var(--space-2);
}

.p-nav {
  flex: 1;
  height: 44px;
}

.p-primary {
  flex: 2;
}

.p-note {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.p-note--bad {
  color: var(--danger);
}

.preview-foot {
  font-size: var(--text-xs);
  color: var(--ink-muted);
  text-align: center;
}

.failure {
  color: var(--danger);
}
</style>
