<script setup lang="ts">
import { computed } from 'vue'
import type { VersionChange } from '@/api/surveys'
import { groupByLevel, showValue } from './diff'

/** 版本对比（MGT-10）的改动列表：按破坏、注意、安全分组，每条写明改了什么、为什么是这个级别，可以展开看前后值。 */
const props = defineProps<{ changes: VersionChange[]; compact?: boolean }>()

const groups = computed(() => groupByLevel(props.changes))
</script>

<template>
  <div class="diff sans">
    <section v-for="group in groups" :key="group.level" class="group" :data-level="group.level">
      <h3>
        <span class="tag">{{ group.label }}</span>
        <span class="count mono">{{ group.entries.length }}</span>
      </h3>
      <p v-if="!compact" class="meaning">{{ group.meaning }}</p>
      <ul>
        <li v-for="(change, index) in group.entries" :key="index" class="change">
          <p class="summary">{{ change.summary }}</p>
          <p class="reason">{{ change.reason }}</p>
          <details v-if="change.details.length" class="details">
            <summary>前后对照</summary>
            <dl>
              <div v-for="(detail, position) in change.details" :key="position" class="row">
                <dt class="mono">{{ detail.field }}</dt>
                <dd><span class="before">{{ showValue(detail.before) }}</span><span class="arrow" aria-label="改成">→</span><span class="after">{{ showValue(detail.after) }}</span></dd>
              </div>
            </dl>
          </details>
        </li>
      </ul>
    </section>
  </div>
</template>

<style scoped>
.diff {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  font-size: var(--text-sm);
}

.group {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

h3 {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

.tag {
  padding: 1px var(--space-2);
  border-radius: var(--radius-pill);
  font-size: var(--text-xs);
  font-weight: 600;
}

.group[data-level='breaking'] .tag {
  background: var(--danger-tint);
  color: var(--danger);
}

.group[data-level='attention'] .tag {
  background: var(--warning-tint);
  color: var(--ink);
}

.group[data-level='safe'] .tag {
  background: var(--success-tint);
  color: var(--success);
}

.count {
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.meaning,
.reason {
  color: var(--ink-muted);
}

ul {
  display: flex;
  flex-direction: column;
  margin: 0;
  padding: 0;
  list-style: none;
}

.change {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: var(--space-2) 0 var(--space-2) var(--space-3);
  border-left: 2px solid var(--line);
}

.group[data-level='breaking'] .change {
  border-left-color: var(--danger);
}

.summary {
  overflow-wrap: anywhere;
}

.details summary {
  width: fit-content;
  color: var(--ink-muted);
  font-size: var(--text-xs);
  cursor: pointer;
}

.details summary:hover {
  color: var(--ink);
}

dl {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: var(--space-1) 0 0;
}

.row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-3);
}

dt {
  min-width: 6em;
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

dd {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1) var(--space-2);
  min-width: 0;
  margin: 0;
  overflow-wrap: anywhere;
}

.before {
  color: var(--ink-muted);
  text-decoration: line-through;
  text-decoration-color: var(--line-ink);
}

.arrow {
  color: var(--ink-muted);
}
</style>
