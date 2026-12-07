<script setup lang="ts">
import { actor, lastSegment, openHead, poly, type Point } from './geometry'

/**
 * 实验一的用例图。用例编号和名称沿用实验报告（UC01～UC11），主线 UC04、UC09 用陶土橙标出。
 * 布局：左列研究者和填写者直接发起的用例，右列被包含、扩展的用例和 AI 起草。
 */
interface UseCase {
  id: string
  name: string
  cx: number
  cy: number
  rx: number
  key?: boolean
}

const RY = 26
const cases: UseCase[] = [
  { id: 'UC01', name: '创建与编辑草稿', cx: 310, cy: 120, rx: 135 },
  { id: 'UC04', name: '发布问卷', cx: 310, cy: 245, rx: 135, key: true },
  { id: 'UC05', name: '管理投放', cx: 310, cy: 320, rx: 135 },
  { id: 'UC06', name: '查看分析与导出', cx: 310, cy: 395, rx: 135 },
  { id: 'UC07', name: '打开问卷并开始作答', cx: 310, cy: 460, rx: 135 },
  { id: 'UC08', name: '保存作答进度', cx: 310, cy: 525, rx: 135 },
  { id: 'UC09', name: '校验并提交答卷', cx: 310, cy: 590, rx: 135, key: true },
  { id: 'UC02', name: 'AI 辅助起草', cx: 625, cy: 75, rx: 130 },
  { id: 'UC03', name: '编译检查', cx: 625, cy: 170, rx: 130 },
  { id: 'UC10', name: '确认发布风险', cx: 625, cy: 290, rx: 130 },
  { id: 'UC11', name: '重放路径并校验答案', cx: 625, cy: 590, rx: 130 },
]

const researcherHand: Point = [74, 212]
const respondentHand: Point = [74, 472]

/** 参与者和用例之间的关联（实线，无箭头）。 */
const associations: Point[][] = [
  [researcherHand, [140, 75], [495, 75]],
  [researcherHand, [175, 120]],
  [researcherHand, [495, 170]],
  [researcherHand, [175, 245]],
  [researcherHand, [175, 320]],
  [researcherHand, [175, 395]],
  [respondentHand, [175, 460]],
  [respondentHand, [175, 525]],
  [respondentHand, [175, 590]],
  [[755, 75], [818, 82]],
]

/** 包含和扩展（虚线，开口箭头指向被包含的用例或被扩展的基础用例）。 */
const relations: { points: Point[]; label: string; at: Point }[] = [
  { points: [[445, 245], [525, 187]], label: '«include»', at: [492, 236] },
  { points: [[495, 290], [410, 263]], label: '«extend»', at: [452, 306] },
  { points: [[445, 590], [495, 590]], label: '«include»', at: [470, 572] },
]
</script>

<template>
  <svg class="uml" viewBox="0 0 900 640" role="img" aria-label="问渠问卷系统用例图">
    <rect class="frame" x="120" y="8" width="672" height="624" rx="2" />
    <text class="t-title mid" x="456" y="42">问渠问卷系统</text>

    <path v-for="(points, index) in associations" :key="'a' + index" class="line" :d="poly(points)" />
    <g v-for="(relation, index) in relations" :key="'r' + index">
      <path class="dash" :d="poly(relation.points)" />
      <path class="head" :d="openHead(...lastSegment(relation.points))" />
      <text class="t-label mid" :x="relation.at[0]" :y="relation.at[1]">{{ relation.label }}</text>
    </g>

    <g v-for="item in cases" :key="item.id">
      <ellipse class="box" :class="{ 'is-key': item.key }" :cx="item.cx" :cy="item.cy" :rx="item.rx" :ry="RY" />
      <text class="t mid" :x="item.cx" :y="item.cy + 7" style="font-size: 18px">
        <tspan class="t-mono" style="font-size: 16px">{{ item.id }}</tspan> {{ item.name }}
      </text>
    </g>

    <path class="figure" :d="actor(52, 180)" />
    <text class="t mid" x="52" y="282">研究者</text>
    <path class="figure" :d="actor(52, 440)" />
    <text class="t mid" x="52" y="542">填写者</text>
    <path class="figure" :d="actor(846, 50)" />
    <text class="t mid" x="846" y="152">模型服务</text>
  </svg>
</template>
