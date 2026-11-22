<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { suggestItems, type ItemSuggestions, type SuggestedItem } from '@/api/ai'
import type { ApiError } from '@/api/http'
import RippleMark from '@/components/ui/RippleMark.vue'
import { blocksInFlowOrder, findBlockOfItem, insertSuggested } from '@/editor/operations'
import { findQuestionType } from '@/questions/registry'
import { useEditorStore } from '@/stores/editor'
import AiMark from './AiMark.vue'
import { useAiStatus } from './useAiStatus'

/** AI 补题（AI-26）：候选题先给人看，勾选后一次插入，算一步撤销。 */
const MAX_HINT = 500

const props = defineProps<{ initialRq?: string | null }>()
const emit = defineEmits<{ inserted: [itemId: string]; cancel: [] }>()
const store = useEditorStore()
const { reason, ready } = useAiStatus()

const questions = computed(() => store.definition?.researchQuestions ?? [])
const blocks = computed(() => (store.definition ? blocksInFlowOrder(store.definition) : []))

function defaultBlockId() {
  const definition = store.definition
  if (!definition) return ''
  const selected = store.selectedItemId ? findBlockOfItem(definition, store.selectedItemId) : undefined
  return selected?.id ?? blocks.value.at(-1)?.id ?? ''
}

const rq = ref<string>(props.initialRq && questions.value.some((entry) => entry.id === props.initialRq) ? props.initialRq : '')
const blockId = ref(defaultBlockId())
const hint = ref('')
const count = ref(4)

const result = shallowRef<ItemSuggestions | null>(null)
const chosen = ref<boolean[]>([])
const generating = ref(false)
const failure = ref('')
const editing = ref(true)

const needsTarget = computed(() => !rq.value && !hint.value.trim())
const chosenCount = computed(() => chosen.value.filter(Boolean).length)

async function generate() {
  if (!store.surveyId) return
  if (needsTarget.value) {
    failure.value = '请选择研究问题，或写一句想补什么'
    return
  }
  generating.value = true
  failure.value = ''
  try {
    // 后端读的是已保存的草稿，所以先保存。
    await store.flush()
    if (store.saveState !== 'saved') {
      failure.value = store.saveError ?? '内容还没有保存完，请稍后再试'
      return
    }
    const response = await suggestItems(store.surveyId, {
      rq: rq.value || null,
      blockId: blockId.value || null,
      hint: hint.value.trim() || null,
      count: count.value,
    })
    result.value = response
    chosen.value = response.items.map(() => true)
    editing.value = false
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    generating.value = false
  }
}

function insert() {
  const current = result.value
  const target = blockId.value
  if (!current || !target) return
  const picked = current.items.filter((_, index) => chosen.value[index]).map((entry) => entry.item)
  if (picked.length === 0) return
  // 生成之后目标题组可能被删了，先检查，不然 mutate 里抛错会留下一步空的撤销记录。
  if (!store.definition?.blocks.some((block) => block.id === target)) {
    failure.value = '目标题组已经不存在，请修改条件后重新生成'
    return
  }
  let firstId = ''
  store.mutate((draft) => {
    firstId = insertSuggested(draft, target, picked)[0]?.id ?? ''
  })
  if (firstId) emit('inserted', firstId)
}

function typeLabel(entry: SuggestedItem) {
  return findQuestionType(entry.item.type)?.label ?? entry.item.type
}

function labels(list: unknown): string[] {
  if (!Array.isArray(list)) return []
  return list.map((entry) => String((entry as { label?: unknown })?.label ?? '')).filter(Boolean)
}

/** 选项预览：选择题列选项，矩阵列行。 */
function preview(entry: SuggestedItem) {
  const choices = labels(entry.item.props?.choices)
  if (choices.length) return `选项：${choices.join('、')}`
  const rows = labels(entry.item.props?.rows)
  if (rows.length) return `行：${rows.join('、')}`
  return ''
}

function rqLabels(entry: SuggestedItem) {
  return (entry.item.rq ?? []).flatMap((id) => {
    const index = questions.value.findIndex((question) => question.id === id)
    return index < 0 ? [] : [`研究问题 ${index + 1}`]
  })
}

function questionLabel(index: number, text: string) {
  return `研究问题 ${index + 1}：${text}`
}
</script>

<template>
  <form v-if="editing" class="form" @submit.prevent="generate">
    <label v-if="questions.length" class="field">
      <span>研究问题</span>
      <select v-model="rq">
        <option value="">不指定</option>
        <option v-for="(question, index) in questions" :key="question.id" :value="question.id">{{ questionLabel(index, question.text) }}</option>
      </select>
    </label>
    <label class="field">
      <span>放到哪个题组</span>
      <select v-model="blockId">
        <option v-for="block in blocks" :key="block.id" :value="block.id">{{ block.title || '未命名题组' }}</option>
      </select>
    </label>
    <label class="field">
      <span>补充说明</span>
      <textarea v-model="hint" rows="3" :maxlength="MAX_HINT" placeholder="比如：想补几道关于运动习惯的题" />
      <small class="mono">{{ hint.length }} / {{ MAX_HINT }}</small>
    </label>
    <fieldset class="field count">
      <legend>数量</legend>
      <label v-for="option in [3, 4, 5]" :key="option" class="count-option">
        <input v-model="count" type="radio" name="suggest-count" :value="option" />
        {{ option }} 道
      </label>
    </fieldset>
    <p v-if="needsTarget" class="muted">请选择研究问题，或写一句想补什么。</p>
    <p v-if="!ready" class="muted">{{ reason }}</p>
    <p v-if="generating" class="waiting" role="status"><RippleMark :size="20" mode="loop" />正在生成，可能需要一分钟。</p>
    <p v-if="failure" class="danger" role="alert">{{ failure }}</p>
    <div class="actions">
      <button type="button" class="button button--ghost" @click="emit('cancel')">取消</button>
      <button type="submit" class="button button--ink" :disabled="!ready || generating || needsTarget || !blockId">{{ generating ? '生成中' : '生成候选' }}</button>
    </div>
  </form>

  <div v-else-if="result" class="form">
    <p class="note">
      <AiMark>AI 建议，勾选后才会加入问卷</AiMark>
      <button type="button" class="link" :disabled="generating" @click="editing = true">修改条件</button>
    </p>
    <p v-if="result.items.length === 0" class="muted">这次没有可用的候选题，可以换个说法再试。</p>
    <label v-for="(entry, index) in result.items" :key="index" class="raised liftable candidate">
      <input v-model="chosen[index]" type="checkbox" :aria-label="`选择：${entry.item.title}`" />
      <span class="candidate-body">
        <span class="tags">
          <span class="tag">{{ typeLabel(entry) }}</span>
          <span v-for="label in rqLabels(entry)" :key="label" class="tag tag--rq">{{ label }}</span>
          <span v-if="entry.item.tags?.includes('background')" class="tag">背景题</span>
        </span>
        <span class="title">{{ entry.item.title }}</span>
        <span v-if="preview(entry)" class="secondary">{{ preview(entry) }}</span>
        <span v-if="entry.reason" class="secondary">{{ entry.reason }}</span>
        <span v-for="(warning, warningIndex) in entry.warnings" :key="warningIndex" class="warning">{{ warning }}</span>
      </span>
    </label>
    <p v-if="result.dropped > 0" class="muted">另有 {{ result.dropped }} 道候选不合格（和已有题目重复、题型不支持或没通过编译检查），已去掉。</p>
    <p class="mono muted">{{ result.model }}</p>
    <p v-if="generating" class="waiting" role="status"><RippleMark :size="20" mode="loop" />正在生成，可能需要一分钟。</p>
    <p v-if="failure" class="danger" role="alert">{{ failure }}</p>
    <div class="actions">
      <button type="button" class="button button--ghost" :disabled="!ready || generating" @click="generate">{{ generating ? '生成中' : '重新生成' }}</button>
      <button type="button" class="button button--ink" :disabled="generating || chosenCount === 0" @click="insert">插入选中的 {{ chosenCount }} 题</button>
    </div>
  </div>
</template>

<style scoped>
.form,
.field {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.form {
  gap: var(--space-4);
}

.field {
  gap: var(--space-1);
  font-weight: 500;
}

textarea,
select {
  width: 100%;
  min-height: 40px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-size: var(--text-sm);
  resize: vertical;
}

small {
  align-self: flex-end;
  font-size: var(--text-xs);
  font-weight: 400;
  color: var(--ink-muted);
}

.count {
  flex-direction: row;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-4);
  padding: 0;
  margin: 0;
  border: 0;
}

.count legend {
  width: 100%;
  padding: 0;
  margin-bottom: var(--space-1);
}

.count-option {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  font-weight: 400;
  cursor: pointer;
}

.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.danger {
  color: var(--danger);
}

.waiting {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.note {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--info-tint);
}

.link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-label);
  font-weight: 500;
  cursor: pointer;
}

.link:hover:not(:disabled) {
  text-decoration: underline;
}

.link:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.candidate {
  display: flex;
  align-items: flex-start;
  gap: var(--space-3);
  padding: var(--space-3) var(--space-4);
  cursor: pointer;
}

.candidate input {
  flex: none;
  width: 16px;
  height: 16px;
  margin-top: 3px;
}

.candidate-body {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.tag {
  padding: 0 var(--space-2);
  border-radius: var(--radius-sm);
  background: var(--secondary);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.tag--rq {
  background: var(--clay-tint);
  color: var(--ink);
}

.title {
  font-weight: 500;
  overflow-wrap: anywhere;
}

.secondary {
  font-size: var(--text-label);
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

.warning {
  font-size: var(--text-label);
  color: var(--warning);
  overflow-wrap: anywhere;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}
</style>
