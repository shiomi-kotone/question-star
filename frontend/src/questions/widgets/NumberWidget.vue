<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { numberProp } from '../model'
import { parseNumber, useNumberText } from '../numberText'
import './widgets.css'

/** QT-07 数字题，答案是 number，空输入是 null。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const { text } = useNumberText(() => (typeof props.modelValue === 'number' ? props.modelValue : null))

const decimals = computed(() => numberProp(props.item, 'decimals'))
const min = computed(() => numberProp(props.item, 'min'))
const step = computed(() => (decimals.value === undefined ? 'any' : Number(`1e-${decimals.value}`)))

/** 手机数字键盘通常没有负号，允许负数时不指定键盘类型。 */
const inputmode = computed(() => {
  if (min.value === undefined || min.value < 0) return undefined
  return decimals.value === 0 ? 'numeric' : 'decimal'
})

function onInput(event: Event) {
  text.value = (event.target as HTMLInputElement).value
  emit('update:modelValue', parseNumber(text.value))
}
</script>

<template>
  <input
    class="q-input q-input--short"
    type="number"
    :value="text"
    :min="min"
    :max="numberProp(item, 'max')"
    :step="step"
    :inputmode="inputmode"
    :aria-label="item.title"
    :disabled="readonly"
    @input="onInput"
  />
</template>
