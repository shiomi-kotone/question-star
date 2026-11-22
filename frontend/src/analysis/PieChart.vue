<script setup lang="ts">
import { computed } from 'vue'
import type { OptionStat } from '@/api/analysis'
import { arcPath, chartColor, mergeSmallOptions, pieSlices, sliceLabelPoint } from './charts'
import { formatCount, formatPercent } from './format'

const props = defineProps<{ options: OptionStat[] }>()

const CENTER = 70
const RADIUS = 56

const merged = computed(() => mergeSmallOptions(props.options))
const slices = computed(() =>
  pieSlices(merged.value).map((slice) => ({
    ...slice,
    path: arcPath(CENTER, CENTER, RADIUS, slice.startAngle, slice.endAngle),
    labelAt: sliceLabelPoint(CENTER, CENTER, RADIUS, slice.startAngle, slice.endAngle),
  })),
)
const summary = computed(() => merged.value.map((option) => `${option.label} ${option.count} 份 ${formatPercent(option.percent)}`).join('，'))
</script>

<template>
  <div class="pie sans">
    <svg viewBox="0 0 140 140" role="img" :aria-label="`饼图：${summary}`">
      <g v-for="slice in slices" :key="slice.value">
        <path :d="slice.path" class="slice" :style="{ fill: slice.color }">
          <title>{{ slice.label }}：{{ slice.count }} 份</title>
        </path>
        <text :x="slice.labelAt.x" :y="slice.labelAt.y" class="order mono" text-anchor="middle" dominant-baseline="central">{{ slice.order }}</text>
      </g>
    </svg>
    <ol class="legend">
      <li v-for="(option, index) in merged" :key="option.value">
        <span class="swatch mono" :style="{ background: chartColor(index) }">{{ index + 1 }}</span>
        <span class="label">{{ option.label }}</span>
        <span class="mono">{{ formatCount(option.count) }} 份</span>
        <span class="mono">{{ formatPercent(option.percent) }}</span>
      </li>
    </ol>
  </div>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位“份”“秒”回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.pie {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-5);
}

svg {
  flex: none;
  width: 168px;
  height: 168px;
  max-width: 100%;
}

.slice {
  stroke: var(--surface);
  stroke-width: 2;
}

.order {
  fill: var(--ink);
  font-size: 11px;
  font-weight: 600;
}

.legend {
  display: flex;
  flex: 1 1 14rem;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: var(--text-label);
}

.legend li {
  display: grid;
  grid-template-columns: 20px minmax(0, 1fr) auto 3.75rem;
  gap: var(--space-2);
  align-items: center;
}

.swatch {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  border-radius: var(--radius-sm);
  color: var(--ink);
  font-size: var(--text-xs);
  font-weight: 600;
}

.label {
  overflow-wrap: anywhere;
}

.legend .mono {
  text-align: right;
  white-space: nowrap;
}
</style>
