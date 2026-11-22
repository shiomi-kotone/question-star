<script setup lang="ts">
import { computed } from 'vue'
import type { SummaryResult } from '@/api/analysis'
import { findQuestionType } from '@/questions/registry'
import ResultBody from './ResultBody.vue'
import { formatCount } from './format'

const props = defineProps<{ result: SummaryResult }>()

const typeLabel = computed(() => findQuestionType(props.result.type)?.label ?? props.result.type)
</script>

<template>
  <!-- 浮起层：放在“分题统计”分区里的一张卡。id 供解读依据定位，tabindex 让定位后能把焦点交给它。 -->
  <article :id="result.id" class="card raised" tabindex="-1">
    <header>
      <h3>{{ result.title }}</h3>
      <p class="meta sans">
        <span class="mono">{{ result.code }}</span>
        <span>{{ typeLabel }}</span>
        <span>作答 <span class="mono">{{ formatCount(result.answered) }}</span></span>
        <span>跳过 <span class="mono">{{ formatCount(result.skipped) }}</span></span>
      </p>
    </header>

    <ResultBody :result="result" />
  </article>
</template>

<style scoped>
.card {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-5) var(--space-6);
  scroll-margin-top: calc(var(--topbar-height) + var(--space-4));
  transition:
    box-shadow var(--dur) var(--ease-out),
    border-color var(--dur) var(--ease-out),
    transform var(--dur) var(--ease-out);
  /* 只填充开头，动画结束后不再占住 transform，悬停和定位的抬起才能生效。 */
  animation: card-in var(--dur) var(--ease-out) backwards;
}

/* 从解读依据跳过来时抬起一会儿，告诉用户“是这一张”。类名由 InsightPanel 加上和去掉。 */
.card.is-located {
  border-color: var(--clay);
  box-shadow: var(--elev-3);
  transform: translateY(-1px);
}

@keyframes card-in {
  from {
    opacity: 0;
    transform: translateY(var(--space-1));
  }
}

h3 {
  font-size: var(--text-body);
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

@media (max-width: 640px) {
  .card {
    padding: var(--space-4);
  }
}
</style>
