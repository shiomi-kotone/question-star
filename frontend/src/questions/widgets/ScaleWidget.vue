<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { levelCount, stringProp } from '../model'
import './widgets.css'

/** QT-10 NPS（0 到 10）和 QT-11 李克特（1 到 levels），答案都是数字。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const values = computed(() => {
  if (props.item.type === 'nps') return Array.from({ length: 11 }, (_, index) => index)
  return Array.from({ length: levelCount(props.item, 'levels') }, (_, index) => index + 1)
})
const minLabel = computed(() => stringProp(props.item, 'minLabel'))
const maxLabel = computed(() => stringProp(props.item, 'maxLabel'))

/** 读屏时把两端文案读在首尾的数字后面。 */
function ariaLabel(value: number, index: number): string {
  if (index === 0 && minLabel.value) return `${value}，${minLabel.value}`
  if (index === values.value.length - 1 && maxLabel.value) return `${value}，${maxLabel.value}`
  return String(value)
}
</script>

<template>
  <fieldset class="q-fieldset">
    <legend class="q-sr">{{ item.title }}</legend>
    <div class="q-levels">
      <button
        v-for="(value, index) in values"
        :key="value"
        type="button"
        class="q-level"
        :aria-label="ariaLabel(value, index)"
        :aria-pressed="modelValue === value"
        :disabled="readonly"
        @click="emit('update:modelValue', value)"
      >
        {{ value }}
      </button>
    </div>
    <p v-if="minLabel || maxLabel" class="q-ends">
      <span>{{ minLabel }}</span>
      <span>{{ maxLabel }}</span>
    </p>
  </fieldset>
</template>
