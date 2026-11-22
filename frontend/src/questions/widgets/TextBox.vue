<script setup lang="ts">
import { computed } from 'vue'

/** 用 v-model 绑定，中文输入法拼写途中不会把拼音写进答案或撤销历史。其余属性透传给输入框。 */
const props = defineProps<{ modelValue: string; multiline?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const text = computed({
  get: () => props.modelValue,
  set: (value: string) => emit('update:modelValue', value),
})
</script>

<template>
  <textarea v-if="multiline" v-model="text" />
  <input v-else v-model="text" />
</template>
