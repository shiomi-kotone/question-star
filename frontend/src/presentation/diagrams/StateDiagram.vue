<script setup lang="ts">
import { lastSegment, openHead, poly } from './geometry'
import type { StateSpec } from './states'

/** 通用状态图：圆角矩形是状态，实线开口箭头是转换，旁边写触发事件和 [监护条件]。 */
defineProps<{ spec: StateSpec }>()
const H = 60
</script>

<template>
  <svg class="uml" :viewBox="`0 0 ${spec.width} ${spec.height}`" role="img" :aria-label="spec.title">
    <circle class="dot" :cx="spec.initial.at[0]" :cy="spec.initial.at[1]" r="10" />
    <path class="line" :d="poly([[spec.initial.at[0], spec.initial.at[1] + 10], spec.initial.to])" />
    <path class="head" :d="openHead([spec.initial.at[0], spec.initial.at[1] + 10], spec.initial.to)" />

    <g v-for="(item, index) in spec.transitions" :key="'t' + index">
      <path class="line" :class="{ 'is-key': item.key }" :d="poly(item.points)" />
      <path class="head" :class="{ 'is-key': item.key }" :d="openHead(...lastSegment(item.points))" />
      <text
        class="t-label"
        :class="[item.anchor === 'end' ? 'end' : item.anchor === 'start' ? '' : 'mid', { 't-key': item.key }]"
        :x="item.at[0]"
        :y="item.at[1]"
      >
        {{ item.label }}
      </text>
    </g>

    <g v-for="state in spec.states" :key="state.name">
      <rect class="box" :class="{ 'is-key': state.key }" :x="state.x" :y="state.y" :width="state.w" :height="H" rx="16" />
      <text class="t mid" :x="state.x + state.w / 2" :y="state.y + H / 2 + 8" style="font-size: 22px">{{ state.name }}</text>
    </g>
  </svg>
</template>
