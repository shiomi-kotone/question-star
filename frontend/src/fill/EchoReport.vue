<script setup lang="ts">
import type { Echo } from '@/api/fill'
import { barWidth, itemNote, mineText, optionText, waitingText } from './echo'

/**
 * 回声（FIL-16）：提交后看到同辈的汇总。服务端已经按门槛和小格子规则处理过，这里只负责显示。
 * 填写端保持克制：细线和底色，不加阴影；遮住的选项不画条，避免从长度反推人数。
 */
defineProps<{ echo: Echo; canReturn?: boolean }>()
</script>

<template>
  <section class="echo sans" aria-labelledby="echo-title">
    <h2 id="echo-title">大家怎么回答</h2>
    <p v-if="echo.status === 'waiting'" class="muted">{{ waitingText(echo, canReturn ?? false) }}</p>
    <template v-else>
      <article v-for="item in echo.items" :key="item.code" class="item">
        <h3>{{ item.title }}</h3>
        <p class="muted small">{{ itemNote(item) }}</p>
        <ul class="options">
          <li v-for="option in item.options" :key="option.value" class="option" :class="{ mine: option.mine }">
            <div class="row">
              <span class="label">{{ option.label }}<span v-if="option.mine" class="you">你的选择</span></span>
              <span class="count mono" :class="{ muted: option.suppressed }">{{ optionText(option) }}</span>
            </div>
            <div class="bar" aria-hidden="true"><span class="fill" :style="{ width: `${barWidth(option)}%` }" /></div>
          </li>
        </ul>
        <p v-if="mineText(item)" class="mine-text">{{ mineText(item) }}</p>
      </article>
      <p class="muted small">共 {{ echo.n }} 份答卷，含你这一份。<template v-for="note in echo.notes" :key="note">{{ note }}</template></p>
    </template>
  </section>
</template>

<style scoped>
.echo {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding-top: var(--space-4);
  border-top: 1px solid var(--line);
}

h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

.item {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-bottom: var(--space-4);
  border-bottom: 1px solid var(--line-soft);
}

h3 {
  font-size: var(--text-body);
  font-weight: 500;
  overflow-wrap: anywhere;
}

.muted {
  color: var(--ink-muted);
}

.small {
  font-size: var(--text-sm);
}

.options {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding: 0;
  list-style: none;
}

.option {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.label {
  min-width: 0;
  overflow-wrap: anywhere;
}

.you {
  margin-left: var(--space-2);
  padding: 0 var(--space-1);
  border: 1px solid var(--primary);
  border-radius: var(--radius-sm);
  color: var(--primary);
  font-size: var(--text-xs);
  white-space: nowrap;
}

.count {
  flex: none;
  font-size: var(--text-xs);
}

.bar {
  height: 6px;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  overflow: hidden;
}

.fill {
  display: block;
  height: 100%;
  border-radius: var(--radius-pill);
  background: var(--ink-soft);
}

.option.mine .fill {
  background: var(--primary);
}

.mine-text {
  font-size: var(--text-sm);
}
</style>
