<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { numberProp, stringProp } from '../model'
import './widgets.css'

/** QT-17 滑块。没拖动前不算回答，滑块淡显；值显示在旁边，键盘方向键也能调。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const min = computed(() => numberProp(props.item, 'min') ?? 0)
const max = computed(() => numberProp(props.item, 'max') ?? 100)
const step = computed(() => {
  const value = numberProp(props.item, 'step')
  return value && value > 0 ? value : 1
})
const value = computed(() => (typeof props.modelValue === 'number' ? props.modelValue : undefined))

function onInput(event: Event) {
  emit('update:modelValue', Number((event.target as HTMLInputElement).value))
}

/** 没选过时点一下滑块也算选择（浏览器不会为没变化的点击发 input 事件）。 */
function onClick(event: Event) {
  if (value.value === undefined) onInput(event)
}
</script>

<template>
  <div class="q-slider" :class="{ 'is-empty': value === undefined }">
    <div class="q-slider__track">
      <input
        type="range"
        :min="min"
        :max="max"
        :step="step"
        :value="value ?? min"
        :disabled="readonly"
        :aria-label="item.title"
        :aria-valuetext="value === undefined ? '还没有选择' : String(value)"
        @input="onInput"
        @click="onClick"
      />
      <output class="q-slider__value mono">{{ value ?? '—' }}</output>
    </div>
    <p class="q-ends" aria-hidden="true">
      <span>{{ stringProp(item, 'minLabel') ?? min }}</span>
      <span>{{ stringProp(item, 'maxLabel') ?? max }}</span>
    </p>
    <p v-if="value === undefined" class="q-hint">拖动或点击滑块选择</p>
  </div>
</template>
