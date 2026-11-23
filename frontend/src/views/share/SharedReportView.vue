<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import RippleMark from '@/components/ui/RippleMark.vue'
import ReportView from '@/views/survey/ReportView.vue'

/** 只读分享的研究报告（RPT-05）：不用登录，只有报告本身和打印按钮。 */
const route = useRoute()
const token = computed(() => String(route.params.token))
</script>

<template>
  <div class="shell">
    <header class="brand sans" data-print="hide">
      <RippleMark :size="22" />
      <span>问渠 · 只读分享</span>
    </header>
    <main class="main">
      <ReportView :share-token="token" />
    </main>
  </div>
</template>

<style scoped>
.shell {
  min-height: 100vh;
  background: var(--surface);
}

.brand {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-5);
  border-bottom: 1px solid var(--line);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.main {
  max-width: 64rem;
  margin: 0 auto;
  padding: var(--space-6) var(--space-5);
}

@media (max-width: 640px) {
  .main {
    padding: var(--space-4);
  }
}
</style>
