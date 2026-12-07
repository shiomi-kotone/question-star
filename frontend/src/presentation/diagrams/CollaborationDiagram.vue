<script setup lang="ts">
import { actor, solidHead, type Point } from './geometry'
import type { CollaborationSpec } from './interactions'

/**
 * 通用协作图：参与者—页面—服务竖着排，服务两侧是规则处理和数据访问。
 * 对象之间的实线是链接，链接旁的短箭头和编号是消息，1.1.x 表示服务层的分步调用。
 */
defineProps<{ spec: CollaborationSpec }>()

const boxes = {
  page: { x: 340, y: 48, w: 220, h: 58 },
  service: { x: 340, y: 300, w: 220, h: 58 },
  left: { x: 20, y: 300, w: 200, h: 58 },
  right: { x: 680, y: 300, w: 200, h: 58 },
}

const links: [Point, Point][] = [
  [[118, 77], [340, 77]],
  [[450, 106], [450, 300]],
  [[220, 329], [340, 329]],
  [[560, 329], [680, 329]],
]

/** 每条消息的箭头和文字位置，顺序和 spec.messages 一致。 */
const arrows: { from: Point; to: Point; at: Point; anchor: 'mid' | 'start' }[] = [
  { from: [176, 50], to: [286, 50], at: [231, 36], anchor: 'mid' },
  { from: [476, 168], to: [476, 238], at: [494, 210], anchor: 'start' },
  { from: [586, 288], to: [656, 288], at: [621, 270], anchor: 'mid' },
  { from: [314, 288], to: [244, 288], at: [279, 270], anchor: 'mid' },
  { from: [586, 372], to: [656, 372], at: [621, 402], anchor: 'mid' },
]
</script>

<template>
  <svg class="uml" viewBox="0 0 900 420" role="img" :aria-label="spec.title">
    <line v-for="(link, index) in links" :key="'k' + index" class="line" :x1="link[0][0]" :y1="link[0][1]" :x2="link[1][0]" :y2="link[1][1]" />

    <g v-for="(message, index) in spec.messages" :key="'m' + index">
      <line class="line" :class="{ 'is-key': message.key }" :x1="arrows[index].from[0]" :y1="arrows[index].from[1]" :x2="arrows[index].to[0]" :y2="arrows[index].to[1]" />
      <polygon class="solid" :class="{ 'is-key': message.key }" :points="solidHead(arrows[index].from, arrows[index].to, 12)" />
      <text class="t" :class="[arrows[index].anchor === 'mid' ? 'mid' : '', { 't-key': message.key }]" :x="arrows[index].at[0]" :y="arrows[index].at[1]" style="font-size: 17px">
        <tspan class="t-mono" style="font-size: 15px" :class="{ 't-key': message.key }">{{ message.n }}</tspan>
        {{ message.label }}
      </text>
    </g>

    <path class="figure" :d="actor(86, 30)" />
    <text class="t mid" x="86" y="132" style="font-size: 18px">{{ spec.actor }}</text>

    <g>
      <rect class="box" :x="boxes.page.x" :y="boxes.page.y" :width="boxes.page.w" :height="boxes.page.h" />
      <text class="t mid u" x="450" :y="boxes.page.y + 36" style="font-size: 19px">{{ spec.page }}</text>
      <rect class="box is-key" :x="boxes.service.x" :y="boxes.service.y" :width="boxes.service.w" :height="boxes.service.h" />
      <text class="t-mono mid u" x="450" :y="boxes.service.y + 36">{{ spec.service }}</text>
      <rect class="box" :x="boxes.left.x" :y="boxes.left.y" :width="boxes.left.w" :height="boxes.left.h" />
      <text class="mid u" :class="/^[A-Za-z]/.test(spec.left) ? 't-mono' : 't'" x="120" :y="boxes.left.y + 36" style="font-size: 18px">{{ spec.left }}</text>
      <rect class="box" :x="boxes.right.x" :y="boxes.right.y" :width="boxes.right.w" :height="boxes.right.h" />
      <text class="t mid u" x="780" :y="boxes.right.y + 36" style="font-size: 19px">{{ spec.right }}</text>
    </g>
  </svg>
</template>
