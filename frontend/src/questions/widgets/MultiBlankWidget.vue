<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { blankText, optionsOf, setBlank } from '../model'
import TextBox from './TextBox.vue'
import './widgets.css'

/** QT-16 多项填空：一题里几个带标签的输入框。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const rows = computed(() => optionsOf(props.item, 'rows'))
</script>

<template>
  <div class="q-blanks" role="group" :aria-label="item.title">
    <label v-for="row in rows" :key="row.value" class="q-blank">
      <span>{{ row.label }}</span>
      <TextBox
        class="q-input"
        :model-value="blankText(modelValue, row.value)"
        :disabled="readonly"
        :aria-label="row.label"
        @update:model-value="emit('update:modelValue', setBlank(item, modelValue, row.value, $event))"
      />
    </label>
  </div>
</template>
