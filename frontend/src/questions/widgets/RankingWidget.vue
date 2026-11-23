<script setup lang="ts">
import { computed } from 'vue'
import type { Item } from '@/protocol/survey'
import { optionsOf, rankedValues } from '../model'
import './widgets.css'

/**
 * QT-18 排序：点选项依次排入名次，排好的可以上移、下移、撤回。全用按钮完成，不依赖拖拽，键盘和读屏都能用。
 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const choices = computed(() => optionsOf(props.item))
const ranked = computed(() => rankedValues(props.modelValue, props.item))
const pending = computed(() => choices.value.filter((choice) => !ranked.value.includes(choice.value)))
const rankAll = computed(() => props.item.props?.rankAll !== false)

function labelOf(value: string): string {
  return choices.value.find((choice) => choice.value === value)?.label ?? value
}

function set(next: string[]) {
  emit('update:modelValue', next.length ? next : null)
}

function add(value: string) {
  set([...ranked.value, value])
}

function move(index: number, offset: number) {
  const next = [...ranked.value]
  const target = index + offset
  if (target < 0 || target >= next.length) return
  const moved = next[index] as string
  next[index] = next[target] as string
  next[target] = moved
  set(next)
}

function remove(index: number) {
  set(ranked.value.filter((_, position) => position !== index))
}
</script>

<template>
  <div class="q-ranking">
    <p class="q-hint">{{ rankAll ? `按从先到后的顺序点选全部 ${choices.length} 项` : '按从先到后的顺序点选，可以只排前几名' }}</p>
    <ol v-if="ranked.length" class="q-ranking__list" :aria-label="`${item.title}的排序`">
      <li v-for="(value, index) in ranked" :key="value" class="q-ranking__item">
        <span class="q-ranking__rank mono">{{ index + 1 }}</span>
        <span class="q-ranking__label">{{ labelOf(value) }}</span>
        <button type="button" class="q-icon-button" :disabled="readonly || index === 0" :aria-label="`把${labelOf(value)}上移一名`" @click="move(index, -1)">↑</button>
        <button type="button" class="q-icon-button" :disabled="readonly || index === ranked.length - 1" :aria-label="`把${labelOf(value)}下移一名`" @click="move(index, 1)">↓</button>
        <button type="button" class="q-icon-button" :disabled="readonly" :aria-label="`撤回${labelOf(value)}`" @click="remove(index)">×</button>
      </li>
    </ol>
    <template v-if="pending.length">
      <p v-if="!readonly" class="q-hint">下一个点的排第 {{ ranked.length + 1 }} 名</p>
      <div class="q-options q-options--row" role="group" :aria-label="`${item.title}，待排的选项`">
        <button
          v-for="choice in pending"
          :key="choice.value"
          type="button"
          class="q-option q-ranking__pick"
          :disabled="readonly"
          :aria-label="`把${choice.label}排为第 ${ranked.length + 1} 名`"
          @click="add(choice.value)"
        >
          {{ choice.label }}
        </button>
      </div>
    </template>
  </div>
</template>
