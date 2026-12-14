<script setup lang="ts">
import { lastSegment, openHead, poly, type Point } from './geometry'

/**
 * 实验二的类图：四个持久化实体和两个服务。字段名以 SurveyEntities.java 为准，只列建模需要的部分；
 * 两个版本指针和答卷的 versionId 用陶土橙标出，它们是“答卷对应作答时版本”的关键。
 * 外键字段和对应的关联一起画：问卷到版本有三条关联，所属（1..*）、草稿（0..1）和当前发布（0..1）。
 */
interface ClassBox {
  name: string
  x: number
  y: number
  lines: { text: string; key?: boolean }[]
  service?: boolean
}

const W = 290
const HEAD = 44
const LINE = 25

const boxes: ClassBox[] = [
  {
    name: 'SurveyRow',
    x: 20,
    y: 20,
    lines: [{ text: 'id, ownerId, title' }, { text: 'state' }, { text: 'draftVersionId', key: true }, { text: 'publishedVersionId', key: true }],
  },
  { name: 'VersionRow', x: 690, y: 20, lines: [{ text: 'surveyId, number' }, { text: 'isDraft, revision' }, { text: 'definition, compiled' }] },
  { name: 'DistributionRow', x: 20, y: 252, lines: [{ text: 'surveyId, code, state' }, { text: 'opensAt, closesAt' }] },
  {
    name: 'ResponseRow',
    x: 690,
    y: 252,
    lines: [{ text: 'surveyId, versionId', key: true }, { text: 'distributionId' }, { text: 'state, answers' }],
  },
  { name: 'SurveyService', x: 20, y: 424, lines: [{ text: 'publish(…)' }, { text: 'changeState(…)' }], service: true },
  { name: 'FillService', x: 690, y: 424, lines: [{ text: 'start(…)' }, { text: 'submit(…)' }], service: true },
]

function height(box: ClassBox) {
  return HEAD + box.lines.length * LINE + 14
}

/** 关联：实线，两端写多重性。 */
const associations: { points: Point[]; a: string; b: string; aAt: Point; bAt: Point; key?: boolean }[] = [
  { points: [[310, 62], [690, 62]], a: '1', b: '1..*', aAt: [322, 52], bAt: [678, 52] },
  { points: [[310, 86], [690, 86]], a: '0..1', b: '草稿 0..1', aAt: [322, 78], bAt: [678, 78] },
  { points: [[310, 110], [690, 110]], a: '0..1', b: '当前发布 0..1', aAt: [322, 102], bAt: [678, 102], key: true },
  { points: [[165, 178], [165, 252]], a: '1', b: '0..*', aAt: [177, 200], bAt: [177, 244] },
  { points: [[310, 302], [690, 302]], a: '0..1', b: '0..*', aAt: [322, 292], bAt: [678, 292] },
  { points: [[835, 153], [835, 252]], a: '1', b: '0..*', aAt: [847, 176], bAt: [847, 244], key: true },
  { points: [[310, 134], [560, 134], [560, 354], [690, 354]], a: '1', b: '0..*', aAt: [322, 124], bAt: [678, 344] },
]

/** 依赖：虚线，开口箭头指向被使用的类。 */
const dependencies: { points: Point[]; label: string; at: Point; end?: boolean }[] = [
  { points: [[310, 474], [610, 474], [610, 140], [690, 140]], label: '建立快照', at: [598, 440], end: true },
  { points: [[835, 424], [835, 381]], label: '更新答卷', at: [849, 410] },
]
</script>

<template>
  <svg class="uml" viewBox="0 0 1000 540" role="img" aria-label="类图：问卷、版本、投放、答卷四个实体和发布、填答两个服务">
    <g v-for="(item, index) in associations" :key="'a' + index">
      <path class="line" :class="{ 'is-key': item.key }" :d="poly(item.points)" />
      <text class="t-label" :x="item.aAt[0]" :y="item.aAt[1]">{{ item.a }}</text>
      <text class="t-label end" :x="item.bAt[0]" :y="item.bAt[1]">{{ item.b }}</text>
    </g>
    <g v-for="(item, index) in dependencies" :key="'d' + index">
      <path class="dash" :d="poly(item.points)" />
      <path class="head" :d="openHead(...lastSegment(item.points))" />
      <text class="t-label" :class="{ end: item.end }" :x="item.at[0]" :y="item.at[1]">{{ item.label }}</text>
    </g>

    <g v-for="box in boxes" :key="box.name">
      <rect class="box" :class="{ 'is-soft': box.service }" :x="box.x" :y="box.y" :width="W" :height="height(box)" />
      <text class="t-name mid" :x="box.x + W / 2" :y="box.y + 29">{{ box.name }}</text>
      <line class="sep" :x1="box.x" :y1="box.y + HEAD" :x2="box.x + W" :y2="box.y + HEAD" />
      <text
        v-for="(line, index) in box.lines"
        :key="index"
        class="t-attr"
        :class="{ 't-key': line.key }"
        :x="box.x + 18"
        :y="box.y + HEAD + 26 + index * LINE"
      >
        {{ line.text }}
      </text>
    </g>
  </svg>
</template>
