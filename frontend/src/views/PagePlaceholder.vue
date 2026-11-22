<script setup lang="ts">
defineProps<{
  pageId: string
  title: string
  summary: string
}>()
</script>

<template>
  <section class="placeholder section">
    <p class="kicker">{{ pageId }}</p>
    <h1>{{ title }}</h1>
    <p class="summary">{{ summary }}</p>
    <p class="note sans">这个页面还没有实现。设计见画布，编号见 docs/页面清单.md。</p>
  </section>
</template>

<style scoped>
.placeholder {
  padding: var(--space-8);
}

h1 {
  margin-top: var(--space-2);
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.summary {
  margin-top: var(--space-2);
  color: var(--ink-muted);
}

.note {
  margin-top: var(--space-6);
  font-size: var(--text-label);
  color: var(--ink-muted);
}
</style>
