<script setup lang="ts">
import { parseNumber, useNumberText } from '../numberText'
import './settings.css'

/**
 * 属性面板的数字输入。不合法的中间值（超范围、required 时清空）不提交，失焦后恢复，
 * 所以 props 里不会出现编译不过的数；input 的 min、max 只作提示，靠这里把关。
 */
const props = defineProps<{
  label: string
  modelValue?: number
  min?: number
  max?: number
  integer?: boolean
  required?: boolean
  inline?: boolean
}>()
const emit = defineEmits<{ 'update:modelValue': [value: number | undefined] }>()

const { text, reset } = useNumberText(() => props.modelValue)

function isValid(value: number): boolean {
  if (props.integer && !Number.isInteger(value)) return false
  if (props.min !== undefined && value < props.min) return false
  return props.max === undefined || value <= props.max
}

function onInput(event: Event) {
  text.value = (event.target as HTMLInputElement).value
  const value = parseNumber(text.value)
  if (value === null) {
    if (text.value === '' && !props.required) emit('update:modelValue', undefined)
  } else if (isValid(value)) {
    emit('update:modelValue', value)
  }
}
</script>

<template>
  <label class="qs-field" :class="{ 'qs-field--inline': inline }">
    <span>{{ label }}</span>
    <input
      class="qs-input"
      type="number"
      :value="text"
      :min="min"
      :max="max"
      :step="integer ? 1 : 'any'"
      @input="onInput"
      @blur="reset"
    />
  </label>
</template>
