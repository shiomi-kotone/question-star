<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { Item } from '@/protocol/survey'
import { mergeProps, numberProp } from '../model'
import TextBox from '../widgets/TextBox.vue'
import NumberField from './NumberField.vue'
import { splitLines } from './options'
import './settings.css'

/** AI 访谈题设置。fallback 由 create() 给定，这里不改，保留在 props 里。 */
const props = defineProps<{ item: Item }>()
const emit = defineEmits<{ 'update:props': [props: Record<string, unknown>] }>()

const goal = computed(() => (typeof props.item.props?.goal === 'string' ? props.item.props.goal : ''))
const topics = computed(() => {
  const list = props.item.props?.forbiddenTopics
  return Array.isArray(list) ? list.filter((topic): topic is string => typeof topic === 'string') : []
})

/** 文本框内容单独保存，否则每次按回车产生的空行都会被 splitLines 去掉，无法换行。 */
const topicsText = ref(topics.value.join('\n'))
watch(topics, (next) => {
  if (splitLines(topicsText.value).join('\n') !== next.join('\n')) topicsText.value = next.join('\n')
})

function update(changes: Record<string, unknown>) {
  emit('update:props', mergeProps(props.item, changes))
}

function onTopics(text: string) {
  topicsText.value = text
  const lines = splitLines(text)
  update({ forbiddenTopics: lines.length > 0 ? lines : undefined })
}
</script>

<template>
  <div class="qs-panel">
    <label class="qs-field">
      <span>访谈目标</span>
      <TextBox class="qs-input" multiline rows="3" :model-value="goal" @update:model-value="update({ goal: $event })" />
    </label>
    <NumberField
      label="最多追问次数"
      integer
      required
      :min="0"
      :max="3"
      :model-value="numberProp(item, 'maxFollowUps')"
      @update:model-value="update({ maxFollowUps: $event })"
    />
    <label class="qs-field">
      <span>禁止涉及的话题（一行一个）</span>
      <TextBox class="qs-input" multiline rows="3" :model-value="topicsText" @update:model-value="onTopics" />
    </label>
    <p class="qs-help">填写者写完回答后，AI 按访谈目标判断要不要追问，每次只问一个简短的开放问题，填写者可以跳过。追问里含有禁止话题的字面词、身份信息或网址时会被丢掉。AI 关闭或不可用时自动退回普通文本题。</p>
  </div>
</template>
