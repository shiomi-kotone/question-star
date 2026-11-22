<script setup lang="ts">
import { computed } from 'vue'
import type { Choice, Item } from '@/protocol/survey'
import { mergeProps, optionsOf } from '../model'
import TextBox from '../widgets/TextBox.vue'
import NumberField from './NumberField.vue'
import { appendOption, hasScores, nextNumericValue, nextRowValue, withScores } from './options'
import './settings.css'

/** QT-12 矩阵的行、列和列分值。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

const rows = computed(() => optionsOf(props.item, 'rows'))
const columns = computed(() => optionsOf(props.item, 'columns'))
const scoring = computed(() => hasScores(columns.value))

function update(key: 'rows' | 'columns', next: Choice[]) {
  emit('update:props', mergeProps(props.item, { [key]: next }))
}

function patch(key: 'rows' | 'columns', list: Choice[], index: number, changes: Partial<Choice>) {
  update(key, list.map((option, i) => (i === index ? { ...option, ...changes } : option)))
}

function remove(key: 'rows' | 'columns', list: Choice[], index: number) {
  update(key, list.filter((_, i) => i !== index))
}

function addRow() {
  update('rows', appendOption(rows.value, nextRowValue(rows.value), `第 ${rows.value.length + 1} 行`))
}

function addColumn() {
  const value = nextNumericValue(columns.value)
  update('columns', appendOption(columns.value, value, `等级 ${value}`))
}

function onScoring(event: Event) {
  update('columns', withScores(columns.value, (event.target as HTMLInputElement).checked))
}
</script>

<template>
  <div class="qs-panel">
    <h4 class="qs-title">行</h4>
    <ul class="qs-list">
      <li v-for="(row, index) in rows" :key="row.value" class="qs-row">
        <TextBox
          class="qs-input"
          :model-value="row.label"
          :aria-label="`第 ${index + 1} 行的文案`"
          @update:model-value="patch('rows', rows, index, { label: $event })"
        />
        <button
          type="button"
          class="qs-icon"
          :aria-label="`删除第 ${index + 1} 行`"
          :disabled="rows.length === 1"
          @click="remove('rows', rows, index)"
        >
          <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
        </button>
      </li>
    </ul>
    <div class="qs-actions">
      <button type="button" class="qs-button qs-button--dashed" @click="addRow">添加行</button>
    </div>

    <h4 class="qs-title">列</h4>
    <ul class="qs-list">
      <li v-for="(column, index) in columns" :key="column.value" class="qs-row">
        <TextBox
          class="qs-input"
          :model-value="column.label"
          :aria-label="`第 ${index + 1} 列的文案`"
          @update:model-value="patch('columns', columns, index, { label: $event })"
        />
        <NumberField
          v-if="scoring"
          inline
          required
          label="分值"
          :model-value="column.score"
          @update:model-value="patch('columns', columns, index, { score: $event })"
        />
        <button
          type="button"
          class="qs-icon"
          :aria-label="`删除第 ${index + 1} 列`"
          :disabled="columns.length === 1"
          @click="remove('columns', columns, index)"
        >
          <svg width="14" height="14" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18" /></svg>
        </button>
      </li>
    </ul>
    <div class="qs-actions">
      <button type="button" class="qs-button qs-button--dashed" @click="addColumn">添加列</button>
    </div>
    <label class="qs-check">
      <input type="checkbox" :checked="scoring" @change="onScoring" />
      列分值
    </label>
  </div>
</template>
