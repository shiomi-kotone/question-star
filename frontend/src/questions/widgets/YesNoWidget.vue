<script setup lang="ts">
import { computed, useId } from 'vue'
import type { Item } from '@/protocol/survey'
import { stringProp } from '../model'
import './widgets.css'

/** QT-04 是否题，答案是 true 或 false。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const name = useId()
const options = computed(() => [
  { value: true, label: stringProp(props.item, 'yesLabel') ?? '是' },
  { value: false, label: stringProp(props.item, 'noLabel') ?? '否' },
])
</script>

<template>
  <fieldset class="q-fieldset">
    <legend class="q-sr">{{ item.title }}</legend>
    <div class="q-options q-options--row">
      <label
        v-for="option in options"
        :key="String(option.value)"
        class="q-option"
        :class="{ 'is-on': modelValue === option.value, 'is-readonly': readonly }"
      >
        <input
          type="radio"
          :name="name"
          :checked="modelValue === option.value"
          :disabled="readonly"
          @change="emit('update:modelValue', option.value)"
        />
        <span>{{ option.label }}</span>
      </label>
    </div>
  </fieldset>
</template>
