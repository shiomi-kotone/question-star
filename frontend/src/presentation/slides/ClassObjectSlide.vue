<script setup lang="ts">
import { computed } from 'vue'
import ClassDiagram from '../diagrams/ClassDiagram.vue'
import ObjectDiagram from '../parts/ObjectDiagram.vue'
import SlideTabs from '../parts/SlideTabs.vue'

/**
 * 分三步：0 类图；1 对象图，问卷已发布第一版；2 发布第二版。
 * 翻页键按顺序走，也可以点标签页或按钮直接切换。
 */
const props = defineProps<{ step: number }>()
const emit = defineEmits<{ step: [step: number] }>()

type View = 'class' | 'object'
const view = computed<View>({
  get: () => (props.step === 0 ? 'class' : 'object'),
  set: (value) => emit('step', value === 'class' ? 0 : 1),
})
const options = [
  { value: 'class' as const, label: '类图 · 结构' },
  { value: 'object' as const, label: '对象图 · 一个跨版本的实例' },
]
</script>

<template>
  <div class="page">
    <div class="bar">
      <SlideTabs v-model="view" :options="options" label="类图或对象图" />
      <button v-if="step > 0" type="button" class="button button--ghost toggle" @click="emit('step', step === 1 ? 2 : 1)">
        {{ step === 1 ? '发布第二版' : '回到第一版' }}
      </button>
    </div>

    <Transition name="uml-fade" mode="out-in">
      <div v-if="step === 0" key="class" class="split">
        <ClassDiagram />
        <ul class="deck-points side">
          <li><p class="deck-body">四个持久化实体，两个服务</p></li>
          <li class="is-key">
            <p class="deck-body">问卷有两个版本指针</p>
            <p class="deck-small">一个指向草稿，一个指向当前发布的快照</p>
          </li>
          <li class="is-key">
            <p class="deck-body">答卷记下自己的版本</p>
            <p class="deck-small">versionId 在开始作答时写入</p>
          </li>
        </ul>
      </div>

      <div v-else key="object" class="object">
        <div class="diagram">
          <ObjectDiagram :published="step === 1 ? 1 : 2" />
        </div>
        <p class="deck-small caption" aria-live="polite">
          <template v-if="step === 1">s1 已发布第一版，r1 开始作答时绑定了 v1。</template>
          <template v-else><strong>发布第二版：</strong>s1 的发布指针移到 v2，r1 仍然指向 v1。</template>
        </p>
      </div>
    </Transition>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  gap: 18px;
  height: 100%;
}

.bar {
  display: flex;
  align-items: end;
  justify-content: space-between;
}

.toggle {
  height: 44px;
  margin-bottom: 6px;
  font-size: var(--deck-note);
}

.split {
  display: grid;
  grid-template-columns: 1fr 360px;
  gap: 48px;
  min-height: 0;
}

.side {
  align-content: start;
  padding-top: 12px;
}

.object {
  display: grid;
  grid-template-rows: minmax(0, 1fr) auto;
  gap: 12px;
  min-height: 0;
  padding: 0 120px;
}

.diagram {
  min-height: 0;
}

.caption {
  text-align: center;
}

.caption strong {
  color: var(--primary-strong);
  font-weight: 600;
}
</style>
