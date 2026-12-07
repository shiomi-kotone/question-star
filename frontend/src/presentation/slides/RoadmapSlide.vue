<script setup lang="ts">
defineProps<{ step: number }>()
const emit = defineEmits<{ goto: [id: string] }>()

const layers = [
  { layer: '需求', labs: '实验一', question: '系统为谁做什么', diagrams: ['用例图'], target: 'usecase' },
  { layer: '结构', labs: '实验二', question: '有哪些对象，怎样关联', diagrams: ['类图', '对象图'], target: 'class-object' },
  { layer: '行为', labs: '实验三至六', question: '对象怎样交互，状态怎样变化', diagrams: ['序列图', '协作图', '状态图', '活动图'], target: 'interaction' },
  { layer: '架构', labs: '实验七', question: '模块怎样划分，部署在哪里', diagrams: ['包图', '构件图', '部署图'], target: 'architecture' },
]
</script>

<template>
  <div class="roadmap">
    <ol class="layers">
      <li v-for="(item, index) in layers" :key="item.layer">
        <button type="button" class="card raised liftable" @click="emit('goto', item.target)">
          <span class="num deck-mono">{{ String(index + 1).padStart(2, '0') }}</span>
          <span class="layer">{{ item.layer }}</span>
          <span class="deck-note">{{ item.labs }}</span>
          <span class="deck-small question">{{ item.question }}</span>
          <span class="diagrams">
            <span v-for="name in item.diagrams" :key="name" class="deck-body">{{ name }}</span>
          </span>
        </button>
        <span v-if="index < layers.length - 1" class="arrow" aria-hidden="true">→</span>
      </li>
    </ol>

    <div class="thread">
      <p class="deck-kicker">贯穿七个实验的两个用例</p>
      <p class="deck-body">
        <span class="deck-tag is-brand">UC04</span> 发布问卷
        <span class="gap" />
        <span class="deck-tag is-brand">UC09</span> 校验并提交答卷
      </p>
    </div>
  </div>
</template>

<style scoped>
.roadmap {
  display: grid;
  grid-template-rows: minmax(0, 1fr) auto;
  gap: 28px;
  height: 100%;
}

.layers {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 36px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.layers li {
  position: relative;
}

.card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: 100%;
  height: 100%;
  padding: 24px 26px;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}

.num {
  font-size: var(--deck-note);
  color: var(--ink-muted);
}

.layer {
  font-family: var(--font-serif);
  font-size: 40px;
  font-weight: 500;
}

.question {
  margin-top: 12px;
}

.diagrams {
  display: grid;
  gap: 0;
  margin-top: auto;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}

.arrow {
  position: absolute;
  top: 50%;
  right: -28px;
  color: var(--ink-muted);
  font-family: var(--font-sans);
  font-size: 24px;
  transform: translateY(-50%);
}

.thread {
  display: grid;
  gap: 8px;
  padding-top: 18px;
  border-top: 1px solid var(--line);
}

.gap {
  display: inline-block;
  width: 48px;
}
</style>
