<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import {
  addCode,
  deleteCode,
  getCoding,
  saveAnswerCodes,
  suggestCodebook,
  suggestCodes,
  type CodebookSuggestion,
  type CodingView,
} from '@/api/coding'
import type { ApiError } from '@/api/http'
import AiMark from '@/ai/AiMark.vue'
import { useAiStatus } from '@/ai/useAiStatus'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { agreementText, changed, kappaLabel, showAiFor } from './coding'

/**
 * 开放题编码（RSP-07、AI-15）：编码表、逐条编码、AI 建议和一致性。
 * 默认盲审：研究者复核前看不到 AI 对这条回答的建议，复核后再对照。
 */
const props = defineProps<{ surveyId: string; item: { code: string; title: string } | null }>()
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ changed: [] }>()

const PAGE_SIZE = 20
const { ready, reason } = useAiStatus()
const view = shallowRef<CodingView | null>(null)
const page = ref(1)
const failure = ref('')
const notice = ref('')
const blind = ref(true)
const newLabel = ref('')
const selected = ref<Record<number, number[]>>({})
const saving = ref<number | null>(null)
const aiBusy = ref(false)
const suggestion = shallowRef<CodebookSuggestion | null>(null)
const removing = shallowRef<{ id: number; label: string } | null>(null)
const removeOpen = ref(false)

const pages = computed(() => (view.value ? Math.max(1, Math.ceil(view.value.total / PAGE_SIZE)) : 1))
const labelOf = (id: number) => view.value?.codebook.find((code) => code.id === id)?.label ?? String(id)
const pendingAi = computed(() => (view.value ? view.value.total - view.value.aiCoded : 0))

watch(open, (value) => {
  if (value) {
    page.value = 1
    suggestion.value = null
    notice.value = ''
    void load()
  }
})

async function load() {
  if (!props.item) return
  failure.value = ''
  try {
    const data = await getCoding(props.surveyId, props.item.code, page.value, PAGE_SIZE)
    view.value = data
    selected.value = Object.fromEntries(data.answers.map((answer) => [answer.responseId, [...answer.human]]))
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

function toggle(responseId: number, codeId: number) {
  const current = selected.value[responseId] ?? []
  selected.value = { ...selected.value, [responseId]: current.includes(codeId) ? current.filter((id) => id !== codeId) : [...current, codeId] }
}

async function save(responseId: number) {
  if (!props.item) return
  saving.value = responseId
  try {
    await saveAnswerCodes(props.surveyId, props.item.code, responseId, selected.value[responseId] ?? [])
    await load()
    emit('changed')
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    saving.value = null
  }
}

async function add(label: string, description?: string, source: 'human' | 'ai' = 'human') {
  if (!props.item || !label.trim()) return
  failure.value = ''
  try {
    await addCode(props.surveyId, props.item.code, { label: label.trim(), description, source })
    if (source === 'human') newLabel.value = ''
    if (suggestion.value) suggestion.value = { ...suggestion.value, themes: suggestion.value.themes.filter((theme) => theme.label !== label) }
    await load()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

function askRemove(id: number, label: string) {
  removing.value = { id, label }
  removeOpen.value = true
}

async function confirmRemove() {
  if (!removing.value) return
  try {
    await deleteCode(props.surveyId, removing.value.id)
    removeOpen.value = false
    await load()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

async function proposeCodebook() {
  if (!props.item) return
  aiBusy.value = true
  failure.value = ''
  try {
    suggestion.value = await suggestCodebook(props.surveyId, props.item.code)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    aiBusy.value = false
  }
}

async function proposeCodes() {
  if (!props.item) return
  aiBusy.value = true
  failure.value = ''
  notice.value = ''
  try {
    const run = await suggestCodes(props.surveyId, props.item.code)
    notice.value = run.sent === 0 ? '所有回答都已经有 AI 建议了。' : `AI 看了 ${run.sent} 条，给出建议 ${run.coded} 条${run.remaining ? `，还剩 ${run.remaining} 条，可以再点一次` : ''}。`
    await load()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    aiBusy.value = false
  }
}

function go(next: number) {
  page.value = Math.min(Math.max(1, next), pages.value)
  void load()
}
</script>

<template>
  <UiDrawer v-model="open" :title="item ? `开放题编码：${item.title}` : '开放题编码'" width="44rem">
    <div v-if="view" class="body sans">
      <p class="muted">
        共 <span class="mono">{{ view.total }}</span> 条回答，已复核 <span class="mono">{{ view.reviewed }}</span> 条，AI 已建议 <span class="mono">{{ view.aiCoded }}</span> 条。
        研究者保存的编码才算数，AI 的建议单独存放。
      </p>
      <section class="group" aria-labelledby="agreement-title">
        <h3 id="agreement-title">一致性</h3>
        <p>{{ agreementText(view.agreement) }}</p>
        <ul v-if="view.agreement.answers > 0" class="plain">
          <li v-for="code in view.agreement.codes" :key="code.codeId">
            {{ labelOf(code.codeId) }}：κ <span class="mono">{{ code.kappa === null ? '—' : code.kappa.toFixed(2) }}</span>（{{ kappaLabel(code.kappa) }}；两边都选 {{ code.both }}，只有 AI 选 {{ code.aiOnly }}，只有研究者选 {{ code.humanOnly }}）
          </li>
        </ul>
      </section>

      <section class="group" aria-labelledby="codebook-title">
        <h3 id="codebook-title">编码表</h3>
        <ul v-if="view.codebook.length" class="codebook">
          <li v-for="code in view.codebook" :key="code.id" class="code">
            <span class="code-label">{{ code.label }}</span>
            <span class="muted mono">研究者 {{ code.human }} · AI {{ code.ai }}</span>
            <button type="button" class="act" :aria-label="`删除编码 ${code.label}`" @click="askRemove(code.id, code.label)">删除</button>
          </li>
        </ul>
        <p v-else class="muted">还没有编码。可以自己加，也可以让 AI 先看一遍回答，建议几个主题。</p>
        <form class="add" @submit.prevent="add(newLabel)">
          <input v-model="newLabel" type="text" maxlength="20" placeholder="新编码，比如：节省时间" aria-label="新编码名称" />
          <button type="submit" class="button button--ghost" :disabled="!newLabel.trim()">加入</button>
        </form>
        <div class="ai-row">
          <button type="button" class="button button--ghost" :disabled="!ready || aiBusy" @click="proposeCodebook">{{ aiBusy ? '请稍候' : 'AI 建议编码表' }}</button>
          <button type="button" class="button button--ghost" :disabled="!ready || aiBusy || !view.codebook.length || pendingAi === 0" @click="proposeCodes">
            AI 给回答归类<template v-if="pendingAi"> （还剩 {{ pendingAi }} 条）</template>
          </button>
          <span v-if="!ready" class="muted">{{ reason }}</span>
        </div>
        <p class="muted">发给模型的只有这道题的回答文字，邮箱、手机号、长串号码会先换成占位符。</p>
        <ul v-if="suggestion?.themes.length" class="suggestions">
          <li v-for="theme in suggestion.themes" :key="theme.label">
            <AiMark>建议</AiMark>
            <strong>{{ theme.label }}</strong>
            <span class="muted">{{ theme.description }}</span>
            <button type="button" class="act" @click="add(theme.label, theme.description, 'ai')">采纳</button>
          </li>
        </ul>
        <p v-else-if="suggestion" class="muted">AI 没有给出新的主题。</p>
        <p v-if="notice" class="muted" role="status">{{ notice }}</p>
      </section>

      <section class="group" aria-labelledby="answers-title">
        <div class="answers-head">
          <h3 id="answers-title">逐条编码</h3>
          <label class="toggle"><input v-model="blind" type="checkbox" /> 复核前隐藏 AI 建议</label>
        </div>
        <ol class="answers">
          <li v-for="answer in view.answers" :key="answer.responseId" class="answer raised">
            <p class="text">{{ answer.text }}</p>
            <div class="chips" role="group" :aria-label="`给这条回答选编码`">
              <button
                v-for="code in view.codebook"
                :key="code.id"
                type="button"
                class="chip"
                :class="{ 'is-on': (selected[answer.responseId] ?? []).includes(code.id), 'is-ai': showAiFor(answer, blind) && answer.ai.includes(code.id) }"
                :aria-pressed="(selected[answer.responseId] ?? []).includes(code.id)"
                @click="toggle(answer.responseId, code.id)"
              >
                {{ code.label }}<span v-if="showAiFor(answer, blind) && answer.ai.includes(code.id)" class="ai-tag">AI</span>
              </button>
            </div>
            <div class="answer-foot">
              <span class="muted">{{ answer.reviewed ? '已复核' : '未复核' }}<template v-if="showAiFor(answer, blind)"> · 虚线框是 AI 的建议</template></span>
              <span class="answer-actions">
                <button v-if="showAiFor(answer, blind)" type="button" class="act" @click="selected = { ...selected, [answer.responseId]: [...answer.ai] }">采纳 AI 建议</button>
                <button
                  type="button"
                  class="button button--ghost"
                  :disabled="saving === answer.responseId || (answer.reviewed && !changed(selected[answer.responseId] ?? [], answer.human))"
                  @click="save(answer.responseId)"
                >
                  {{ answer.reviewed ? '保存修改' : '确认' }}
                </button>
              </span>
            </div>
          </li>
        </ol>
        <div v-if="pages > 1" class="pager">
          <button type="button" class="act" :disabled="page <= 1" @click="go(page - 1)">上一页</button>
          <span class="mono">{{ page }} / {{ pages }}</span>
          <button type="button" class="act" :disabled="page >= pages" @click="go(page + 1)">下一页</button>
        </div>
      </section>
    </div>
    <p v-if="failure" class="danger sans" role="alert">{{ failure }}</p>

    <UiDialog v-model="removeOpen" title="删除编码" :close-on-scrim="false">
      <p>删除“{{ removing?.label }}”以后，研究者和 AI 打在这个编码上的记录会一起删掉。</p>
      <template #footer>
        <button type="button" class="button button--ghost" data-autofocus @click="removeOpen = false">取消</button>
        <button type="button" class="button button--ink" @click="confirmRemove">删除</button>
      </template>
    </UiDialog>
  </UiDrawer>
</template>

<style scoped>
.body {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  font-size: var(--text-sm);
}

.group {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

h3 {
  margin: 0;
  font-size: var(--text-sm);
}

p {
  margin: 0;
}

.muted {
  color: var(--ink-muted);
}

.plain,
.codebook,
.suggestions,
.answers {
  margin: 0;
  padding: 0;
  list-style: none;
}

.plain {
  padding-left: 1.2em;
  list-style: disc;
}

.code,
.suggestions li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-2) 0;
  border-bottom: 1px solid var(--line);
}

.code-label {
  font-weight: 600;
}

.add,
.ai-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2);
}

.add input {
  flex: 1 1 12rem;
  min-width: 0;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
}

.act {
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary);
  font: inherit;
  cursor: pointer;
}

.act:disabled {
  color: var(--ink-muted);
  cursor: default;
}

.answers-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
}

.answers {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.answer {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
}

.text {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  padding: var(--space-1) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.chip:hover {
  background: var(--secondary);
}

.chip.is-on {
  border-color: var(--ink);
  background: var(--ink);
  color: var(--bg);
}

.chip.is-ai {
  border-style: dashed;
  border-color: var(--info);
}

.ai-tag {
  font-size: var(--text-xs);
  color: var(--info);
}

.chip.is-on .ai-tag {
  color: var(--bg);
}

.answer-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.answer-actions {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.pager {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: var(--space-4);
}

.danger {
  color: var(--danger);
}
</style>
