<script setup lang="ts">
import { ref } from 'vue'
import ArchitectureDiagram from '../diagrams/ArchitectureDiagram.vue'
import SlideTabs from '../parts/SlideTabs.vue'

defineProps<{ step: number }>()

type Layer = 'package' | 'component' | 'deployment'
const layer = ref<Layer>('package')
const options = [
  { value: 'package' as const, label: '包图' },
  { value: 'component' as const, label: '构件图' },
  { value: 'deployment' as const, label: '部署图' },
]
</script>

<template>
  <div class="split">
    <div class="col">
      <SlideTabs v-model="layer" :options="options" label="架构视图" />
      <Transition name="uml-fade" mode="out-in">
        <ArchitectureDiagram :key="layer" :kind="layer" />
      </Transition>
    </div>
    <ul class="deck-points side">
      <li>
        <p class="deck-body">四个业务包，加一个外部库</p>
        <p class="deck-small">规则核心 com.wenqu.core 不依赖框架，有测试守住</p>
      </li>
      <li>
        <p class="deck-body">两个服务共用规则核心和持久层</p>
        <p class="deck-small">填答包还直接用问卷管理包里的实体和 Mapper</p>
      </li>
      <li class="is-key">
        <p class="deck-body">本机部署</p>
        <ol class="chain deck-small">
          <li>浏览器</li>
          <li>Vite 开发服务 <span class="deck-mono">:5173</span></li>
          <li><span class="deck-mono">/api</span> → Spring Boot <span class="deck-mono">:8088</span></li>
          <li>JDBC → MySQL <span class="deck-mono">:3307</span></li>
        </ol>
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

.chain {
  display: grid;
  gap: 2px;
  margin: 6px 0 0;
  padding: 0;
  list-style: none;
}

.chain li + li::before {
  margin-right: 8px;
  color: var(--ink-muted);
  content: '↓';
}
</style>
