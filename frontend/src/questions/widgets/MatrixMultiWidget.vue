<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { matrixPicks, optionsOf, toggleMatrixPick } from '../model'
import './widgets.css'

/** QT-15 矩阵多选：每一行可以选多列。窄屏下每行是一组复选项。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const rows = computed(() => optionsOf(props.item, 'rows'))
const columns = computed(() => optionsOf(props.item, 'columns'))

function isOn(row: string, column: string): boolean {
  return matrixPicks(props.modelValue, row).includes(column)
}

function toggle(row: string, column: string) {
  emit('update:modelValue', toggleMatrixPick(props.item, props.modelValue, row, column))
}
</script>

<template>
  <div class="q-matrix" role="group" :aria-label="item.title">
    <fieldset v-for="row in rows" :key="row.value" class="q-matrix__row">
      <legend>{{ row.label }}（可多选）</legend>
      <div class="q-options q-options--row">
        <label v-for="column in columns" :key="column.value" class="q-option" :class="{ 'is-on': isOn(row.value, column.value), 'is-readonly': readonly }">
          <input type="checkbox" :checked="isOn(row.value, column.value)" :disabled="readonly" @change="toggle(row.value, column.value)" />
          <span>{{ column.label }}</span>
        </label>
      </div>
    </fieldset>
  </div>
</template>
