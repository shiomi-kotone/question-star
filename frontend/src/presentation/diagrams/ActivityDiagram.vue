<script setup lang="ts">
import { lastSegment, openHead, poly, type Point } from './geometry'

/**
 * 实验六的泳道活动图：研究者、问渠系统、填写者三条泳道，从编辑草稿到查看提交结果。
 * 两个判断节点分别是发布条件和提交校验；两条回边先进合并节点，再回到“编辑草稿”和“打开入口并填写”。
 * 依据 SurveyService.publish、FillService.start、FillService.submit 与 DistributionAccess。
 */
const LANES = ['研究者', '问渠系统', '填写者']
const LANE_W = 300
const W = 220
const H = 48

const actions: { text: string; cx: number; cy: number; key?: boolean }[] = [
  { text: '编辑草稿', cx: 150, cy: 146 },
  { text: '编译并检查发布条件', cx: 450, cy: 190 },
  { text: '发布版本和入口', cx: 450, cy: 330 },
  { text: '打开入口并填写', cx: 750, cy: 400 },
  { text: '按绑定版本校验答卷', cx: 450, cy: 444, key: true },
  { text: '保存答卷与状态', cx: 450, cy: 584 },
  { text: '查看提交结果', cx: 750, cy: 584 },
]

/** 判断节点（一进多出）和合并节点（多进一出），都画成菱形，合并节点小一些。 */
const decisions: { at: Point; r: number }[] = [
  { at: [150, 98], r: 14 },
  { at: [450, 262], r: 24 },
  { at: [750, 330], r: 14 },
  { at: [450, 510], r: 24 },
]

const flows: { points: Point[]; label?: string; at?: Point; anchor?: 'start' | 'end' | 'mid' }[] = [
  { points: [[150, 72], [150, 84]] },
  { points: [[150, 112], [150, 122]] },
  { points: [[260, 146], [318, 146], [318, 190], [340, 190]] },
  { points: [[450, 214], [450, 238]] },
  { points: [[426, 262], [22, 262], [22, 98], [136, 98]], label: '[有错误或待确认] 修改或确认后重提', at: [34, 252], anchor: 'start' },
  { points: [[450, 286], [450, 306]], label: '[通过]', at: [462, 302], anchor: 'start' },
  { points: [[560, 330], [736, 330]] },
  { points: [[750, 344], [750, 376]] },
  { points: [[750, 424], [750, 444], [560, 444]] },
  { points: [[450, 468], [450, 486]] },
  { points: [[474, 510], [880, 510], [880, 330], [764, 330]], label: '[可修正] 修改或刷新', at: [676, 500] },
  { points: [[426, 510], [348, 510]], label: '[不可继续]', at: [388, 500] },
  { points: [[450, 534], [450, 560]], label: '[通过]', at: [462, 552], anchor: 'start' },
  { points: [[560, 584], [640, 584]] },
  { points: [[750, 608], [750, 628]] },
]
</script>

<template>
  <svg class="uml" viewBox="0 0 900 664" role="img" aria-label="泳道活动图：研究者发布、填写者填答、系统校验">
    <rect class="frame" x="1" y="1" width="898" height="662" />
    <g v-for="(lane, index) in LANES" :key="lane">
      <rect class="frame-fill" :x="1 + index * LANE_W" y="1" :width="LANE_W - (index === 2 ? 2 : 0)" height="40" />
      <text class="t-name mid" :x="index * LANE_W + LANE_W / 2" y="29">{{ lane }}</text>
      <line v-if="index > 0" class="sep" :x1="index * LANE_W" y1="1" :x2="index * LANE_W" y2="663" />
    </g>

    <g v-for="(flow, index) in flows" :key="'f' + index">
      <path class="line" :d="poly(flow.points)" />
      <path class="head" :d="openHead(...lastSegment(flow.points), 11)" />
      <text
        v-if="flow.label && flow.at"
        class="t-label"
        :class="flow.anchor === 'end' ? 'end' : flow.anchor === 'start' ? '' : 'mid'"
        :x="flow.at[0]"
        :y="flow.at[1]"
      >
        {{ flow.label }}
      </text>
    </g>

    <g v-for="action in actions" :key="action.text">
      <rect class="box" :class="{ 'is-key': action.key }" :x="action.cx - W / 2" :y="action.cy - H / 2" :width="W" :height="H" rx="14" />
      <text class="t mid" :x="action.cx" :y="action.cy + 7">{{ action.text }}</text>
    </g>

    <polygon
      v-for="(d, index) in decisions"
      :key="'d' + index"
      class="box"
      :points="`${d.at[0]},${d.at[1] - d.r} ${d.at[0] + d.r},${d.at[1]} ${d.at[0]},${d.at[1] + d.r} ${d.at[0] - d.r},${d.at[1]}`"
    />

    <circle class="dot" cx="150" cy="62" r="10" />
    <circle class="ring" cx="334" cy="510" r="14" />
    <circle class="dot" cx="334" cy="510" r="8" />
    <circle class="ring" cx="750" cy="642" r="14" />
    <circle class="dot" cx="750" cy="642" r="8" />
  </svg>
</template>
