<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { matrixCell, optionsOf, setMatrixCell } from '../model'
import './widgets.css'

/** QT-12 矩阵单选。按钮显示列的序号，文案在上方统一说明一次，窄屏才放得下。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const rows = computed(() => optionsOf(props.item, 'rows'))
const columns = computed(() => optionsOf(props.item, 'columns'))

function choose(row: string, column: string) {
  emit('update:modelValue', setMatrixCell(props.item, props.modelValue, row, column))
}
</script>

<template>
  <div class="q-matrix" role="group" :aria-label="item.title">
    <p class="q-matrix__key" aria-hidden="true">
      <span v-for="(column, index) in columns" :key="column.value"><b>{{ index + 1 }}</b>{{ column.label }}</span>
    </p>
    <fieldset v-for="row in rows" :key="row.value" class="q-matrix__row">
      <legend>{{ row.label }}</legend>
      <div class="q-levels">
        <button
          v-for="(column, index) in columns"
          :key="column.value"
          type="button"
          class="q-level"
          :aria-label="`${index + 1}，${column.label}`"
          :aria-pressed="matrixCell(modelValue, row.value) === column.value"
          :disabled="readonly"
          @click="choose(row.value, column.value)"
        >
          {{ index + 1 }}
        </button>
      </div>
    </fieldset>
  </div>
</template>
