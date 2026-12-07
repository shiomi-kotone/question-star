<script setup lang="ts">
import RippleMark from '@/components/ui/RippleMark.vue'
import { speaker } from '../meta'

defineProps<{ step: number }>()
</script>

<template>
  <div class="cover">
    <div class="text">
      <p class="deck-kicker">软件分析与建模 · 课程答辩</p>
      <h1 class="name">问渠</h1>
      <p class="deck-lead sub">面向研究的问卷系统 —— UML 建模实践</p>
      <p class="deck-small poem">问渠那得清如许，为有源头活水来。</p>
      <p v-if="speaker.name" class="deck-small who">
        {{ speaker.name }}<template v-if="speaker.detail"> · {{ speaker.detail }}</template>
      </p>
    </div>
    <RippleMark class="mark" :size="420" mode="static" />
  </div>
</template>

<style scoped>
.cover {
  display: grid;
  grid-template-columns: 1fr auto;
  align-items: center;
  height: 100%;
  padding: 0 120px;
}

.text {
  display: grid;
  gap: 18px;
}

.name {
  font-family: var(--font-serif);
  font-size: var(--deck-display);
  font-weight: 500;
  line-height: 1.08;
  letter-spacing: -0.02em;
}

.sub {
  color: var(--ink-soft);
}

.poem {
  margin-top: 24px;
  padding-left: 18px;
  border-left: 3px solid var(--clay);
  color: var(--ink-muted);
}

.who {
  margin-top: 40px;
}
</style>
