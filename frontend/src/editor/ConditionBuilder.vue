<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { Choice, Item, SurveyDefinition } from '@/protocol/survey'
import {
  operatorLabels,
  operatorsFor,
  parseExpression,
  toExpression,
  type ConditionGroup,
  type ConditionOperator,
  type ConditionRow,
} from './conditions'

/** 不写表达式也能配置条件（LOG-02）。条件太复杂时退回文本框，不会丢内容。 */
const props = defineProps<{
  definition: SurveyDefinition
  modelValue: string | undefined
  /** 可以引用的题目，通常是当前题之前的题。 */
  candidates: Item[]
  label?: string
}>()

const emit = defineEmits<{ 'update:modelValue': [value: string | undefined] }>()

const parsed = computed<ConditionGroup | null>(() => parseExpression(props.modelValue ?? ''))
const textMode = ref(parsed.value === null)
const draft = ref(props.modelValue ?? '')

watch(
  () => props.modelValue,
  (value) => {
    draft.value = value ?? ''
    if (parseExpression(value ?? '') === null) textMode.value = true
  },
)

const group = computed<ConditionGroup>(() => parsed.value ?? { join: 'and', rows: [] })

function itemOf(code: string) {
  return props.candidates.find((candidate) => candidate.code === code)
}

function choicesOf(code: string): Choice[] {
  const item = itemOf(code)
  return (item?.props?.choices as Choice[] | undefined) ?? []
}

function isBoolean(code: string) {
  const type = itemOf(code)?.type
  return type === 'yes_no' || type === 'consent'
}

function needsValue(row: ConditionRow) {
  return row.operator !== 'isEmpty' && row.operator !== 'notEmpty'
}

function write(rows: ConditionRow[], join = group.value.join) {
  const expression = toExpression({ join, rows }, props.definition)
  emit('update:modelValue', expression || undefined)
}

function addRow() {
  const first = props.candidates.find((candidate) => candidate.code)
  if (!first?.code) return
  const operator = operatorsFor(first)[0]
  write([...group.value.rows, { code: first.code, operator, value: defaultValue(first.code) }])
}

function defaultValue(code: string) {
  if (isBoolean(code)) return 'true'
  return choicesOf(code)[0]?.value ?? ''
}

function updateRow(index: number, patch: Partial<ConditionRow>) {
  const rows = group.value.rows.map((row, position) => (position === index ? { ...row, ...patch } : row))
  write(rows)
}

function changeCode(index: number, code: string) {
  const operator = operatorsFor(itemOf(code))[0]
  updateRow(index, { code, operator, value: defaultValue(code) })
}

function removeRow(index: number) {
  write(group.value.rows.filter((_, position) => position !== index))
}

function commitText() {
  emit('update:modelValue', draft.value.trim() || undefined)
}

function leaveTextMode() {
  if (parseExpression(draft.value) !== null) textMode.value = false
}
</script>

<template>
  <div class="builder">
    <template v-if="!textMode">
      <div v-if="group.rows.length > 1" class="join">
        <label><input type="radio" :checked="group.join === 'and'" @change="write(group.rows, 'and')" /> 全部满足</label>
        <label><input type="radio" :checked="group.join === 'or'" @change="write(group.rows, 'or')" /> 满足任意一个</label>
      </div>
      <div v-for="(row, index) in group.rows" :key="index" class="row">
        <select :value="row.code" aria-label="题目" @change="changeCode(index, ($event.target as HTMLSelectElement).value)">
          <option v-if="!itemOf(row.code)" :value="row.code">{{ row.code }}</option>
          <option v-for="candidate in candidates" :key="candidate.id" :value="candidate.code">{{ candidate.code }} · {{ candidate.title }}</option>
        </select>
        <div class="row-line">
          <select :value="row.operator" aria-label="比较方式" @change="updateRow(index, { operator: ($event.target as HTMLSelectElement).value as ConditionOperator })">
            <option v-for="operator in operatorsFor(itemOf(row.code))" :key="operator" :value="operator">{{ operatorLabels[operator] }}</option>
          </select>
          <template v-if="needsValue(row)">
            <select v-if="isBoolean(row.code)" :value="row.value" aria-label="值" @change="updateRow(index, { value: ($event.target as HTMLSelectElement).value })">
              <option value="true">是</option>
              <option value="false">否</option>
            </select>
            <select v-else-if="choicesOf(row.code).length && row.operator !== 'in'" :value="row.value" aria-label="值" @change="updateRow(index, { value: ($event.target as HTMLSelectElement).value })">
              <option v-for="choice in choicesOf(row.code)" :key="choice.value" :value="choice.value">{{ choice.label }}</option>
            </select>
            <input v-else :value="row.value" :placeholder="row.operator === 'in' ? '用逗号分隔' : '值'" aria-label="值" @change="updateRow(index, { value: ($event.target as HTMLInputElement).value })" />
          </template>
          <button type="button" class="icon" aria-label="删除这个条件" @click="removeRow(index)">×</button>
        </div>
      </div>
      <div class="footer">
        <button type="button" class="add" :disabled="candidates.length === 0" @click="addRow">添加条件</button>
        <button type="button" class="link" @click="textMode = true">写表达式</button>
      </div>
      <p v-if="candidates.length === 0" class="hint">前面还没有可以引用的题目。</p>
    </template>
    <template v-else>
      <textarea v-model="draft" class="mono" rows="3" spellcheck="false" :aria-label="label ?? '表达式'" placeholder="{年级} = &quot;3&quot;" @change="commitText" />
      <div class="footer">
        <span class="hint">变量写在花括号里</span>
        <button type="button" class="link" :disabled="parseExpression(draft) === null" @click="leaveTextMode">用条件构建器</button>
      </div>
    </template>
  </div>
</template>

<style scoped>
.builder {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  font-family: var(--font-sans);
  font-size: var(--text-label);
}

.join {
  display: flex;
  gap: var(--space-4);
}

.row {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-2);
  background: var(--surface);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.row-line {
  display: flex;
  gap: var(--space-1);
}

select,
input,
textarea {
  width: 100%;
  min-width: 0;
  height: 32px;
  padding: 0 var(--space-2);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
}

textarea {
  height: auto;
  padding: var(--space-2);
  resize: vertical;
}

.icon {
  flex: none;
  width: 32px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: transparent;
  cursor: pointer;
}

.footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

.add {
  height: 32px;
  padding: 0 var(--space-3);
  border: 1px dashed var(--ink-muted);
  border-radius: var(--radius);
  background: transparent;
  cursor: pointer;
}

.link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  cursor: pointer;
}

button:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.hint {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}
</style>
