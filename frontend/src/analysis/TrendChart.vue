<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'
import type { TrendDay } from '@/api/analysis'
import { formatCount } from './format'
import { trendLayout, type Rect } from './trend'

/**
 * 回收趋势（ANA-01）：每天开始和完成的答卷数，分组柱状图。
 * 两种颜色在红绿色弱下不好分，完成的柱子另加斜线纹理，图例、悬停说明和数据表都写出名称，不只靠颜色。
 */
const props = defineProps<{ days: TrendDay[] }>()

const HEIGHT = 200
const box = ref<HTMLElement | null>(null)
const width = ref(600)
const active = ref<number | null>(null)
const hatch = `trend-hatch-${useId().replace(/[^a-zA-Z0-9_-]/g, '-')}`
let observer: ResizeObserver | null = null

const layout = computed(() => trendLayout(props.days, width.value, HEIGHT))
const current = computed(() => (active.value === null ? null : (layout.value.groups[active.value] ?? null)))
const total = computed(() => props.days.reduce((sum, day) => ({ started: sum.started + day.started, completed: sum.completed + day.completed }), { started: 0, completed: 0 }))

/** 说明框放在当天上方，靠边时往里收，不超出图的范围。 */
const tooltipStyle = computed(() => {
  const group = current.value
  if (!group) return {}
  const half = 64
  const left = Math.min(Math.max(group.center, half), Math.max(half, width.value - half))
  // 底边落在当天较高那根柱子上方，不超过绘图区顶部。
  const top = Math.max(layout.value.plot.y, Math.min(group.started.y, group.completed.y) - 6)
  return { left: `${left}px`, top: `${top}px` }
})

/** 柱子只把顶上两个角做圆，底边贴着基线。 */
function barPath(rect: Rect): string {
  if (rect.height <= 0) return ''
  const r = Math.min(3, rect.width / 2, rect.height)
  const { x, y, width: w, height: h } = rect
  return `M ${x} ${y + h} V ${y + r} Q ${x} ${y} ${x + r} ${y} H ${x + w - r} Q ${x + w} ${y} ${x + w} ${y + r} V ${y + h} Z`
}

function describe(day: TrendDay): string {
  return `${day.date}：开始 ${day.started} 份，完成 ${day.completed} 份`
}

function focusGroup(index: number) {
  const next = Math.min(Math.max(index, 0), layout.value.groups.length - 1)
  active.value = next
  box.value?.querySelectorAll<SVGGElement>('.day')[next]?.focus()
}

function onKey(event: KeyboardEvent, index: number) {
  const moves: Record<string, number> = { ArrowLeft: index - 1, ArrowRight: index + 1, Home: 0, End: layout.value.groups.length - 1 }
  if (event.key in moves) {
    event.preventDefault()
    focusGroup(moves[event.key])
  }
}

onMounted(() => {
  const element = box.value
  if (!element) return
  width.value = element.clientWidth || width.value
  observer = new ResizeObserver(([entry]) => {
    if (entry.contentRect.width > 0) width.value = entry.contentRect.width
  })
  observer.observe(element)
})

onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <div class="trend sans">
    <ul class="legend" aria-label="图例">
      <li><svg class="swatch" viewBox="0 0 12 12" aria-hidden="true"><rect width="12" height="12" rx="2" class="started-fill" /></svg>开始<span class="mono total">{{ formatCount(total.started) }}</span></li>
      <li><svg class="swatch" viewBox="0 0 12 12" aria-hidden="true"><rect width="12" height="12" rx="2" :style="{ fill: `url(#${hatch})` }" /></svg>完成<span class="mono total">{{ formatCount(total.completed) }}</span></li>
    </ul>

    <div ref="box" class="plot" @mouseleave="active = null">
      <svg :width="width" :height="HEIGHT" :viewBox="`0 0 ${width} ${HEIGHT}`" role="group" aria-label="每天开始和完成的答卷数，用左右方向键逐天查看">
        <defs>
          <pattern :id="hatch" width="5" height="5" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">
            <rect width="5" height="5" class="hatch-fill" />
            <line x1="0" y1="0" x2="0" y2="5" class="hatch-line" />
          </pattern>
        </defs>
        <g class="axis" aria-hidden="true">
          <g v-for="tick in layout.ticks" :key="tick.value">
            <line :x1="layout.plot.x" :x2="layout.plot.x + layout.plot.width" :y1="tick.y" :y2="tick.y" :class="tick.value === 0 ? 'baseline' : 'grid'" />
            <text :x="layout.plot.x - 6" :y="tick.y" text-anchor="end" dominant-baseline="central" class="mono">{{ tick.value }}</text>
          </g>
        </g>
        <g
          v-for="(group, index) in layout.groups"
          :key="group.date"
          class="day"
          tabindex="0"
          role="img"
          :aria-label="describe(group.day)"
          @mouseenter="active = index"
          @focus="active = index"
          @blur="active = null"
          @keydown="onKey($event, index)"
        >
          <rect
            :x="group.center - group.band / 2"
            :y="layout.plot.y"
            :width="group.band"
            :height="layout.plot.height"
            class="hit"
            :class="{ on: active === index }"
          />
          <path :d="barPath(group.started)" class="bar started" />
          <path :d="barPath(group.completed)" class="bar completed" :style="{ fill: `url(#${hatch})` }" />
          <text v-if="group.label" :x="group.center" :y="layout.plot.y + layout.plot.height + 16" text-anchor="middle" class="date mono" aria-hidden="true">
            {{ group.label }}
          </text>
        </g>
      </svg>
      <div v-if="current" class="tooltip" :style="tooltipStyle" aria-hidden="true">
        <p class="mono when">{{ current.date }}</p>
        <p><svg class="swatch" viewBox="0 0 12 12"><rect width="12" height="12" rx="2" class="started-fill" /></svg>开始 <span class="mono">{{ formatCount(current.day.started) }}</span></p>
        <p><svg class="swatch" viewBox="0 0 12 12"><rect width="12" height="12" rx="2" :style="{ fill: `url(#${hatch})` }" /></svg>完成 <span class="mono">{{ formatCount(current.day.completed) }}</span></p>
      </div>
    </div>

    <details class="table-view">
      <summary>查看数据表</summary>
      <div class="scroll" tabindex="0" role="region" aria-label="回收趋势数据表">
        <table>
          <thead>
            <tr><th scope="col">日期</th><th scope="col" class="num">开始</th><th scope="col" class="num">完成</th></tr>
          </thead>
          <tbody>
            <tr v-for="day in days" :key="day.date">
              <td class="mono">{{ day.date }}</td>
              <td class="mono num">{{ formatCount(day.started) }}</td>
              <td class="mono num">{{ formatCount(day.completed) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </details>
  </div>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.trend {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
}

.legend {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-5);
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.legend li {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.total {
  color: var(--ink);
}

.swatch {
  display: inline-block;
  flex: none;
  width: 12px;
  height: 12px;
  overflow: hidden;
}

.started-fill {
  fill: var(--chart-1);
}

.plot {
  position: relative;
  min-width: 0;
}

.plot > svg {
  display: block;
  overflow: visible;
}

.axis text,
.date {
  fill: var(--ink-muted);
  font-size: 11px;
}

.grid {
  stroke: var(--line-soft);
  stroke-width: 1;
}

.baseline {
  stroke: var(--line);
  stroke-width: 1;
}

.hit {
  fill: transparent;
  transition: fill var(--dur-fast) var(--ease-out);
}

.hit.on {
  fill: var(--secondary);
}

.day {
  outline: none;
  cursor: default;
}

.day:focus-visible .hit {
  stroke: var(--ink);
  stroke-width: 1.5;
}

.bar.started {
  fill: var(--chart-1);
}

.hatch-fill {
  fill: var(--chart-2);
}

.hatch-line {
  stroke: var(--surface-raised);
  stroke-width: 1.5;
}

.tooltip {
  position: absolute;
  top: 0;
  z-index: var(--z-sticky);
  min-width: 128px;
  padding: var(--space-2) var(--space-3);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-3);
  font-size: var(--text-label);
  pointer-events: none;
  transform: translate(-50%, -100%);
}

.tooltip p {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  white-space: nowrap;
}

.tooltip .mono:not(.when) {
  margin-left: auto;
}

.when {
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.table-view summary {
  width: fit-content;
  font-size: var(--text-label);
  color: var(--ink-muted);
  cursor: pointer;
}

.scroll {
  max-height: 16rem;
  margin-top: var(--space-2);
  overflow: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-1) var(--space-3);
  border-bottom: 1px solid var(--line);
  text-align: left;
}

th {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

.num {
  text-align: right;
}
</style>
