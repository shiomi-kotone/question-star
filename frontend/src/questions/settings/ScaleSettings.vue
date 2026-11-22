<script setup lang="ts">
import type { Item } from '@/protocol/survey'
import { MAX_LEVELS, MIN_LEVELS, mergeProps, numberProp, stringProp } from '../model'
import TextBox from '../widgets/TextBox.vue'
import NumberField from './NumberField.vue'
import './settings.css'

/** QT-09 星级、QT-10 NPS、QT-11 李克特的设置。 */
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
    <NumberField
      v-if="item.type === 'rating'"
      label="星数"
      integer
      required
      :min="MIN_LEVELS"
      :max="MAX_LEVELS"
      :model-value="numberProp(item, 'max')"
      @update:model-value="update({ max: $event })"
    />
    <NumberField
      v-if="item.type === 'likert'"
      label="等级数"
      integer
      required
      :min="MIN_LEVELS"
      :max="MAX_LEVELS"
      :model-value="numberProp(item, 'levels')"
      @update:model-value="update({ levels: $event })"
    />
    <template v-if="item.type !== 'rating'">
      <label class="qs-field">
        <span>最低端文案</span>
        <TextBox class="qs-input" :model-value="stringProp(item, 'minLabel') ?? ''" @update:model-value="updateLabel('minLabel', $event)" />
      </label>
      <label class="qs-field">
        <span>最高端文案</span>
        <TextBox class="qs-input" :model-value="stringProp(item, 'maxLabel') ?? ''" @update:model-value="updateLabel('maxLabel', $event)" />
      </label>
    </template>
  </div>
</template>
