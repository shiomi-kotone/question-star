<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'
import type { OptionStat } from '@/api/analysis'
import { lineGeometry, type LinePoint } from './charts'
import { formatCount, formatPercent } from './format'

/**
 * 折线图（ANA-03）：有先后顺序的选项（打分、量表）各点的占比连成线，看分布的形状（偏高、偏低、两头多）。
 * 单一系列用第一个图表色，线 2px、点 8px，网格线退后；每个点能用键盘聚焦，悬停或聚焦时显示人数和占比。
 */
const props = defineProps<{ options: OptionStat[] }>()

// 画布宽度跟着容器走（手机上不缩小 SVG），文字始终是真实的 11px。
const width = ref(480)
const HEIGHT = 200
const figure = ref<HTMLElement | null>(null)
let observer: ResizeObserver | null = null

onMounted(() => {
  const measure = () => {
    if (figure.value) width.value = Math.min(576, Math.max(200, Math.round(figure.value.clientWidth)))
  }
  measure()
  if (typeof ResizeObserver !== 'undefined' && figure.value) {
    observer = new ResizeObserver(measure)
    observer.observe(figure.value)
  }
})
onBeforeUnmount(() => observer?.disconnect())
const PADDING = { left: 40, right: 16, top: 16, bottom: 36 }

const id = useId()
const geometry = computed(() => lineGeometry(props.options, width.value, HEIGHT, PADDING))
const path = computed(() => geometry.value.points.map((point, index) => `${index === 0 ? 'M' : 'L'} ${point.x} ${point.y}`).join(' '))
const active = ref<LinePoint | null>(null)
const summary = computed(() => props.options.map((option) => `${option.label} ${option.count} 份 ${formatPercent(option.percent)}`).join('，'))
/** 选项多时只给一部分刻度标签，免得挤在一起。 */
const labelEvery = computed(() => Math.max(1, Math.ceil(props.options.length / Math.max(3, Math.floor(width.value / 44)))))

function short(label: string): string {
  return label.length > 6 ? `${label.slice(0, 5)}…` : label
}
</script>

<template>
  <figure ref="figure" class="line sans">
    <svg :viewBox="`0 0 ${width} ${HEIGHT}`" role="img" :aria-label="`折线图：${summary}`" :aria-describedby="`${id}-tip`" @mouseleave="active = null">
      <g class="grid">
        <g v-for="tick in geometry.ticks" :key="tick.percent">
          <line :x1="PADDING.left" :x2="width - PADDING.right" :y1="tick.y" :y2="tick.y" />
          <text :x="PADDING.left - 8" :y="tick.y" text-anchor="end" dominant-baseline="central" class="tick mono">{{ tick.percent }}%</text>
        </g>
      </g>
      <line v-if="active" class="crosshair" :x1="active.x" :x2="active.x" :y1="PADDING.top" :y2="HEIGHT - PADDING.bottom" />
      <path :d="path" class="series" />
      <g v-for="(point, index) in geometry.points" :key="point.value">
        <text
          v-if="index % labelEvery === 0 || index === geometry.points.length - 1"
          :x="point.x"
          :y="HEIGHT - PADDING.bottom + 18"
          text-anchor="middle"
          class="tick"
        >{{ short(point.label) }}</text>
        <circle :cx="point.x" :cy="point.y" r="4" class="dot" :class="{ on: active?.value === point.value }" />
        <!-- 比点大的透明热区，鼠标和键盘都能选中 -->
        <circle
          :cx="point.x"
          :cy="point.y"
          r="14"
          class="hit"
          tabindex="0"
          role="button"
          :aria-label="`${point.label}：${point.count} 份，${formatPercent(point.percent)}`"
          @mouseenter="active = point"
          @focus="active = point"
          @blur="active = null"
        />
      </g>
    </svg>
    <p :id="`${id}-tip`" class="tip" aria-live="polite">
      <template v-if="active">
        <strong>{{ active.label }}</strong> <span class="mono">{{ formatCount(active.count) }} 份 · {{ formatPercent(active.percent) }}</span>
      </template>
      <template v-else>把鼠标移到点上，或用 Tab 键逐个查看。</template>
    </p>
  </figure>
</template>

<style scoped>
.line {
  margin: 0;
}

svg {
  display: block;
  width: 100%;
  max-width: 36rem;
  overflow: visible;
}

.grid line {
  stroke: var(--line);
  stroke-width: 1;
}

.tick {
  fill: var(--ink-muted);
  font-size: 11px;
}

.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.crosshair {
  stroke: var(--ink-muted);
  stroke-width: 1;
  stroke-dasharray: 3 3;
}

.series {
  fill: none;
  stroke: var(--chart-1);
  stroke-width: 2;
  stroke-linejoin: round;
  stroke-linecap: round;
}

.dot {
  fill: var(--chart-1);
  stroke: var(--surface-raised);
  stroke-width: 2;
}

.dot.on {
  r: 5;
}

.hit {
  fill: transparent;
  cursor: pointer;
  outline: none;
}

.hit:focus-visible {
  stroke: var(--ink);
  stroke-width: 1.5;
}

.tip {
  min-height: 1.5em;
  margin-top: var(--space-1);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.tip strong {
  color: var(--ink);
  font-weight: 500;
}
</style>
