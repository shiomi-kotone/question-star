<script setup lang="ts">
import { computed, useId } from 'vue'
import type { Choice, Item } from '@/protocol/survey'
import { optionText, optionValue, visibleOptions } from '../model'
import TextBox from './TextBox.vue'
import './widgets.css'

/** QT-01 单选。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean; visibleChoices?: string[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const name = useId()
const choices = computed(() => visibleOptions(props.item, props.visibleChoices))
const selected = computed(() => optionValue(props.modelValue))

function select(choice: Choice) {
  emit('update:modelValue', choice.allowText ? { value: choice.value, text: '' } : choice.value)
}

function updateText(choice: Choice, text: string) {
  emit('update:modelValue', { value: choice.value, text })
}
</script>

<template>
  <fieldset class="q-fieldset">
    <legend class="q-sr">{{ item.title }}</legend>
    <div class="q-options">
      <div v-for="choice in choices" :key="choice.value" class="q-option-item">
        <label class="q-option" :class="{ 'is-on': selected === choice.value, 'is-readonly': readonly }">
          <input
            type="radio"
            :name="name"
            :value="choice.value"
            :checked="selected === choice.value"
            :disabled="readonly"
            @change="select(choice)"
          />
          <span>{{ choice.label }}</span>
        </label>
        <TextBox
          v-if="choice.allowText && selected === choice.value"
          class="q-input"
          :model-value="optionText(modelValue)"
          :aria-label="`${choice.label}，请补充说明`"
          :disabled="readonly"
          @update:model-value="updateText(choice, $event)"
        />
      </div>
    </div>
  </fieldset>
</template>
