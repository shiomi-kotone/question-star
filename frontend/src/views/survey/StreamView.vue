<script setup lang="ts">
/**
 * 水流图（ANA-18）和流失分析（ANA-11），页面 P-44。
 * 用这个发布版本的问卷排版流程图（不是编辑中的草稿），线宽代表人数，节点上标出进入、离开和到达。
 */
import { Handle, Position, VueFlow, type Edge, type Node, type VueFlowStore } from '@vue-flow/core'
import '@vue-flow/core/dist/style.css'
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { formatCount, formatPercent } from '@/analysis/format'
import { blockFunnel, completionRate, dropPoints, matchEdges, ratio, topDropBlock, topDropItem } from '@/analysis/stream'
import type { ApiError } from '@/api/http'
import { getStream, type StreamNode, type SurveyStream } from '@/api/stream'
import { listVersions, type VersionSummary } from '@/api/surveys'
import RippleMark from '@/components/ui/RippleMark.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { layoutFlow, NODE_HEIGHT, NODE_WIDTH, type FlowGraphNode } from '@/editor/flowLayout'
import { boardHeight, initialViewport } from '@/editor/flowViewport'

const route = useRoute()
const surveyId = String(route.params.surveyId)

const stream = shallowRef<SurveyStream | null>(null)
const versions = shallowRef<VersionSummary[]>([])
const loading = ref(true)
const failure = ref('')
const notPublished = ref(false)
const drawerBlock = ref<string | null>(null)
const drawerOpen = ref(false)
let latest = 0

const definition = computed(() => stream.value?.definition ?? null)
const graph = computed(() => (definition.value ? layoutFlow(definition.value) : null))
const matched = computed(() => (graph.value && stream.value ? matchEdges(graph.value, stream.value.transitions) : null))
const totals = computed(() => stream.value?.totals ?? null)
const rate = computed(() => (stream.value ? completionRate(stream.value) : null))
const points = computed(() => (definition.value && stream.value ? dropPoints(definition.value, stream.value) : []))
const worstBlock = computed(() => (definition.value && stream.value ? topDropBlock(definition.value, stream.value) : null))
const worstItem = computed(() => (definition.value && stream.value ? topDropItem(definition.value, stream.value) : null))
const funnel = computed(() => (definition.value && stream.value && drawerBlock.value ? blockFunnel(definition.value, stream.value, drawerBlock.value) : null))
/** 画布和图一样高，固定按 0.85 显示，字才看得清；宽出去的部分在画布里拖动。规则见 flowViewport，和逻辑页一致。 */
const canvas = ref<HTMLElement | null>(null)
const canvasHeight = computed(() => (graph.value ? boardHeight(graph.value) : 320))

function placeViewport(flow: VueFlowStore) {
  if (graph.value && canvas.value) void flow.setViewport(initialViewport(graph.value, canvas.value.clientWidth))
}

const unmatchedPeople = computed(() => (matched.value?.unmatched ?? []).reduce((sum, transition) => sum + transition.count, 0))

interface NodeView extends FlowGraphNode {
  stat: StreamNode | null
}

const nodes = computed<Node<NodeView>[]>(() =>
  (graph.value?.nodes ?? []).map((node) => ({
    id: node.id,
    type: 'stream',
    position: { x: node.x, y: node.y },
    data: { ...node, stat: stream.value?.nodes[node.id] ?? null },
    selectable: node.kind === 'block',
    draggable: false,
    style: { width: `${NODE_WIDTH}px`, height: `${NODE_HEIGHT}px` },
  })),
)

const edges = computed<Edge[]>(() =>
  (matched.value?.edges ?? []).map((edge) => ({
    id: edge.id,
    source: edge.source,
    target: edge.target,
    label: edge.count > 0 ? `${formatCount(edge.count)} 人` : undefined,
    type: 'smoothstep',
    class: [edge.dashed ? 'edge-jump' : 'edge-flow', edge.count > 0 ? 'edge-wet' : 'edge-dry'].join(' '),
    style: { strokeWidth: `${edge.width}px` },
    // 节点间的竖线很短，带底色的标签会把线整段盖住，看不出粗细，所以标签不加底色、挪到线的右侧。
    labelShowBg: false,
  })),
)

/** 题组节点的小字：跳过和填写中的人数，没有时写“题组”。 */
function blockCaption(stat: StreamNode | null): string {
  const parts: string[] = []
  if (stat?.skipped) parts.push(`跳过 ${formatCount(stat.skipped)}`)
  if (stat?.active) parts.push(`填写中 ${formatCount(stat.active)}`)
  return parts.length ? parts.join(' · ') : '题组'
}

function otherCaption(node: NodeView): string {
  if (node.kind === 'end') return `结束页 · 到达 ${formatCount(node.stat?.arrived ?? 0)}`
  return `${node.caption} · 流经 ${formatCount(node.stat?.passed ?? 0)}`
}

function blockLeftShare(stat: StreamNode): string {
  return formatPercent(ratio(stat.left, stat.entered), 0)
}

function openBlock(blockId: string) {
  drawerBlock.value = blockId
  drawerOpen.value = true
}

function onNodeClick(id: string) {
  if (id.startsWith('block:')) openBlock(id.slice('block:'.length))
}

async function load(versionId?: number) {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  notPublished.value = false
  try {
    const data = await getStream(surveyId, versionId)
    if (ticket !== latest) return
    stream.value = data
  } catch (cause) {
    if (ticket !== latest) return
    const error = cause as ApiError
    stream.value = null
    notPublished.value = error.code === 'SURVEY_NOT_PUBLISHED'
    failure.value = error.message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

function changeVersion(event: Event) {
  void load(Number((event.target as HTMLSelectElement).value))
}

onMounted(async () => {
  void load()
  try {
    versions.value = await listVersions(surveyId)
  } catch {
    // 版本列表只用于切换，取不到时只看当前版本。
    versions.value = []
  }
})
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <h1>水流图</h1>
        <p class="lead sans">答卷沿着流程流过，线越粗人越多。哪一页让人离开，看节点上的红字。</p>
      </div>
      <label v-if="versions.length > 1 && stream" class="version sans">
        <span>版本</span>
        <select :value="stream.versionId" @change="changeVersion">
          <option v-for="version in versions" :key="version.id" :value="version.id">
            v{{ version.number }} · {{ formatCount(version.responseCount) }} 份
          </option>
        </select>
      </label>
    </header>

    <StatusBlock v-if="notPublished" kind="empty" ripple :message="failure" />
    <StatusBlock v-else-if="failure" kind="error" :message="failure" @retry="load(stream?.versionId)" />
    <StatusBlock v-else-if="loading && !stream" kind="loading" ripple message="正在重放答卷" />
    <section v-else-if="stream && totals && totals.started === 0" class="empty section sans">
      <RippleMark :size="40" mode="static" />
      <p>还没有答卷流过这里。</p>
      <RouterLink class="button button--ink" :to="{ name: 'survey-distribute', params: route.params }">去投放</RouterLink>
    </section>

    <div v-else-if="stream && totals && definition" class="layout" :aria-busy="loading">
      <!-- 分区：摘要。五张浮起的数字卡。 -->
      <section class="summary section" aria-labelledby="summary-title">
        <header class="section-head">
          <h2 id="summary-title">这一版的答卷</h2>
          <p class="sans">版本 <span class="mono">v{{ stream.versionNumber }}</span>，不含测试、无效和撤回的答卷。</p>
        </header>
        <div class="tiles sans">
          <div class="tile raised">
            <span class="label">开始</span>
            <strong class="mono">{{ formatCount(totals.started) }}</strong>
          </div>
          <div class="tile raised">
            <span class="label">完成</span>
            <strong class="mono">{{ formatCount(totals.completed) }}</strong>
            <span class="hint">完成率 <span class="mono">{{ formatPercent(rate) }}</span></span>
          </div>
          <div class="tile raised">
            <span class="label">拒绝知情同意</span>
            <strong class="mono">{{ formatCount(totals.declined) }}</strong>
            <span v-if="totals.screened > 0" class="hint">另有配额已满 <span class="mono">{{ formatCount(totals.screened) }}</span></span>
          </div>
          <div class="tile raised">
            <span class="label">流失</span>
            <strong class="mono" :class="{ danger: totals.dropped > 0 }">{{ formatCount(totals.dropped) }}</strong>
          </div>
          <div class="tile raised">
            <span class="label">填写中</span>
            <strong class="mono">{{ formatCount(totals.active) }}</strong>
            <span class="hint">{{ stream.activeWindowMinutes }} 分钟内还有动作，可能仍在填写</span>
          </div>
        </div>
      </section>

      <!-- 分区：流失点。小屏时排在流程图前面。 -->
      <section class="drops section" aria-labelledby="drops-title">
        <header class="section-head">
          <h2 id="drops-title">流失点</h2>
          <p class="sans">停在哪道题离开：最后一道答过的题之后的第一道题。</p>
        </header>
        <p v-if="!points.length" class="calm sans">还没有人中途离开。</p>
        <template v-else>
          <div class="worst sans">
            <button v-if="worstBlock" type="button" class="callout raised liftable" @click="openBlock(worstBlock.blockId)">
              <span class="label">流失最多的题组</span>
              <span class="callout-title">{{ worstBlock.title }}</span>
              <span class="callout-number">
                离开 <span class="mono danger">{{ formatCount(worstBlock.left) }}</span>，占进入的
                <span class="mono">{{ formatPercent(worstBlock.ratio, 0) }}</span>
              </span>
            </button>
            <button v-if="worstItem" type="button" class="callout raised liftable" @click="openBlock(worstItem.blockId)">
              <span class="label">流失最多的题</span>
              <span class="callout-title">{{ worstItem.title }}</span>
              <span class="callout-number">
                离开 <span class="mono danger">{{ formatCount(worstItem.left) }}</span>，占看到的
                <span class="mono">{{ formatPercent(worstItem.ratio, 0) }}</span>
              </span>
            </button>
          </div>
          <ol class="points sans">
            <li v-for="point in points" :key="`${point.kind}:${point.itemId ?? point.blockId}`">
              <button type="button" class="point" @click="openBlock(point.blockId)">
                <span class="point-title">{{ point.title }}</span>
                <span class="point-block">{{ point.blockTitle }}</span>
                <span class="point-count mono">{{ formatCount(point.left) }} / {{ formatCount(point.base) }}</span>
              </button>
            </li>
          </ol>
        </template>
      </section>

      <!-- 分区：流程图。画布是下沉的桌面，节点是浮起的卡片。 -->
      <section class="flow section" aria-labelledby="flow-title">
        <header class="section-head">
          <h2 id="flow-title">流程上的水流</h2>
          <p class="sans">实线是流程，虚线是题目跳转，线上数字是经过的人数。点题组看每道题的到达和离开。</p>
        </header>
        <div ref="canvas" class="canvas" :style="{ height: `${canvasHeight}px` }">
          <VueFlow
            :key="stream.versionId"
            :nodes="nodes"
            :edges="edges"
            :nodes-draggable="false"
            :nodes-connectable="false"
            :elements-selectable="false"
            :min-zoom="0.5"
            :max-zoom="1.4"
            :zoom-on-scroll="false"
            :prevent-scrolling="false"
            @pane-ready="placeViewport"
            @node-click="({ node }) => onNodeClick(node.id)"
          >
            <template #node-stream="{ data }">
              <button
                v-if="data.kind === 'block'"
                type="button"
                class="node"
                data-kind="block"
                :data-drop="(data.stat?.left ?? 0) > 0"
                @click.stop="onNodeClick(data.id)"
              >
                <Handle type="target" :position="Position.Top" />
                <span class="caption sans">{{ blockCaption(data.stat) }}</span>
                <span class="title">{{ data.title }}</span>
                <span class="stats sans">
                  进入 <span class="mono">{{ formatCount(data.stat?.entered ?? 0) }}</span>
                  <template v-if="data.stat && data.stat.left > 0">
                    · <span class="danger">离开 <span class="mono">{{ formatCount(data.stat.left) }}</span>（{{ blockLeftShare(data.stat) }}）</span>
                  </template>
                </span>
                <Handle type="source" :position="Position.Bottom" />
              </button>
              <div v-else class="node" :data-kind="data.kind">
                <Handle type="target" :position="Position.Top" />
                <span class="caption sans">{{ otherCaption(data) }}</span>
                <span class="title">{{ data.title }}</span>
                <Handle type="source" :position="Position.Bottom" />
              </div>
            </template>
          </VueFlow>
        </div>
        <p v-if="matched?.unmatched.length" class="note sans">
          另有 <span class="mono">{{ matched.unmatched.length }}</span> 条流向（<span class="mono">{{ formatCount(unmatchedPeople) }}</span> 人次）在图上没有对应的线，例如随机顺序分组里组与组之间的流转。
        </p>
        <p v-if="totals.mismatch > 0" class="note sans">
          有 <span class="mono">{{ totals.mismatch }}</span> 份完成的答卷按这一版的逻辑重放后，结束页和提交时记录的不同，图上按重放结果计入。
        </p>
      </section>
    </div>

    <UiDrawer v-model="drawerOpen" :title="funnel?.title ?? '题组'" width="32rem">
      <div v-if="funnel" class="funnel sans">
        <p class="funnel-summary">
          进入 <span class="mono">{{ formatCount(funnel.entered) }}</span>
          <template v-if="funnel.skipped"> · 跳过 <span class="mono">{{ formatCount(funnel.skipped) }}</span></template>
          · 离开 <span class="mono" :class="{ danger: funnel.left > 0 }">{{ formatCount(funnel.left) }}</span>
          <template v-if="funnel.active"> · 填写中 <span class="mono">{{ formatCount(funnel.active) }}</span></template>
        </p>
        <ol class="rows">
          <li v-for="row in funnel.rows" :key="row.id" class="row">
            <span class="row-title">{{ row.title }}</span>
            <span class="row-numbers">
              看到 <span class="mono">{{ formatCount(row.shown) }}</span> · 离开
              <span class="mono" :class="{ danger: row.left > 0 }">{{ formatCount(row.left) }}</span>
              <span class="mono muted">{{ formatPercent(row.ratio, 0) }}</span>
            </span>
            <span class="bar" aria-hidden="true">
              <span class="bar-fill" :style="{ width: `${row.ratio ?? 0}%` }" />
            </span>
          </li>
        </ol>
        <p class="after">
          答完这一页没提交 <span class="mono" :class="{ danger: funnel.afterLast > 0 }">{{ formatCount(funnel.afterLast) }}</span> 人
        </p>
        <p class="muted small">离开的比例是占看到这道题的人数。停在某道题，指最后一道答过的题之后的第一道题。</p>
      </div>
    </UiDrawer>
  </div>
</template>

<style scoped>
.page,
.layout {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

/* 路由给这页的是宽版布局，没有外边距，这里自己留。 */
.page {
  gap: var(--space-5);
  padding: var(--space-6) var(--space-8) var(--space-8);
}

.layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 22rem;
  grid-template-areas:
    'summary summary'
    'flow drops';
  gap: var(--space-6);
  align-items: start;
  transition: opacity var(--dur) var(--ease-out);
}

/* 换版本时旧数字先变淡。 */
.layout[aria-busy='true'] {
  opacity: 0.6;
}

.summary {
  grid-area: summary;
}

.drops {
  grid-area: drops;
}

.flow {
  grid-area: flow;
}

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.lead {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.version {
  display: inline-flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-sm);
}

.version select {
  min-height: 36px;
  padding: 0 var(--space-2);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
}

.section {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
}

.section-head h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

.section-head p {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.empty {
  align-items: center;
  text-align: center;
  color: var(--ink-muted);
}

.tiles {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: var(--space-3);
}

.tile {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  padding: var(--space-3) var(--space-4);
}

.tile strong {
  font-size: var(--text-h2);
  line-height: 1.2;
}

.label {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.hint {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.danger {
  color: var(--danger);
}

.muted {
  color: var(--ink-muted);
}

.calm {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.worst {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.callout {
  display: flex;
  flex-direction: column;
  gap: 2px;
  width: 100%;
  padding: var(--space-3) var(--space-4);
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}

.callout-title {
  overflow: hidden;
  font-family: var(--font-serif);
  font-size: var(--text-body);
  font-weight: 500;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.callout-number {
  font-size: var(--text-sm);
}

.points {
  display: flex;
  flex-direction: column;
  padding: 0;
  list-style: none;
}

.point {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  grid-template-areas:
    'title count'
    'block count';
  column-gap: var(--space-3);
  width: 100%;
  padding: var(--space-2) var(--space-2);
  background: transparent;
  border: 0;
  border-top: 1px solid var(--line);
  border-radius: 0;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.point:hover {
  background: var(--secondary);
}

.point-title {
  grid-area: title;
  overflow: hidden;
  font-size: var(--text-label);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.point-block {
  grid-area: block;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.point-count {
  grid-area: count;
  align-self: center;
  font-size: var(--text-sm);
}

/* 流程图画布：凹下去的桌面，高度跟着图走（写在模板里），可以拖动平移。 */
.canvas {
  min-width: 0;
  background: var(--surface-sunken);
  border-radius: var(--radius);
  box-shadow: var(--elev-sunken);
}

.node {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: center;
  width: 100%;
  height: 100%;
  padding: var(--space-1) var(--space-3);
  overflow: hidden;
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  color: var(--ink);
  font-family: var(--font-serif);
  text-align: left;
  box-shadow: var(--elev-2);
}

button.node {
  cursor: pointer;
  transition:
    box-shadow var(--dur) var(--ease-out),
    transform var(--dur) var(--ease-out);
}

/* 可点击的题组卡悬停时抬起。 */
button.node:hover,
button.node:focus-visible {
  box-shadow: var(--elev-3);
  transform: translateY(-1px);
}

.node[data-drop='true'] {
  border-left: 3px solid var(--danger);
}

.node[data-kind='branch'],
.node[data-kind='randomizer'] {
  background: var(--surface);
  border: 1.5px solid var(--line-ink);
}

.node[data-kind='end'] {
  background: var(--secondary);
}

.caption,
.stats {
  overflow: hidden;
  font-size: var(--text-xs);
  line-height: 1.3;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.caption {
  color: var(--ink-muted);
}

.title {
  overflow: hidden;
  font-size: 14px;
  line-height: 1.35;
  font-weight: 500;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.note {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.funnel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  font-size: var(--text-label);
}

.rows {
  display: flex;
  flex-direction: column;
  padding: 0;
  list-style: none;
}

.row {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: var(--space-1);
  padding: var(--space-3) 0;
  border-top: 1px solid var(--line);
}

.row-title {
  font-family: var(--font-serif);
}

.row-numbers {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  font-size: var(--text-sm);
}

.row-numbers .muted {
  margin-left: auto;
}

.bar {
  display: block;
  height: 6px;
  overflow: hidden;
  background: var(--secondary);
  border-radius: var(--radius-pill);
}

.bar-fill {
  display: block;
  height: 100%;
  background: var(--danger);
  border-radius: inherit;
  transition: width var(--dur) var(--ease-out);
}

.after {
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
}

.small {
  font-size: var(--text-xs);
}

:deep(.vue-flow__handle) {
  width: 1px;
  min-width: 1px;
  height: 1px;
  min-height: 1px;
  background: transparent;
  border: 0;
}

/* 有人流过的线用水的颜色，没人的线细而淡。线宽由人数决定，写在每条边的 style 上。 */
:deep(.edge-wet .vue-flow__edge-path) {
  stroke: var(--info);
  stroke-linecap: round;
}

:deep(.edge-dry .vue-flow__edge-path) {
  stroke: var(--line);
}

:deep(.edge-jump .vue-flow__edge-path) {
  stroke-dasharray: 6 6;
}

/* 人数标签在线的右侧，描一圈画布底色，压在别的线上也看得清。 */
:deep(.vue-flow__edge-text) {
  fill: var(--ink);
  font-family: var(--font-mono);
  font-size: 12px;
  paint-order: stroke;
  stroke: var(--surface-sunken);
  stroke-width: 4px;
  stroke-linejoin: round;
  transform-box: fill-box;
  transform: translateX(calc(50% + 10px));
}

:deep(.vue-flow__node) {
  padding: 0;
  border: 0;
  background: transparent;
}

@media (max-width: 1040px) {
  .layout {
    grid-template-columns: minmax(0, 1fr);
    grid-template-areas:
      'summary'
      'drops'
      'flow';
  }

  .tiles {
    grid-template-columns: repeat(auto-fit, minmax(7rem, 1fr));
  }
}

@media (max-width: 480px) {
  .page {
    padding: var(--space-4);
  }

  .section {
    padding: var(--space-4);
  }

  .tiles {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
