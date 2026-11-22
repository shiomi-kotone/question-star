<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { optionValue, visibleOptions } from '../model'
import './widgets.css'

/** QT-03 下拉，用原生 select，手机上会调起系统选择器。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean; visibleChoices?: string[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const choices = computed(() => visibleOptions(props.item, props.visibleChoices))
const selected = computed(() => optionValue(props.modelValue))

function onChange(event: Event) {
  const value = (event.target as HTMLSelectElement).value
  emit('update:modelValue', value === '' ? null : value)
}
</script>

<template>
  <select class="q-input" :aria-label="item.title" :disabled="readonly" @change="onChange">
    <option value="" :selected="selected === undefined">请选择</option>
    <option v-for="choice in choices" :key="choice.value" :value="choice.value" :selected="selected === choice.value">
      {{ choice.label }}
    </option>
  </select>
</template>
