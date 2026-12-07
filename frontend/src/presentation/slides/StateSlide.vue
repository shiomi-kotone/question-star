<script setup lang="ts">
import { ref } from 'vue'
import StateDiagram from '../diagrams/StateDiagram.vue'
import { responseStates, surveyStates } from '../diagrams/states'
import SlideTabs from '../parts/SlideTabs.vue'

defineProps<{ step: number }>()

type Which = 'survey' | 'response'
const which = ref<Which>('survey')
const options = [
  { value: 'survey' as const, label: '问卷 SurveyRow' },
  { value: 'response' as const, label: '答卷 ResponseRow' },
]
</script>

<template>
  <div class="split">
    <div class="col">
      <SlideTabs v-model="which" :options="options" label="状态机" />
      <Transition name="uml-fade" mode="out-in">
        <StateDiagram :key="which" :spec="which === 'survey' ? surveyStates : responseStates" />
      </Transition>
    </div>
    <ul v-if="which === 'survey'" class="deck-points side">
      <li><p class="deck-body">发布后从草稿进入收集中</p></li>
      <li><p class="deck-body">收集中可以暂停、结束，结束后可以归档</p></li>
      <li class="is-key">
        <p class="deck-body">再次发布：状态不变</p>
        <p class="deck-small">但会生成新的版本快照</p>
      </li>
    </ul>
    <ul v-else class="deck-points side">
      <li><p class="deck-body">暂存或校验未通过，仍是进行中</p></li>
      <li class="is-key"><p class="deck-body">提交后按质量标记分为已提交或可疑</p></li>
      <li>
        <p class="deck-body">之后可标记无效，或凭回执撤回</p>
        <p class="deck-small">恢复时按质量标记回到原来的类别</p>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.split {
  display: grid;
  grid-template-columns: 1.75fr 1fr;
  gap: 56px;
  height: 100%;
}

.col {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  gap: 20px;
  min-height: 0;
}

.side {
  align-content: start;
  padding-top: 72px;
}
</style>
