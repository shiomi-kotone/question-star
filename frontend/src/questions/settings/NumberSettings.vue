<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { mergeProps, numberProp } from '../model'
import NumberField from './NumberField.vue'
import './settings.css'

/** QT-07 数字题设置。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

const min = computed(() => numberProp(props.item, 'min'))
const max = computed(() => numberProp(props.item, 'max'))

function update(changes: Record<string, unknown>) {
  emit('update:props', mergeProps(props.item, changes))
}
</script>

<template>
  <div class="qs-panel">
    <div class="qs-grid">
      <NumberField label="最小值" :max="max" :model-value="min" @update:model-value="update({ min: $event })" />
      <NumberField label="最大值" :min="min" :model-value="max" @update:model-value="update({ max: $event })" />
    </div>
    <NumberField
      label="小数位数"
      integer
      :min="0"
      :max="10"
      :model-value="numberProp(item, 'decimals')"
      @update:model-value="update({ decimals: $event })"
    />
  </div>
</template>
