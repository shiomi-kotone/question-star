<script setup lang="ts">
import { computed } from 'vue'
import { nextChoice, setTheme, themeChoice, themeLabels } from '@/theme'

/** 顶栏的主题切换：跟随系统 → 浅色 → 深色。 */
const label = computed(() => themeLabels[themeChoice.value])
const next = computed(() => themeLabels[nextChoice(themeChoice.value)])
</script>

<template>
  <button
    type="button"
    class="theme-toggle sans"
    :aria-label="`主题：${label}，点击切换为${next}`"
    :title="`切换为${next}`"
    @click="setTheme(nextChoice(themeChoice))"
  >
    <span class="dot" :data-choice="themeChoice" aria-hidden="true" />
    {{ label }}
  </button>
</template>

<style scoped>
.theme-toggle {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 var(--space-3);
  color: var(--ink-muted);
  font-size: var(--text-sm);
  background: transparent;
  border: 1px solid var(--line);
  border-radius: 999px;
  cursor: pointer;
  transition:
    color var(--dur-fast) var(--ease-out),
    background-color var(--dur-fast) var(--ease-out);
}

.theme-toggle:hover {
  color: var(--ink);
  background: var(--secondary);
}

.theme-toggle:focus-visible {
  outline: 2px solid var(--ring);
  outline-offset: 2px;
}

/* 半圆表示跟随系统，空心是浅色，实心是深色。 */
.dot {
  position: relative;
  width: 10px;
  height: 10px;
  overflow: hidden;
  border: 1.5px solid currentColor;
  border-radius: 50%;
}

.dot[data-choice='system']::after {
  position: absolute;
  inset: 0 50% 0 0;
  background: currentColor;
  content: '';
}

.dot[data-choice='dark'] {
  background: currentColor;
}
</style>
