<script setup lang="ts" generic="T extends string">
/** 页内的文字标签页：无背景，活动项底部一条陶土橙线（设计规范第七节）。 */
defineProps<{ options: { value: T; label: string }[]; label: string }>()
const model = defineModel<T>({ required: true })
</script>

<template>
  <div class="tabs" role="tablist" :aria-label="label">
    <button
      v-for="option in options"
      :key="option.value"
      type="button"
      role="tab"
      class="tab"
      :class="{ 'is-active': model === option.value }"
      :aria-selected="model === option.value"
      @click="model = option.value"
    >
      {{ option.label }}
    </button>
  </div>
</template>

<style scoped>
.tabs {
  display: flex;
  gap: 28px;
  border-bottom: 1px solid var(--line);
}

.tab {
  padding: 6px 0 10px;
  border: 0;
  border-bottom: 3px solid transparent;
  margin-bottom: -1px;
  background: none;
  color: var(--ink-muted);
  font-family: var(--font-sans);
  font-size: var(--deck-small);
  font-weight: 500;
  cursor: pointer;
  transition:
    color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out);
}

.tab:hover {
  color: var(--ink);
}

.tab.is-active {
  border-bottom-color: var(--clay);
  color: var(--ink);
}
</style>
