<script setup lang="ts">
import RippleMark from '@/components/ui/RippleMark.vue'

defineProps<{ step: number }>()
</script>

<template>
  <div class="thanks">
    <RippleMark :size="160" mode="static" />
    <h1 class="big">谢谢</h1>
    <p class="deck-lead sub">请老师批评指正</p>
  </div>
</template>

<style scoped>
.thanks {
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 20px;
  height: 100%;
  text-align: center;
}

.big {
  margin-top: 16px;
  font-family: var(--font-serif);
  font-size: var(--deck-display);
  font-weight: 500;
  line-height: 1.08;
}

.sub {
  color: var(--ink-muted);
}
</style>
