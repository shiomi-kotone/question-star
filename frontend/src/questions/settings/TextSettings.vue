<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { mergeProps, numberProp, stringProp } from '../model'
import NumberField from './NumberField.vue'
import './settings.css'

/** QT-05、QT-06 文本题设置。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

const minLength = computed(() => numberProp(props.item, 'minLength'))
const maxLength = computed(() => numberProp(props.item, 'maxLength'))

function update(changes: Record<string, unknown>) {
  emit('update:props', mergeProps(props.item, changes))
}

function onFormat(event: Event) {
  const value = (event.target as HTMLSelectElement).value
  update({ format: value === '' ? undefined : value })
}
</script>

<template>
  <div class="qs-panel">
    <label v-if="item.type === 'short_text'" class="qs-field">
      <span>格式</span>
      <select class="qs-input" :value="stringProp(item, 'format') ?? ''" @change="onFormat">
        <option value="">无</option>
        <option value="phone">手机号</option>
        <option value="email">邮箱</option>
        <option value="number">数字</option>
      </select>
    </label>
    <div class="qs-grid">
      <NumberField
        label="最少字数"
        integer
        :min="0"
        :max="maxLength"
        :model-value="minLength"
        @update:model-value="update({ minLength: $event })"
      />
      <NumberField
        label="最多字数"
        integer
        :min="minLength ?? 1"
        :model-value="maxLength"
        @update:model-value="update({ maxLength: $event })"
      />
    </div>
  </div>
</template>
