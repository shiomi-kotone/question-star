<script setup lang="ts">
import { computed } from 'vue'
import { lastSegment, openHead, poly, type Point } from './geometry'

/**
 * 实验七的三张架构图。包图和构件图用同一个布局：前端在上，两个业务模块居中，规则核心和持久层在下，
 * 包图右下是外部库 MyBatis-Plus（Mapper 接口本身在 com.wenqu.survey 里），
 * 虚线箭头指向被依赖的一方。部署图按本机开发启动方式画四个节点。
 * 依据 README.md、frontend/vite.config.ts 和 backend 的 application.yml。
 */
const props = defineProps<{ kind: 'package' | 'component' | 'deployment' }>()

interface Block {
  name: string
  sub: string
  x: number
  y: number
  key?: boolean
}

const W = 240
const H = 84

const blocks = computed<Block[]>(() =>
  props.kind === 'package'
    ? [
        { name: '前端页面', sub: 'frontend', x: 330, y: 40 },
        { name: '问卷管理', sub: 'com.wenqu.survey', x: 60, y: 220 },
        { name: '填答服务', sub: 'com.wenqu.fill', x: 600, y: 220 },
        { name: '规则核心', sub: 'com.wenqu.core', x: 60, y: 410, key: true },
        { name: '持久层框架', sub: 'MyBatis-Plus（外部库）', x: 600, y: 410 },
      ]
    : [
        { name: 'Vue 页面', sub: '编辑页 · 填写页', x: 330, y: 40 },
        { name: '发布服务', sub: 'SurveyController · SurveyService', x: 60, y: 220 },
        { name: '填答服务', sub: 'FillController · FillService', x: 600, y: 220 },
        { name: '校验引擎', sub: '编译 · 路径重放 · 答案校验', x: 60, y: 410, key: true },
        { name: '数据映射', sub: '问卷 · 版本 · 投放 · 答卷', x: 600, y: 410 },
      ],
)

const deps = computed<{ points: Point[]; label?: string; at?: Point; anchor?: 'start' | 'end' | 'mid' }[]>(() => {
  const component = props.kind === 'component'
  return [
    { points: [[390, 124], [190, 220]], label: component ? '问卷 API' : undefined, at: [262, 160], anchor: 'end' },
    { points: [[510, 124], [760, 220]], label: component ? '填答 API' : undefined, at: [650, 160], anchor: 'start' },
    { points: [[180, 304], [180, 410]], label: component ? '编译' : undefined, at: [168, 362], anchor: 'end' },
    { points: [[720, 304], [720, 410]], label: component ? '持久化' : undefined, at: [732, 362], anchor: 'start' },
    { points: [[300, 290], [600, 444]], label: component ? '持久化' : undefined, at: [520, 386], anchor: 'start' },
    { points: [[600, 290], [300, 444]], label: component ? '校验' : undefined, at: [380, 386], anchor: 'end' },
    // 填答包直接用问卷管理包里的实体和 Mapper（fill 引用 com.wenqu.survey）；构件图里这层关系由“数据映射”承担。
    ...(component ? [] : [{ points: [[600, 262], [300, 262]] as Point[], label: '实体和 Mapper', at: [450, 252] as Point, anchor: 'mid' as const }]),
  ]
})

/** 部署节点：三维方块，正面写节点名和部署在上面的东西。 */
const DEPTH = 14
const nodes = [
  { name: '浏览器', sub: 'Vue 页面', x: 70, y: 96 },
  { name: 'Vite 开发服务', sub: '静态资源 · /api 代理', x: 530, y: 96 },
  { name: 'Spring Boot', sub: 'Web API · 业务服务 · 规则核心', x: 530, y: 336, key: true },
  { name: 'MySQL 26.10', sub: '问卷 · 版本 · 投放 · 答卷', x: 70, y: 336 },
]
const NW = 300
const NH = 112
const paths: { from: Point; to: Point; label: string; at: Point; anchor: 'mid' | 'start' }[] = [
  { from: [370, 152], to: [530, 152], label: 'HTTP :5173', at: [450, 140], anchor: 'mid' },
  { from: [680, 208], to: [680, 336], label: '/api → :8088', at: [694, 278], anchor: 'start' },
  { from: [530, 392], to: [370, 392], label: 'JDBC :3307', at: [450, 380], anchor: 'mid' },
]
</script>

<template>
  <svg v-if="kind !== 'deployment'" class="uml" viewBox="0 0 900 510" role="img" :aria-label="kind === 'package' ? '包图' : '构件图'">
    <g v-for="(dep, index) in deps" :key="'d' + index">
      <path class="dash" :d="poly(dep.points)" />
      <path class="head" :d="openHead(...lastSegment(dep.points))" />
      <text v-if="dep.label && dep.at" class="t-label" :class="dep.anchor === 'end' ? 'end' : dep.anchor === 'start' ? '' : 'mid'" :x="dep.at[0]" :y="dep.at[1]">
        {{ dep.label }}
      </text>
    </g>

    <g v-for="block in blocks" :key="block.name">
      <template v-if="kind === 'package'">
        <rect class="box" :class="{ 'is-key': block.key }" :x="block.x" :y="block.y - 22" width="92" height="22" />
        <rect class="box" :class="{ 'is-key': block.key }" :x="block.x" :y="block.y" :width="W" :height="H" />
      </template>
      <template v-else>
        <rect class="box" :class="{ 'is-key': block.key }" :x="block.x" :y="block.y" :width="W" :height="H" />
        <rect class="box" :x="block.x - 12" :y="block.y + 18" width="24" height="12" />
        <rect class="box" :x="block.x - 12" :y="block.y + 42" width="24" height="12" />
      </template>
      <text class="t-name mid" :x="block.x + W / 2 + (kind === 'component' ? 6 : 0)" :y="block.y + 36">{{ block.name }}</text>
      <text
        class="mid"
        :class="/^[A-Za-z.]/.test(block.sub) ? 't-attr' : 't-label'"
        :x="block.x + W / 2 + (kind === 'component' ? 6 : 0)"
        :y="block.y + 64"
        :style="block.sub.length > 22 ? 'font-size: 14px' : undefined"
      >
        {{ block.sub }}
      </text>
    </g>
  </svg>

  <svg v-else class="uml" viewBox="0 0 900 510" role="img" aria-label="部署图：本机工作站上的浏览器、Vite、Spring Boot 和 MySQL">
    <path class="box is-soft" :d="`M10 ${30 + DEPTH} l${DEPTH} ${-DEPTH} h${876 - DEPTH} v${470 - DEPTH} l${-DEPTH} ${DEPTH}`" />
    <rect class="box is-soft" x="10" :y="30 + DEPTH" :width="876 - DEPTH" :height="470 - DEPTH" />
    <text class="t-label" x="28" :y="70">«device»</text>
    <text class="t-title" x="112" :y="70">本机工作站</text>

    <g v-for="(path, index) in paths" :key="'p' + index">
      <line class="line" :x1="path.from[0]" :y1="path.from[1]" :x2="path.to[0]" :y2="path.to[1]" />
      <text class="t-mono" :class="path.anchor === 'mid' ? 'mid' : ''" :x="path.at[0]" :y="path.at[1]" style="font-size: 16px">{{ path.label }}</text>
    </g>

    <g v-for="node in nodes" :key="node.name">
      <path class="box" :class="{ 'is-key': node.key }" :d="`M${node.x} ${node.y} l${DEPTH} ${-DEPTH} h${NW} v${NH} l${-DEPTH} ${DEPTH}`" />
      <line class="sep" :x1="node.x + NW" :y1="node.y" :x2="node.x + NW + DEPTH" :y2="node.y - DEPTH" />
      <rect class="box" :class="{ 'is-key': node.key }" :x="node.x" :y="node.y" :width="NW" :height="NH" />
      <text class="t-name mid" :x="node.x + NW / 2" :y="node.y + 46">{{ node.name }}</text>
      <text class="t-label mid" :x="node.x + NW / 2" :y="node.y + 78">{{ node.sub }}</text>
    </g>
  </svg>
</template>
