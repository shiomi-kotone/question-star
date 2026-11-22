<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { levelCount } from '../model'
import './widgets.css'

/** QT-09 星级评分，答案是 1 到 max 的数字。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const count = computed(() => levelCount(props.item, 'max'))
const current = computed(() => (typeof props.modelValue === 'number' ? props.modelValue : 0))
</script>

<template>
  <fieldset class="q-fieldset">
    <legend class="q-sr">{{ item.title }}</legend>
    <div class="q-stars">
      <button
        v-for="n in count"
        :key="n"
        type="button"
        class="q-star"
        :class="{ 'is-filled': n <= current }"
        :aria-label="`第 ${n} 星，共 ${count} 星`"
        :aria-pressed="n === current"
        :disabled="readonly"
        @click="emit('update:modelValue', n)"
      >
        <svg width="28" height="28" viewBox="0 0 24 24" aria-hidden="true">
          <path d="M12 3.5l2.6 5.6 6.1.7-4.5 4.2 1.2 6-5.4-3-5.4 3 1.2-6-4.5-4.2 6.1-.7z" />
        </svg>
      </button>
    </div>
  </fieldset>
</template>
