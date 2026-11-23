<script setup lang="ts">
import { computed } from 'vue'
import type { ResultScaleScore } from '@/api/fill'
import { radarAxes, ringPoints } from './radar'

/**
 * 多维度雷达图（PKG-06）。只用细线和浅底色，不加阴影；数字在下面的列表里，图只帮助看出高低。
 * 画不了（少于 3 个分数、范围不同、有分数没算出来）时什么也不显示。
 */
const props = defineProps<{ scores: ResultScaleScore[]; name: string }>()

const axes = computed(() => radarAxes(props.scores))
const polygon = computed(() => (axes.value ?? []).map((axis) => `${axis.point.x},${axis.point.y}`).join(' '))
const description = computed(() => (axes.value ?? []).map((axis) => `${axis.label}${Math.round(axis.ratio * 100)}%`).join('，'))
const RINGS = [0.25, 0.5, 0.75, 1]

function anchor(x: number): 'start' | 'middle' | 'end' {
  return x > 0.15 ? 'start' : x < -0.15 ? 'end' : 'middle'
}
</script>

<template>
  <figure v-if="axes" class="radar">
    <svg viewBox="-1.95 -1.35 3.9 2.7" role="img" :aria-label="`${name}各维度的相对位置：${description}`">
      <polygon v-for="ring in RINGS" :key="ring" class="ring" :points="ringPoints(axes, ring)" />
      <line v-for="axis in axes" :key="`axis-${axis.label}`" class="axis" x1="0" y1="0" :x2="axis.end.x" :y2="axis.end.y" />
      <polygon class="area" :points="polygon" />
      <circle v-for="axis in axes" :key="`dot-${axis.label}`" class="dot" :cx="axis.point.x" :cy="axis.point.y" r="0.035" />
      <text
        v-for="axis in axes"
        :key="`label-${axis.label}`"
        class="label"
        :x="axis.end.x * 1.12"
        :y="axis.end.y * 1.12 + (axis.end.y > 0.2 ? 0.08 : axis.end.y < -0.2 ? -0.02 : 0.03)"
        :text-anchor="anchor(axis.end.x)"
      >{{ axis.label.length > 8 ? `${axis.label.slice(0, 7)}…` : axis.label }}</text>
    </svg>
    <figcaption class="caption">外圈是满分，每一圈是四分之一。</figcaption>
  </figure>
</template>

<style scoped>
.radar {
  margin: 0 0 var(--space-3);
}

svg {
  display: block;
  width: 100%;
  max-width: 22rem;
  margin: 0 auto;
}

.ring {
  fill: none;
  stroke: var(--line);
  stroke-width: 0.01;
}

.axis {
  stroke: var(--line);
  stroke-width: 0.01;
}

.area {
  fill: var(--clay-tint);
  stroke: var(--primary);
  stroke-width: 0.02;
}

.dot {
  fill: var(--primary);
}

.label {
  fill: var(--ink-muted);
  font-size: 0.13px;
}

.caption {
  margin-top: var(--space-1);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  text-align: center;
}
</style>
