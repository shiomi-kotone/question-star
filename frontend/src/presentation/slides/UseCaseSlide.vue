<script setup lang="ts">
import UseCaseDiagram from '../diagrams/UseCaseDiagram.vue'

defineProps<{ step: number }>()
</script>

<template>
  <div class="split">
    <UseCaseDiagram />
    <div class="side">
      <p class="deck-small">参与者：<strong>研究者</strong>、<strong>填写者</strong>；外部的<strong>模型服务</strong>只参与 AI 辅助起草。</p>
      <ul class="deck-points">
        <li class="is-key">
          <p class="deck-body"><span class="deck-tag">UC04 → UC03</span> «include»</p>
          <p class="deck-small">每次发布都必须重新编译检查</p>
        </li>
        <li>
          <p class="deck-body"><span class="deck-tag">UC10 → UC04</span> «extend»</p>
          <p class="deck-small">存在未确认的警告或破坏性改动时，才需要确认发布风险</p>
        </li>
        <li>
          <p class="deck-body"><span class="deck-tag">UC09 → UC11</span> «include»</p>
          <p class="deck-small">提交时服务端按快照重放路径，不只相信客户端</p>
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.split {
  display: grid;
  grid-template-columns: 1.5fr 1fr;
  gap: 56px;
  height: 100%;
}

.side {
  display: grid;
  align-content: start;
  gap: 32px;
}

.side strong {
  font-weight: 600;
}
</style>
