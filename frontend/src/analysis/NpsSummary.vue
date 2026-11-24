<script setup lang="ts">
// 对应功能：ANA-10 NPS 分析
import { computed } from 'vue'
import type { NpsStat } from '@/api/analysis'
import { npsShares } from './charts'
import { formatCount, formatPercent, formatSigned } from './format'

const props = defineProps<{ nps: NpsStat }>()

const shares = computed(() => npsShares(props.nps))

/** 两端用橙和蓝，色觉障碍时也能区分；中间是灰青。 */
const colors = { promoters: 'var(--chart-3)', passives: 'var(--chart-5)', detractors: 'var(--chart-1)' }
</script>

<template>
  <div class="nps sans">
    <p class="score"><span class="mono">{{ formatSigned(nps.score) }}</span><span class="caption">NPS 净值（推荐者占比 − 贬损者占比）</span></p>
    <div class="stack" aria-hidden="true">
      <span v-for="share in shares" v-show="share.percent > 0" :key="share.key" :style="{ flexGrow: share.percent, background: colors[share.key] }" />
    </div>
    <ul class="groups">
      <li v-for="share in shares" :key="share.key">
        <span class="swatch" :style="{ background: colors[share.key] }" />
        <span>{{ share.label }}<small>{{ share.range }}</small></span>
        <span class="mono">{{ formatCount(share.count) }} 人</span>
        <span class="mono">{{ formatPercent(share.percent) }}</span>
      </li>
    </ul>
  </div>
</template>

<style scoped>
/* 等宽字体没有中文字形，单位“份”“秒”回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.nps {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.score {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2) var(--space-3);
}

.score .mono {
  font-size: var(--text-h2);
  font-weight: 700;
  line-height: 1.2;
}

.caption,
small {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

small {
  margin-left: var(--space-2);
}

.stack {
  display: flex;
  gap: 2px;
  height: 12px;
}

.stack span {
  flex-basis: 0;
  min-width: 2px;
  border-radius: var(--radius-sm);
}

.groups {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: 0;
  margin: 0;
  list-style: none;
  font-size: var(--text-label);
}

.groups li {
  display: grid;
  grid-template-columns: 12px minmax(0, 1fr) auto 3.75rem;
  gap: var(--space-2);
  align-items: center;
}

.swatch {
  width: 12px;
  height: 12px;
  border-radius: var(--radius-sm);
}

.groups .mono {
  text-align: right;
  white-space: nowrap;
}
</style>
