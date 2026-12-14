<script setup lang="ts">
defineProps<{ step: number }>()

const flow = [
  { who: '研究者', text: '描述研究目标' },
  { who: '模型服务', text: '返回问卷定义 JSON' },
  { who: '问卷编译器', text: '协议校验和编译检查', loop: '有错误就交回模型修改，最多修改 2 次' },
  { who: '研究者', text: '预览，确认后才保存', key: true },
]
</script>

<template>
  <div class="ai">
    <div>
      <p class="deck-kicker">AI 辅助起草（UC02）</p>
      <ol class="flow">
        <li v-for="(item, index) in flow" :key="index" class="raised step" :class="{ 'is-key': item.key }">
          <span class="deck-note">{{ item.who }}</span>
          <span class="deck-body">{{ item.text }}</span>
          <span v-if="item.loop" class="deck-note loop">↺ {{ item.loop }}</span>
        </li>
      </ol>
    </div>

    <ul class="bounds">
      <li>
        <p class="deck-body">只做建议</p>
        <p class="deck-small">用户确认后才生效</p>
      </li>
      <li>
        <p class="deck-body">不碰原始答卷</p>
        <p class="deck-small">解读只接收统计结果，输出的数字要经过校验</p>
      </li>
      <li>
        <p class="deck-body">可以关掉</p>
        <p class="deck-small">模型不可用时，设计、发布、填答、分析照常运行</p>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.ai {
  display: grid;
  grid-template-rows: auto auto;
  align-content: space-evenly;
  gap: 56px;
  height: 100%;
}

.flow {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 32px;
  margin: 16px 0 0;
  padding: 0;
  list-style: none;
}

.step {
  position: relative;
  display: grid;
  align-content: start;
  gap: 6px;
  padding: 24px;
}

.step + .step::before {
  position: absolute;
  top: 50%;
  left: -26px;
  color: var(--ink-muted);
  font-family: var(--font-sans);
  font-size: 22px;
  content: '→';
  transform: translateY(-50%);
}

.step.is-key {
  border-top: 3px solid var(--clay);
}

.loop {
  color: var(--warning);
}

.bounds {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 40px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.bounds li {
  display: grid;
  gap: 6px;
  padding-top: 18px;
  border-top: 1px solid var(--line);
}
</style>
