<script setup lang="ts">
import { computed } from 'vue'
import { solidHead, openHead } from './geometry'
import type { SequenceSpec } from './interactions'

/**
 * 通用序列图：生命线从左到右等距排开，消息从上到下逐行排列。
 * 同步消息是实线加实心箭头，返回消息是虚线加开口箭头；组合片段（alt）画成带标签的框，分支之间用虚线隔开。
 */
const props = withDefaults(defineProps<{ spec: SequenceSpec; width?: number; row?: number }>(), { width: 900, row: 44 })

const TOP = 100
const HEAD_W = 176
const HEAD_H = 48

const columns = computed(() => {
  const count = props.spec.participants.length
  const margin = 76
  const gap = (props.width - margin * 2) / (count - 1)
  return props.spec.participants.map((_, index) => margin + index * gap)
})

/** 每一行的纵坐标。分支标题占半行。 */
const layout = computed(() => {
  const rows: { y: number; kind: 'message' | 'guard'; index: number }[] = []
  let y = TOP + props.row * 0.6
  props.spec.rows.forEach((row, index) => {
    if (row.kind === 'guard') {
      y += props.row * 0.15
      rows.push({ y, kind: 'guard', index })
      y += props.row * 0.75
    } else {
      rows.push({ y, kind: 'message', index })
      y += props.row
    }
  })
  return { rows, bottom: y + 4 }
})

const height = computed(() => layout.value.bottom + 16)

const messages = computed(() =>
  layout.value.rows
    .filter((row) => row.kind === 'message')
    .map((row) => {
      const spec = props.spec.rows[row.index]
      if (spec.kind !== 'message') throw new Error('unreachable')
      const x1 = columns.value[spec.from]
      const x2 = columns.value[spec.to]
      const dir = Math.sign(x2 - x1)
      const start = x1 + dir * 6
      const end = x2 - dir * 6
      return { ...spec, y: row.y, start, end, mid: (x1 + x2) / 2 }
    }),
)

/** 组合片段的框：从第一个分支标题到片段最后一行。 */
const fragment = computed(() => {
  const guards = layout.value.rows.filter((row) => row.kind === 'guard')
  if (guards.length === 0) return null
  const first = guards[0]
  const xs = props.spec.fragmentSpan ?? [1, props.spec.participants.length - 1]
  const left = Math.max(6, columns.value[xs[0]] - 96)
  const right = Math.min(props.width - 6, columns.value[xs[1]] + 96)
  return {
    left,
    right,
    top: first.y - props.row * 0.15 - 6,
    bottom: layout.value.bottom - 6,
    guards: guards.map((row) => {
      const spec = props.spec.rows[row.index]
      return { y: row.y, text: spec.kind === 'guard' ? spec.text : '', first: row === first }
    }),
  }
})
</script>

<template>
  <svg class="uml" :viewBox="`0 0 ${width} ${height}`" role="img" :aria-label="spec.title">
    <!-- 生命线 -->
    <line v-for="(x, index) in columns" :key="'l' + index" class="lifeline" :x1="x" :y1="TOP - 10" :x2="x" :y2="layout.bottom" />

    <!-- 组合片段 -->
    <g v-if="fragment">
      <rect class="fragment" :x="fragment.left" :y="fragment.top" :width="fragment.right - fragment.left" :height="fragment.bottom - fragment.top" />
      <path class="fragment-tag" :d="`M${fragment.left} ${fragment.top} h56 v20 l-10 10 h-46 z`" />
      <text class="t-label" :x="fragment.left + 10" :y="fragment.top + 21" style="font-weight: 600">alt</text>
      <g v-for="(guard, index) in fragment.guards" :key="'g' + index">
        <line v-if="!guard.first" class="guard-line" :x1="fragment.left" :y1="guard.y - 12" :x2="fragment.right" :y2="guard.y - 12" />
        <text class="t-label" :x="fragment.left + 66" :y="guard.y + 8">[{{ guard.text }}]</text>
      </g>
    </g>

    <!-- 消息 -->
    <g v-for="(message, index) in messages" :key="'m' + index">
      <line :class="[message.reply ? 'dash' : 'line', { 'is-key': message.key }]" :x1="message.start" :y1="message.y" :x2="message.end" :y2="message.y" />
      <path v-if="message.reply" class="head" :class="{ 'is-key': message.key }" :d="openHead([message.start, message.y], [message.end, message.y], 12)" />
      <polygon v-else class="solid" :class="{ 'is-key': message.key }" :points="solidHead([message.start, message.y], [message.end, message.y], 12)" />
      <text class="t mid" :class="{ 't-key': message.key }" :x="message.mid" :y="message.y - 9" style="font-size: 17px">
        <tspan class="t-mono" style="font-size: 15px" :class="{ 't-key': message.key }">{{ message.n }}</tspan>
        {{ message.label }}
      </text>
    </g>

    <!-- 生命线头 -->
    <g v-for="(participant, index) in spec.participants" :key="'p' + index">
      <template v-if="participant.actor">
        <path class="figure" :d="`M${columns[index] - 9} ${TOP - 78} a9 9 0 1 0 18 0 a9 9 0 1 0 -18 0 M${columns[index]} ${TOP - 69} v24 M${columns[index] - 17} ${TOP - 61} h34 M${columns[index]} ${TOP - 45} l-14 18 M${columns[index]} ${TOP - 45} l14 18`" />
        <text class="t mid" :x="columns[index]" :y="TOP - 2" style="font-size: 18px">{{ participant.name }}</text>
      </template>
      <template v-else>
        <rect class="box" :class="{ 'is-key': participant.key }" :x="columns[index] - HEAD_W / 2" :y="TOP - HEAD_H - 14" :width="HEAD_W" :height="HEAD_H" />
        <text :class="participant.mono ? 't-mono mid' : 't mid'" :x="columns[index]" :y="TOP - 14 - HEAD_H / 2 + 7" style="font-size: 18px">{{ participant.name }}</text>
      </template>
    </g>
  </svg>
</template>
