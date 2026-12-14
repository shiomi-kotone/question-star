<script setup lang="ts">
import ActivityDiagram from '../diagrams/ActivityDiagram.vue'

defineProps<{ step: number }>()
</script>

<template>
  <div class="split">
    <ActivityDiagram />
    <ul class="deck-points side">
      <li><p class="deck-body">三条泳道：研究者、问渠系统、填写者</p></li>
      <li>
        <p class="deck-body">两处判断</p>
        <p class="deck-small">发布条件是否满足；提交校验是否通过</p>
      </li>
      <li class="is-key">
        <p class="deck-body">两条回边</p>
        <p class="deck-small">发布有错误或风险未确认就退回；可修正的错误改完再交。回边先进合并节点</p>
      </li>
      <li>
        <p class="deck-body">正在作答的会话按旧快照处理</p>
        <p class="deck-small">即使研究者中途发布了新版本</p>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.split {
  display: grid;
  grid-template-columns: 1.4fr 1fr;
  gap: 56px;
  height: 100%;
}

.side {
  align-content: start;
}
</style>
