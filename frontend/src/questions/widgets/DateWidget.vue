<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { stringProp } from '../model'
import './widgets.css'

/** QT-08 日期时间，用原生输入控件。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const inputType = computed(() => {
  const mode = stringProp(props.item, 'mode')
  if (mode === 'datetime') return 'datetime-local'
  return mode === 'time' ? 'time' : 'date'
})

function onInput(event: Event) {
  const value = (event.target as HTMLInputElement).value
  emit('update:modelValue', value === '' ? null : value)
}
</script>

<template>
  <input
    class="q-input q-input--short"
    :type="inputType"
    :value="typeof modelValue === 'string' ? modelValue : ''"
    :min="stringProp(item, 'min')"
    :max="stringProp(item, 'max')"
    :aria-label="item.title"
    :disabled="readonly"
    @input="onInput"
  />
</template>
