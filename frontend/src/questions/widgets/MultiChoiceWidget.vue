<script setup lang="ts">
import { computed } from 'vue'
import type { Choice, Item } from '@/protocol/survey'
import { findEntry, isOptionLimited, optionText, setOptionText, toggleOption, visibleOptions } from '../model'
import TextBox from './TextBox.vue'
import './widgets.css'

/** QT-02 多选，支持互斥项和选择数上限。 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean; visibleChoices?: string[] }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const choices = computed(() => visibleOptions(props.item, props.visibleChoices))

function isOn(choice: Choice): boolean {
  return findEntry(props.modelValue, choice.value) !== undefined
}

function isLimited(choice: Choice): boolean {
  return isOptionLimited(props.item, props.modelValue, choice)
}

function toggle(choice: Choice) {
  emit('update:modelValue', toggleOption(props.item, props.modelValue, choice))
}

function updateText(choice: Choice, text: string) {
  emit('update:modelValue', setOptionText(props.item, props.modelValue, choice.value, text))
}
</script>

<template>
  <fieldset class="q-fieldset">
    <legend class="q-sr">{{ item.title }}</legend>
    <div class="q-options">
      <div v-for="choice in choices" :key="choice.value" class="q-option-item">
        <label
          class="q-option"
          :class="{ 'is-on': isOn(choice), 'is-readonly': readonly, 'is-limited': !readonly && isLimited(choice) }"
        >
          <input
            type="checkbox"
            :value="choice.value"
            :checked="isOn(choice)"
            :disabled="readonly || isLimited(choice)"
            @change="toggle(choice)"
          />
          <span>{{ choice.label }}</span>
        </label>
        <TextBox
          v-if="choice.allowText && isOn(choice)"
          class="q-input"
          :model-value="optionText(findEntry(modelValue, choice.value))"
          :aria-label="`${choice.label}，请补充说明`"
          :disabled="readonly"
          @update:model-value="updateText(choice, $event)"
        />
      </div>
    </div>
  </fieldset>
</template>
