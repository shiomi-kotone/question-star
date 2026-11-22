<script setup lang="ts">
import { computed } from 'vue'
import type { NumericStat } from '@/api/analysis'
import { rangePosition } from './charts'
import { formatDecimal } from './format'

const props = defineProps<{ numeric: NumericStat; showRange: boolean }>()

const figures = computed(() => [
  { label: '均值', value: props.numeric.mean },
  { label: '标准差', value: props.numeric.sd },
  { label: '中位数', value: props.numeric.median },
  { label: '最小值', value: props.numeric.min },
  { label: '最大值', value: props.numeric.max },
])

const meanAt = computed(() => rangePosition(props.numeric.mean, props.numeric.min, props.numeric.max))
const medianAt = computed(() => rangePosition(props.numeric.median, props.numeric.min, props.numeric.max))
</script>

<template>
  <div class="numeric sans">
    <dl class="figures">
      <div v-for="figure in figures" :key="figure.label">
        <dt>{{ figure.label }}</dt>
        <dd class="mono">{{ formatDecimal(figure.value) }}</dd>
      </div>
    </dl>
    <div v-if="showRange" class="range">
      <p class="title">分布范围（圆点是均值，竖线是中位数）</p>
      <div class="strip" aria-hidden="true">
        <span class="median" :style="{ left: `${medianAt}%` }" />
        <span class="mean" :style="{ left: `${meanAt}%` }" />
      </div>
      <p class="ends"><span>最小 <span class="mono">{{ formatDecimal(numeric.min) }}</span></span><span>最大 <span class="mono">{{ formatDecimal(numeric.max) }}</span></span></p>
    </div>
  </div>
</template>

<style scoped>
.numeric {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.figures {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(5.5rem, 1fr));
  gap: var(--space-3);
  margin: 0;
}

dt {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

dd {
  margin: 0;
  font-size: var(--text-h3);
  font-weight: 700;
}

.title,
.ends {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.strip {
  position: relative;
  height: 4px;
  margin: var(--space-4) var(--space-2) var(--space-3);
  background: var(--secondary);
  border-radius: 2px;
}

.mean,
.median {
  position: absolute;
  top: 50%;
  transform: translate(-50%, -50%);
}

.mean {
  width: 12px;
  height: 12px;
  border: 2px solid var(--surface);
  border-radius: 50%;
  background: var(--chart-1);
}

.median {
  width: 2px;
  height: 20px;
  background: var(--ink);
}

.ends {
  display: flex;
  justify-content: space-between;
}

.ends .mono {
  color: var(--ink);
}
</style>
