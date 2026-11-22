<script setup lang="ts">
import type { Item } from '@/protocol/survey'
import { mergeProps, stringProp } from '../model'
import TextBox from '../widgets/TextBox.vue'
import './settings.css'

/** QT-14 知情同意的按钮文案，留空时用默认文案。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

function updateLabel(key: 'agreeLabel' | 'declineLabel', value: string) {
  emit('update:props', mergeProps(props.item, { [key]: value === '' ? undefined : value }))
}
</script>

<template>
  <div class="qs-panel">
    <label class="qs-field">
      <span>同意按钮</span>
      <TextBox class="qs-input" placeholder="同意" :model-value="stringProp(item, 'agreeLabel') ?? ''" @update:model-value="updateLabel('agreeLabel', $event)" />
    </label>
    <label class="qs-field">
      <span>不同意按钮</span>
      <TextBox class="qs-input" placeholder="不同意" :model-value="stringProp(item, 'declineLabel') ?? ''" @update:model-value="updateLabel('declineLabel', $event)" />
    </label>
  </div>
</template>
