<script setup lang="ts">
import type { Item } from '@/protocol/survey'
import './widgets.css'

/** QT-13 说明文字。不作答，只显示 title；description 由外层卡片统一显示。 */
defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
</script>

<template>
  <p class="q-note">{{ item.title }}</p>
</template>
