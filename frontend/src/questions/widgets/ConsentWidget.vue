<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { stringProp } from '../model'
import './widgets.css'

/** QT-14 知情同意。未作答时“同意”是主按钮，作答后选中项用深色填充。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const undecided = computed(() => props.modelValue !== true && props.modelValue !== false)
</script>

<template>
  <div class="q-actions" role="group" :aria-label="item.title">
    <button
      type="button"
      class="q-action"
      :class="{ 'q-action--primary': undecided }"
      :aria-pressed="modelValue === true"
      :disabled="readonly"
      @click="emit('update:modelValue', true)"
    >
      {{ stringProp(item, 'agreeLabel') ?? '同意' }}
    </button>
    <button
      type="button"
      class="q-action"
      :aria-pressed="modelValue === false"
      :disabled="readonly"
      @click="emit('update:modelValue', false)"
    >
      {{ stringProp(item, 'declineLabel') ?? '不同意' }}
    </button>
  </div>
</template>
