<script setup lang="ts">
import type { Item } from '@/protocol/survey'
import { mergeProps, numberProp, stringProp } from '../model'
import TextBox from '../widgets/TextBox.vue'
import NumberField from './NumberField.vue'
import './settings.css'

/** QT-17 滑块的范围、步长和两端文案。范围是否合理由编译器检查。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

function update(changes: Record<string, unknown>) {
  emit('update:props', mergeProps(props.item, changes))
}

function updateLabel(key: 'minLabel' | 'maxLabel', value: string) {
  update({ [key]: value === '' ? undefined : value })
}
</script>

<template>
  <div class="qs-panel">
    <NumberField label="最小值" required :model-value="numberProp(item, 'min') ?? 0" @update:model-value="update({ min: $event })" />
    <NumberField label="最大值" required :model-value="numberProp(item, 'max') ?? 100" @update:model-value="update({ max: $event })" />
    <NumberField label="步长" required :min="0" :model-value="numberProp(item, 'step') ?? 1" @update:model-value="update({ step: $event })" />
    <label class="qs-field">
      <span>最低端文案</span>
      <TextBox class="qs-input" :model-value="stringProp(item, 'minLabel') ?? ''" @update:model-value="updateLabel('minLabel', $event)" />
    </label>
    <label class="qs-field">
      <span>最高端文案</span>
      <TextBox class="qs-input" :model-value="stringProp(item, 'maxLabel') ?? ''" @update:model-value="updateLabel('maxLabel', $event)" />
    </label>
  </div>
</template>
