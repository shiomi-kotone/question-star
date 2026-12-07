<script setup lang="ts">
import { demoUrl } from '../meta'

defineProps<{ step: number }>()

/** 演示步骤（草稿）：在真实系统里重现对象图那件事。具体按钮和页面要在系统里逐步核对。 */
const steps = ['打开演示问卷，当前发布第一版', '用投放链接开始作答', '回到编辑页改一道题，发布第二版', '回到填写页提交', '在答卷详情里看到它属于第一版']
</script>

<template>
  <div class="split">
    <ol class="steps">
      <li v-for="(text, index) in steps" :key="index" :class="{ 'is-key': index === steps.length - 1 }">
        <span class="num deck-mono">{{ String(index + 1).padStart(2, '0') }}</span>
        <span class="deck-body">{{ text }}</span>
      </li>
    </ol>
    <div class="side">
      <p class="deck-small">对照第 5 页的对象图：发布第二版之后，这份答卷仍然对应第一版。</p>
      <a class="button button--ink open" :href="demoUrl" target="_blank" rel="noopener">打开问渠</a>
      <p class="deck-note">演示步骤待在系统里逐步核对</p>
    </div>
  </div>
</template>

<style scoped>
.split {
  display: grid;
  grid-template-columns: 1.3fr 1fr;
  gap: 64px;
  height: 100%;
}

.steps {
  display: grid;
  align-content: start;
  gap: 18px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.steps li {
  display: flex;
  align-items: center;
  gap: 20px;
  padding-bottom: 18px;
  border-bottom: 1px solid var(--line);
}

.num {
  display: grid;
  place-items: center;
  width: 52px;
  height: 38px;
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
  font-size: var(--deck-note);
}

.steps li.is-key .num {
  border-color: var(--clay);
  background: var(--clay-tint);
  color: var(--primary-strong);
}

.side {
  display: grid;
  align-content: start;
  justify-items: start;
  gap: 28px;
}

.open {
  height: 60px;
  padding: 0 36px;
  font-size: var(--deck-small);
}
</style>
