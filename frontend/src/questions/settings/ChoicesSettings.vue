<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { Choice, Item } from '@/protocol/survey'
import { mergeProps, numberProp, optionsOf } from '../model'
import TextBox from '../widgets/TextBox.vue'
import NumberField from './NumberField.vue'
import { appendOption, applyBatch, hasScores, moveOption, nextNumericValue, splitLines, withScores } from './options'
import './settings.css'

/** 单选、多选、下拉的选项编辑（EDT-05）。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

const choices = computed(() => optionsOf(props.item))
const isSingle = computed(() => props.item.type === 'single_choice')
const isMultiple = computed(() => props.item.type === 'multiple_choice')
/** QT-18 排序题也用这个面板：只有选项文案，外加“要求排完全部”。 */
const isRanking = computed(() => props.item.type === 'ranking')
const scoring = computed(() => hasScores(choices.value))
const minSelected = computed(() => numberProp(props.item, 'minSelected'))
const maxSelected = computed(() => numberProp(props.item, 'maxSelected'))

const batchOpen = ref(false)
const batchText = ref('')
const batchLines = computed(() => splitLines(batchText.value))

watch(
  () => props.item.id,
  () => {
    batchOpen.value = false
  },
)

function update(changes: Record<string, unknown>) {
  emit('update:props', mergeProps(props.item, changes))
}

/** 选项变少时收紧选择数，否则编译器会报“最多选择数超过了选项总数”。 */
function updateChoices(next: Choice[]) {
  const changes: Record<string, unknown> = { choices: next }
  if (isMultiple.value) {
    for (const key of ['minSelected', 'maxSelected']) {
      const limit = numberProp(props.item, key)
      if (limit !== undefined && limit > next.length) changes[key] = next.length
    }
  }
  update(changes)
}

function patchChoice(index: number, changes: Partial<Choice>) {
  updateChoices(choices.value.map((choice, i) => (i === index ? { ...choice, ...changes } : choice)))
}

function setFlag(index: number, key: 'allowText' | 'exclusive', event: Event) {
  const on = (event.target as HTMLInputElement).checked
  patchChoice(index, { [key]: on ? true : undefined })
}

function addChoice() {
  const value = nextNumericValue(choices.value)
  updateChoices(appendOption(choices.value, value, `选项 ${value}`))
}

function removeChoice(index: number) {
  updateChoices(choices.value.filter((_, i) => i !== index))
}

function toggleBatch() {
  batchOpen.value = !batchOpen.value
  if (batchOpen.value) batchText.value = choices.value.map((choice) => choice.label).join('\n')
}

function submitBatch() {
  updateChoices(applyBatch(choices.value, batchText.value))
  batchOpen.value = false
}

function checked(event: Event): boolean {
  return (event.target as HTMLInputElement).checked
}
</script>

<template>
  <div class="qs-panel">
    <ul class="qs-list">
      <li v-for="(choice, index) in choices" :key="choice.value">
        <div class="qs-row">
          <TextBox
            class="qs-input"
            :model-value="choice.label"
            :aria-label="`选项 ${index + 1} 的文案`"
            @update:model-value="patchChoice(index, { label: $event })"
          />
          <button
            type="button"
            class="qs-icon"
            :aria-label="`上移选项 ${index + 1}`"
            :disabled="index === 0"
            @click="updateChoices(moveOption(choices, index, -1))"
          >
            <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 19V5M6 11l6-6 6 6" /></svg>
          </button>
          <button
            type="button"
            class="qs-icon"
            :aria-label="`下移选项 ${index + 1}`"
            :disabled="index === choices.length - 1"
            @click="updateChoices(moveOption(choices, index, 1))"
          >
            <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M6 13l6 6 6-6" /></svg>
          </button>
          <button
            type="button"
            class="qs-icon"
            :aria-label="`删除选项 ${index + 1}`"
            :disabled="choices.length === 1"
            @click="removeChoice(index)"
          >
            <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
          </button>
        </div>
        <div v-if="item.type !== 'dropdown' && !isRanking" class="qs-row__extra">
          <label class="qs-check">
            <input type="checkbox" :checked="!!choice.allowText" @change="setFlag(index, 'allowText', $event)" />
            允许填写文字
          </label>
          <label v-if="isMultiple" class="qs-check">
            <input type="checkbox" :checked="!!choice.exclusive" @change="setFlag(index, 'exclusive', $event)" />
            互斥项
          </label>
          <NumberField
            v-if="isSingle && scoring"
            inline
            required
            label="分值"
            :model-value="choice.score"
            @update:model-value="patchChoice(index, { score: $event })"
          />
        </div>
      </li>
    </ul>

    <div class="qs-actions">
      <button type="button" class="qs-button qs-button--dashed" @click="addChoice">添加选项</button>
      <button type="button" class="qs-button" :aria-expanded="batchOpen" @click="toggleBatch">批量粘贴</button>
    </div>

    <template v-if="batchOpen">
      <label class="qs-field">
        <span>一行一个选项</span>
        <TextBox v-model="batchText" class="qs-input" multiline rows="6" />
      </label>
      <p class="qs-help">保存后替换上面的选项，文案相同的选项会保留原来的设置。</p>
      <div class="qs-actions">
        <button type="button" class="qs-button qs-button--ink" :disabled="batchLines.length === 0" @click="submitBatch">保存</button>
        <button type="button" class="qs-button" @click="batchOpen = false">取消</button>
      </div>
    </template>

    <label v-if="isRanking" class="qs-check">
      <input type="checkbox" :checked="item.props?.rankAll !== false" @change="update(checked($event) ? { rankAll: undefined, minRanked: undefined } : { rankAll: false })" />
      要求排完全部选项
    </label>
    <NumberField
      v-if="isRanking && item.props?.rankAll === false"
      label="至少排出前几名"
      integer
      :min="1"
      :max="choices.length"
      :model-value="numberProp(item, 'minRanked')"
      @update:model-value="update({ minRanked: $event })"
    />
    <p v-if="isRanking && item.props?.rankAll === false && (numberProp(item, 'minRanked') ?? 0) > choices.length" class="qs-help" role="alert">
      至少要排 {{ numberProp(item, 'minRanked') }} 个，但只有 {{ choices.length }} 个选项，填写者永远排不够，发布时会被拦下。
    </p>
    <label v-if="isSingle" class="qs-check">
      <input type="checkbox" :checked="scoring" @change="updateChoices(withScores(choices, checked($event)))" />
      选项分值
    </label>
    <label v-if="isSingle || isMultiple" class="qs-check">
      <input
        type="checkbox"
        :checked="item.props?.shuffle === true"
        @change="update({ shuffle: checked($event) ? true : undefined })"
      />
      随机排序
    </label>

    <div v-if="isMultiple" class="qs-grid">
      <NumberField
        label="最少选择"
        integer
        :min="1"
        :max="maxSelected ?? choices.length"
        :model-value="minSelected"
        @update:model-value="update({ minSelected: $event })"
      />
      <NumberField
        label="最多选择"
        integer
        :min="minSelected ?? 1"
        :max="choices.length"
        :model-value="maxSelected"
        @update:model-value="update({ maxSelected: $event })"
      />
    </div>
  </div>
</template>
