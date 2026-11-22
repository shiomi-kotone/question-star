<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { mergeProps, stringProp } from '../model'
import './settings.css'

/** QT-08 日期时间设置。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

const mode = computed(() => stringProp(props.item, 'mode') ?? 'date')
const inputType = computed(() => (mode.value === 'datetime' ? 'datetime-local' : mode.value))

/** 换模式时清掉范围：旧范围的格式和新模式对不上，后端按文本比较会得出错误结果。 */
function onMode(event: Event) {
  emit('update:props', mergeProps(props.item, { mode: (event.target as HTMLSelectElement).value, min: undefined, max: undefined }))
}

function onBound(key: 'min' | 'max', event: Event) {
  const value = (event.target as HTMLInputElement).value
  emit('update:props', mergeProps(props.item, { [key]: value === '' ? undefined : value }))
}
</script>

<template>
  <div class="qs-panel">
    <label class="qs-field">
      <span>类型</span>
      <select class="qs-input" :value="mode" @change="onMode">
        <option value="date">日期</option>
        <option value="datetime">日期和时间</option>
        <option value="time">时间</option>
      </select>
    </label>
    <label class="qs-field">
      <span>最早</span>
      <input class="qs-input" :type="inputType" :value="stringProp(item, 'min') ?? ''" @input="onBound('min', $event)" />
    </label>
    <label class="qs-field">
      <span>最晚</span>
      <input class="qs-input" :type="inputType" :value="stringProp(item, 'max') ?? ''" @input="onBound('max', $event)" />
    </label>
  </div>
</template>
