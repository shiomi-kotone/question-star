<script setup lang="ts">
import { computed } from 'vue'

/**
 * 实验二的对象图，分两步：
 * 第 0 步，问卷 s1 已发布第一版，答卷 r1 开始作答时绑定了 v1；
 * 第 1 步，研究者发布第二版，s1 的发布指针移到 v2，r1 仍然指向 v1。
 * 编号沿用报告：问卷 101，版本 201/202，投放 301，答卷 401。字段名以 SurveyEntities.java 为准。
 */
const props = defineProps<{ published: 1 | 2 }>()

const W = 300
const H = 108
const second = computed(() => props.published === 2)

interface Box {
  x: number
  y: number
  h: number
  name: string
  attrs: string[]
}

const s1 = computed<Box>(() => ({
  x: 40,
  y: 172,
  h: H,
  name: 's1 : SurveyRow',
  attrs: ['id = 101', `publishedVersionId = ${second.value ? 202 : 201}`],
}))
const d1: Box = { x: 40, y: 352, h: H, name: 'd1 : DistributionRow', attrs: ['id = 301', 'state = open'] }
const v2: Box = { x: 560, y: 0, h: H, name: 'v2 : VersionRow', attrs: ['id = 202', 'number = 2'] }
const v1: Box = { x: 560, y: 172, h: H, name: 'v1 : VersionRow', attrs: ['id = 201', 'number = 1'] }
const r1: Box = { x: 560, y: 352, h: H, name: 'r1 : ResponseRow', attrs: ['id = 401', 'versionId = 201'] }
</script>

<template>
  <svg class="objects" viewBox="-4 -4 908 468" role="img" :aria-label="second ? '对象图：发布第二版后，答卷 r1 仍然指向 v1' : '对象图：问卷已发布第一版，答卷 r1 绑定 v1'">
    <!-- 普通链接 -->
    <line class="link" x1="190" y1="280" x2="190" y2="352" />
    <text class="link-label" x="204" y="322">投放属于问卷</text>
    <line class="link" x1="340" y1="406" x2="560" y2="406" />
    <text class="link-label" x="372" y="394">答卷来自投放</text>
    <line class="link" x1="340" y1="226" x2="560" y2="226" />
    <g class="appear" :class="{ 'is-shown': second }">
      <line class="link" x1="340" y1="192" x2="560" y2="66" />
    </g>

    <!-- 当前发布：随发布指针移动 -->
    <g class="pointer" :class="{ 'is-shown': !second }">
      <line class="pointer-line" x1="340" y1="226" x2="560" y2="226" />
      <text class="pointer-label" x="372" y="212">当前发布</text>
    </g>
    <g class="pointer" :class="{ 'is-shown': second }">
      <line class="pointer-line" x1="340" y1="192" x2="560" y2="66" />
      <text class="pointer-label" x="360" y="140">当前发布</text>
    </g>

    <!-- 答卷绑定的版本：始终指向 v1 -->
    <line class="bound-line" x1="710" y1="352" x2="710" y2="280" />
    <text class="bound-label" x="724" y="322">答卷绑定的版本</text>

    <!-- 对象 -->
    <g v-for="box in [s1, d1, v1, r1]" :key="box.name">
      <rect class="box" :class="{ 'is-changed': box.name.startsWith('s1') && second }" :x="box.x" :y="box.y" :width="W" :height="box.h" rx="4" />
      <text class="name" :x="box.x + W / 2" :y="box.y + 32">{{ box.name }}</text>
      <line class="divider" :x1="box.x" :y1="box.y + 46" :x2="box.x + W" :y2="box.y + 46" />
      <text v-for="(attr, index) in box.attrs" :key="index" class="attr" :x="box.x + 20" :y="box.y + 76 + index * 25">{{ attr }}</text>
    </g>
    <g class="appear" :class="{ 'is-shown': second }">
      <rect class="box" :x="v2.x" :y="v2.y" :width="W" :height="v2.h" rx="4" />
      <text class="name" :x="v2.x + W / 2" :y="v2.y + 32">{{ v2.name }}</text>
      <line class="divider" :x1="v2.x" :y1="v2.y + 46" :x2="v2.x + W" :y2="v2.y + 46" />
      <text v-for="(attr, index) in v2.attrs" :key="index" class="attr" :x="v2.x + 20" :y="v2.y + 76 + index * 25">{{ attr }}</text>
    </g>
  </svg>
</template>

<style scoped>
.objects {
  display: block;
  width: 100%;
  height: 100%;
  overflow: visible;
}

.box {
  fill: var(--surface-raised);
  stroke: var(--line-ink);
  stroke-width: 1.5;
  transition: stroke var(--dur-slow) var(--ease-in-out);
}

.box.is-changed {
  stroke: var(--clay);
  stroke-width: 2.5;
}

.divider {
  stroke: var(--line-ink);
  stroke-width: 1;
}

.name {
  fill: var(--ink);
  font-family: var(--font-mono);
  font-size: 22px;
  text-anchor: middle;
  text-decoration: underline;
}

.attr {
  fill: var(--ink-soft);
  font-family: var(--font-mono);
  font-size: 20px;
}

.link {
  stroke: var(--ink-muted);
  stroke-width: 1.5;
}

.link-label {
  fill: var(--ink-muted);
  font-family: var(--font-sans);
  font-size: 18px;
}

.pointer-line {
  stroke: var(--clay);
  stroke-width: 5;
  stroke-linecap: round;
}

.pointer-label {
  fill: var(--primary-strong);
  font-family: var(--font-sans);
  font-size: 19px;
  font-weight: 600;
}

.bound-line {
  stroke: var(--info);
  stroke-width: 5;
  stroke-linecap: round;
}

.bound-label {
  fill: var(--info);
  font-family: var(--font-sans);
  font-size: 19px;
  font-weight: 600;
}

/* 出现和移动都只是淡入淡出，说明“发布指针换了位置、多了一个版本”。 */
.appear,
.pointer {
  opacity: 0;
  transition: opacity var(--dur-slow) var(--ease-in-out);
}

.appear.is-shown,
.pointer.is-shown {
  opacity: 1;
}
</style>
