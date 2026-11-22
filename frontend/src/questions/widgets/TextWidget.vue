<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { numberProp, stringProp } from '../model'
import TextBox from './TextBox.vue'
import './widgets.css'

/** QT-05、QT-06 文本题。ai.interview 用 InterviewWidget。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const multiline = computed(() => props.item.type !== 'short_text')
const text = computed(() => (typeof props.modelValue === 'string' ? props.modelValue : ''))
const format = computed(() => (multiline.value ? undefined : stringProp(props.item, 'format')))

const inputAttrs = computed(() => {
  switch (format.value) {
    case 'phone':
      return { type: 'tel', inputmode: 'tel' }
    case 'email':
      return { type: 'email', inputmode: 'email' }
    case 'number':
      return { type: 'text', inputmode: 'decimal' }
    default:
      return multiline.value ? {} : { type: 'text' }
  }
})
</script>

<template>
  <TextBox
    class="q-input"
    v-bind="inputAttrs"
    :model-value="text"
    :multiline="multiline"
    :rows="multiline ? 4 : undefined"
    :maxlength="numberProp(item, 'maxLength')"
    :aria-label="item.title"
    :disabled="readonly"
    @update:model-value="emit('update:modelValue', $event)"
  />
</template>
