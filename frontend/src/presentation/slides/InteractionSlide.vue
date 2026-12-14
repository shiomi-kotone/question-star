<script setup lang="ts">
import { computed, ref } from 'vue'
import CollaborationDiagram from '../diagrams/CollaborationDiagram.vue'
import { publishCollaboration, publishSequence, submitCollaboration, submitSequence } from '../diagrams/interactions'
import SequenceDiagram from '../diagrams/SequenceDiagram.vue'
import SlideTabs from '../parts/SlideTabs.vue'

defineProps<{ step: number }>()

type Flow = 'publish' | 'submit'
type View = 'sequence' | 'collaboration'
const flow = ref<Flow>('publish')
const view = ref<View>('sequence')

const flows = [
  { value: 'publish' as const, label: 'UC04 发布问卷' },
  { value: 'submit' as const, label: 'UC09 提交答卷' },
]
const views = [
  { value: 'sequence' as const, label: '序列图' },
  { value: 'collaboration' as const, label: '协作图' },
]

const steps: Record<Flow, string[]> = {
  publish: ['锁定问卷，读取草稿和当前发布版本', '编译器检查错误和警告', '服务对比当前发布版本，检查破坏性改动', '写入发布快照，更新发布指针'],
  submit: ['锁定答卷', '按答卷绑定的版本读取快照', '重放路径，校验答案', '通过适用规则后写入结果'],
}

const sequence = computed(() => (flow.value === 'publish' ? publishSequence : submitSequence))
const collaboration = computed(() => (flow.value === 'publish' ? publishCollaboration : submitCollaboration))
</script>

<template>
  <div class="split">
    <div class="col">
      <div class="tabs">
        <SlideTabs v-model="flow" :options="flows" label="用例" />
        <SlideTabs v-model="view" :options="views" label="视图" />
      </div>
      <Transition name="uml-fade" mode="out-in">
        <SequenceDiagram v-if="view === 'sequence'" :key="'s' + flow" :spec="sequence" :row="40" />
        <div v-else :key="'c' + flow" class="collab">
          <CollaborationDiagram :spec="collaboration" />
        </div>
      </Transition>
    </div>
    <div class="side">
      <ol class="deck-points">
        <li v-for="(text, index) in steps[flow]" :key="text" :class="{ 'is-key': index === steps[flow].length - 1 }">
          <p class="deck-body">{{ text }}</p>
        </li>
      </ol>
      <p class="deck-small">序列图看先后顺序，协作图看对象之间的连接；两张图的调用消息和编号相同，协作图不画返回消息。</p>
    </div>
  </div>
</template>

<style scoped>
.split {
  display: grid;
  grid-template-columns: 1.85fr 1fr;
  gap: 56px;
  height: 100%;
}

.col {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  gap: 20px;
  min-height: 0;
}

.collab {
  display: grid;
  align-items: center;
  min-height: 0;
}

.tabs {
  display: flex;
  justify-content: space-between;
  gap: 40px;
}

.side {
  display: grid;
  align-content: start;
  gap: 32px;
  padding-top: 72px;
}
</style>
