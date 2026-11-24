<script setup lang="ts">
// 对应功能：LOG-16 流程图视图
import { Handle, Position, VueFlow, type Edge, type Node, type VueFlowStore } from '@vue-flow/core'
import '@vue-flow/core/dist/style.css'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { ApiError } from '@/api/http'
import ConditionBuilder from '@/editor/ConditionBuilder.vue'
import { layoutFlow, NODE_HEIGHT, NODE_WIDTH, type FlowGraphNode } from '@/editor/flowLayout'
import { boardHeight, initialViewport } from '@/editor/flowViewport'
import {
  addArm,
  addElseBranch,
  addEnding,
  canMove,
  isEndingUsed,
  locate,
  moveInFlow,
  removeArm,
  removeEnding,
  unwrap,
  wrapInBranch,
  wrapInRandomizer,
} from '@/editor/flowOperations'
import { allItems } from '@/editor/operations'
import { useEditorStore } from '@/stores/editor'
import type { Arm, FlowNode, SurveyDefinition, Variable } from '@/protocol/survey'

const route = useRoute()
const router = useRouter()
const store = useEditorStore()
const surveyId = String(route.params.surveyId)

const failure = ref('')
const selectedId = ref<string | null>(null)

const definition = computed(() => store.definition)
const graph = computed(() => (definition.value ? layoutFlow(definition.value) : null))
/** 画布和图一样高，在面板里上下滚动，规则见 flowViewport。 */
const board = ref<HTMLElement | null>(null)
const height = computed(() => (graph.value ? boardHeight(graph.value) : 320))

function placeViewport(flow: VueFlowStore) {
  if (graph.value && board.value) void flow.setViewport(initialViewport(graph.value, board.value.clientWidth))
}

const nodes = computed<Node<FlowGraphNode>[]>(() =>
  (graph.value?.nodes ?? []).map((node) => ({
    id: node.id,
    type: 'wenqu',
    position: { x: node.x, y: node.y },
    data: node,
    selectable: true,
    draggable: false,
    style: { width: `${NODE_WIDTH}px`, height: `${NODE_HEIGHT}px` },
  })),
)

const edges = computed<Edge[]>(() =>
  (graph.value?.edges ?? []).map((edge) => ({
    id: edge.id,
    source: edge.source,
    target: edge.target,
    label: edge.label,
    type: 'smoothstep',
    class: edge.dashed ? 'edge-jump' : 'edge-flow',
  })),
)

const selected = computed<FlowNode | null>(() => {
  if (!definition.value || !selectedId.value) return null
  return locate(definition.value.flow, selectedId.value)?.node ?? null
})

const previousItems = computed(() => (definition.value ? allItems(definition.value).filter((item) => item.code) : []))

const passedChecks = computed(() => {
  const codes = new Set((store.report?.diagnostics ?? []).filter((entry) => entry.severity === 'error').map((entry) => entry.code))
  const checks: Array<[string, string]> = [['CHK-01', '结构'], ['CHK-02', '表达式'], ['CHK-03', '引用'], ['CHK-05', '可达性'], ['CHK-06', '循环'], ['CHK-07', '终点']]
  return checks.filter(([code]) => !codes.has(code)).map(([, label]) => label)
})

const severityLabels = { error: '错误', warning: '警告', hint: '提示' }
const issues = computed(() => {
  const order = { error: 0, warning: 1, hint: 2 }
  return [...(store.report?.diagnostics ?? [])].sort((a, b) => order[a.severity] - order[b.severity])
})

function edit(recipe: (draft: SurveyDefinition) => void, key: string | null = null) {
  store.mutate(recipe, key)
}

function select(id: string) {
  selectedId.value = id
}

function afterRestructure(recipe: (draft: SurveyDefinition) => void) {
  edit(recipe)
}

function updateNode(patch: Record<string, unknown>, key: string | null = null) {
  const id = selectedId.value
  if (!id) return
  edit((draft) => {
    const found = locate(draft.flow, id)
    if (found) Object.assign(found.node, patch)
  }, key)
}

function updateArm(value: string, patch: Partial<Arm>) {
  const id = selectedId.value
  if (!id) return
  edit((draft) => {
    const found = locate(draft.flow, id)
    if (found?.node.type !== 'randomizer') return
    const arm = found.node.arms.find((candidate) => candidate.value === value)
    if (arm) Object.assign(arm, patch)
  }, `arm:${id}:${value}`)
}

function updateEnding(id: string, patch: { title?: string; body?: string }) {
  edit((draft) => {
    const ending = draft.endings.find((candidate) => candidate.id === id)
    if (ending) Object.assign(ending, patch)
  }, `ending:${id}`)
}

function addVariable() {
  edit((draft) => {
    const variables = draft.variables ?? []
    let name = '得分'
    for (let n = 2; variables.some((variable) => variable.name === name); n++) name = `得分${n}`
    draft.variables = [...variables, { name, type: 'number', expr: '0' }]
  })
}

function updateVariable(index: number, patch: Partial<Variable>) {
  edit((draft) => {
    const variable = draft.variables?.[index]
    if (!variable) return
    Object.assign(variable, patch)
    if (patch.label !== undefined && !patch.label.trim()) delete variable.label
  }, `variable:${index}`)
}

/** 编译器从表达式推出的取值范围（PKG-06），结果页的分数条用它。 */
function rangeOf(name: string): string {
  const range = store.report?.ranges?.find((entry) => entry.name === name)
  return range ? `${Number(range.min.toFixed(2))}～${Number(range.max.toFixed(2))}` : ''
}

function removeVariable(index: number) {
  edit((draft) => {
    draft.variables = (draft.variables ?? []).filter((_, position) => position !== index)
    if (draft.variables.length === 0) delete draft.variables
  })
}

function openItem(itemId: string) {
  store.selectedItemId = itemId
  void router.push({ name: 'survey-edit', params: route.params })
}

onMounted(async () => {
  try {
    if (store.surveyId !== surveyId || !store.definition) await store.load(surveyId)
    else await store.runCheck()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
})

onBeforeUnmount(() => void store.flush())
</script>

<template>
  <p v-if="failure" class="failure sans" role="alert">{{ failure }}</p>
  <div v-if="definition && graph" class="flow">
    <section class="canvas">
      <header class="heading">
        <h1>问卷流程</h1>
        <p class="sans">点击节点设置走向。实线是流程，虚线是题目上的跳转。</p>
      </header>
      <div class="graph">
        <div ref="board" class="board" :style="{ height: `${height}px` }">
          <VueFlow
            :nodes="nodes"
            :edges="edges"
            :nodes-draggable="false"
            :nodes-connectable="false"
            :min-zoom="0.5"
            :max-zoom="1.4"
            :zoom-on-scroll="false"
            :prevent-scrolling="false"
            @pane-ready="placeViewport"
            @node-click="({ node }) => select(node.id)"
            @pane-click="selectedId = null"
          >
            <template #node-wenqu="{ data }">
              <button type="button" class="node" :data-kind="data.kind" :aria-pressed="selectedId === data.id" @click="select(data.id)">
                <Handle type="target" :position="Position.Top" />
                <span class="caption sans">{{ data.caption }}</span>
                <span class="title">{{ data.title }}</span>
                <Handle type="source" :position="Position.Bottom" />
              </button>
            </template>
          </VueFlow>
        </div>
      </div>
    </section>

    <aside class="side sans" aria-label="问卷编译器">
      <section v-if="selected" class="panel">
        <h2>{{ { block: '题组', branch: '分支', randomizer: '随机分组', set: '赋值', end: '结束' }[selected.type] }}</h2>

        <template v-if="selected.type === 'block'">
          <div class="row">
            <button type="button" class="tool" :disabled="!canMove(definition, selectedId as string, -1)" @click="edit((draft) => moveInFlow(draft, selectedId as string, -1))">上移</button>
            <button type="button" class="tool" :disabled="!canMove(definition, selectedId as string, 1)" @click="edit((draft) => moveInFlow(draft, selectedId as string, 1))">下移</button>
          </div>
          <div class="row">
            <button type="button" class="tool" @click="afterRestructure((draft) => wrapInBranch(draft, selectedId as string)); selectedId = null">按条件显示</button>
            <button type="button" class="tool" @click="afterRestructure((draft) => wrapInRandomizer(draft, selectedId as string)); selectedId = null">做成随机分组</button>
          </div>
          <button v-if="definition.blocks.find((block) => `block:${block.id}` === selectedId)?.items[0]" type="button" class="link" @click="openItem(definition.blocks.find((block) => `block:${block.id}` === selectedId)?.items[0].id as string)">去编辑这个题组的题目</button>
        </template>

        <template v-else-if="selected.type === 'branch'">
          <p class="note">条件成立时走“是”，否则走“否”。</p>
          <ConditionBuilder :definition="definition" :model-value="selected.when" :candidates="previousItems" label="分支条件" @update:model-value="updateNode({ when: $event ?? 'true' })" />
          <div class="row">
            <button v-if="!selected.else" type="button" class="tool" @click="afterRestructure((draft) => addElseBranch(draft, selectedId as string))">添加“否”的内容</button>
            <button type="button" class="tool" @click="afterRestructure((draft) => unwrap(draft, selectedId as string)); selectedId = null">解除分支</button>
          </div>
        </template>

        <template v-else-if="selected.type === 'randomizer'">
          <label class="field">
            <span>方式</span>
            <select :value="selected.mode" @change="updateNode({ mode: ($event.target as HTMLSelectElement).value })">
              <option value="assign">分到其中一组</option>
              <option value="shuffle">每组都走，随机先后</option>
            </select>
          </label>
          <label v-if="selected.mode === 'assign'" class="field">
            <span>分配规则</span>
            <select :value="selected.balance ?? 'even'" @change="updateNode({ balance: ($event.target as HTMLSelectElement).value })">
              <option value="even">保持各组人数均衡</option>
              <option value="weighted">按权重</option>
              <option value="random">完全随机</option>
            </select>
          </label>
          <label class="field">
            <span>保存到变量</span>
            <input class="mono" :value="selected.saveAs ?? ''" @change="updateNode({ saveAs: ($event.target as HTMLInputElement).value || undefined })" />
          </label>
          <div v-for="arm in selected.arms" :key="arm.value" class="entry">
            <label class="field">
              <span>分组 {{ arm.value }}</span>
              <input :value="arm.label" @input="updateArm(arm.value, { label: ($event.target as HTMLInputElement).value })" />
            </label>
            <label v-if="selected.balance === 'weighted'" class="field">
              <span>权重</span>
              <input type="number" min="0" step="any" :value="arm.weight ?? ''" @input="updateArm(arm.value, { weight: Number(($event.target as HTMLInputElement).value) || undefined })" />
            </label>
            <button type="button" class="link" :disabled="selected.arms.length <= 2" @click="edit((draft) => removeArm(draft, selectedId as string, arm.value))">删除这一组</button>
          </div>
          <div class="row">
            <button type="button" class="tool" @click="afterRestructure((draft) => addArm(draft, selectedId as string))">添加分组</button>
            <button type="button" class="tool" @click="afterRestructure((draft) => unwrap(draft, selectedId as string)); selectedId = null">解除分组</button>
          </div>
        </template>

        <p v-else class="note">在下方“结束页”里修改内容。</p>
      </section>

      <section class="panel">
        <p class="kicker">问卷编译器</p>
        <h2 class="verdict">{{ store.counts.errors ? `还有 ${store.counts.errors} 个错误要修复` : store.counts.warnings ? `可以发布，建议先看 ${store.counts.warnings} 个警告` : '可以发布' }}</h2>
        <div class="stats">
          <div><strong class="mono">{{ store.counts.errors }}</strong><span>错误</span></div>
          <div><strong class="mono warning">{{ store.counts.warnings }}</strong><span>警告</span></div>
          <div><strong class="mono">{{ store.report?.paths.length ?? 0 }}{{ store.report?.pathsTruncated ? '+' : '' }}</strong><span>填写路径</span></div>
        </div>
        <article v-for="(issue, index) in issues" :key="index" class="issue" :data-severity="issue.severity">
          <p>{{ issue.message }}</p>
          <div class="issue-meta">
            <span class="mono">{{ severityLabels[issue.severity] }} {{ issue.code }}</span>
            <button v-if="issue.location.kind === 'item'" type="button" class="link" @click="openItem(issue.location.id)">定位到题目</button>
          </div>
        </article>
        <template v-if="store.report?.paths.length">
          <h3>路径分析</h3>
          <div v-for="path in store.report.paths.slice(0, 16)" :key="path.id" class="path">
            <span>{{ path.label || '主路径' }}</span>
            <span class="mono">{{ path.itemCount }} 题</span>
            <span class="mono muted">{{ Math.ceil(path.seconds.min / 60) }}–{{ Math.ceil(path.seconds.max / 60) }} 分钟</span>
          </div>
        </template>
        <template v-if="passedChecks.length">
          <h3>已通过的检查</h3>
          <p class="passed">{{ passedChecks.join('、') }}</p>
        </template>
      </section>

      <section class="panel">
        <h2>结束页</h2>
        <div v-for="ending in definition.endings" :key="ending.id" class="entry">
          <label class="field">
            <span>标题</span>
            <input :value="ending.title" @input="updateEnding(ending.id, { title: ($event.target as HTMLInputElement).value })" />
          </label>
          <label class="field">
            <span>内容</span>
            <textarea rows="2" :value="ending.body ?? ''" @input="updateEnding(ending.id, { body: ($event.target as HTMLTextAreaElement).value })" />
          </label>
          <button type="button" class="link" :disabled="isEndingUsed(definition, ending.id)" :title="isEndingUsed(definition, ending.id) ? '流程或跳转正在使用它' : undefined" @click="edit((draft) => removeEnding(draft, ending.id))">删除</button>
        </div>
        <button type="button" class="add" @click="edit((draft) => { addEnding(draft) })">添加结束页</button>
      </section>

      <section class="panel">
        <h2>计算变量</h2>
        <p class="note">根据答案计算，可以用在条件和结果页里，比如 avg({a}, {b})。</p>
        <div v-for="(variable, index) in definition.variables ?? []" :key="index" class="entry">
          <label class="field">
            <span>变量名</span>
            <input class="mono" :value="variable.name" @change="updateVariable(index, { name: ($event.target as HTMLInputElement).value })" />
          </label>
          <label class="field">
            <span>结果类型</span>
            <select :value="variable.type" @change="updateVariable(index, { type: ($event.target as HTMLSelectElement).value as Variable['type'] })">
              <option value="number">数字</option>
              <option value="string">文本</option>
              <option value="boolean">真假值</option>
            </select>
          </label>
          <label class="field">
            <span>表达式</span>
            <textarea class="mono" rows="2" spellcheck="false" :value="variable.expr" @change="updateVariable(index, { expr: ($event.target as HTMLTextAreaElement).value })" />
            <small v-if="rangeOf(variable.name)" class="range">取值 {{ rangeOf(variable.name) }}，由题目的分值范围推出</small>
          </label>
          <label class="field">
            <span>显示名称</span>
            <input :value="variable.label ?? ''" placeholder="结果页上显示的名字，不填用变量名" @change="updateVariable(index, { label: ($event.target as HTMLInputElement).value })" />
          </label>
          <button type="button" class="link" @click="removeVariable(index)">删除</button>
        </div>
        <button type="button" class="add" @click="addVariable">添加计算变量</button>
      </section>
    </aside>
  </div>
</template>

<style scoped>
.range {
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.flow {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 400px;
  grid-template-rows: minmax(0, 1fr);
  height: calc(100vh - 56px - 42px);
  min-height: 480px;
}

/* 流程图是下沉的桌面，节点是放在上面的卡片。 */
.canvas {
  display: flex;
  flex-direction: column;
  min-width: 0;
  padding: var(--space-6) var(--space-8) 0;
  background: var(--surface-sunken);
  box-shadow: var(--elev-sunken);
}

.heading h1 {
  font-size: var(--text-h2);
  line-height: 1.25;
}

.heading p {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.graph {
  flex: 1;
  min-height: 0;
  margin-top: var(--space-3);
  overflow-y: auto;
}

.node {
  position: relative;
  display: flex;
  flex-direction: column;
  justify-content: center;
  width: 100%;
  height: 100%;
  padding: var(--space-2) var(--space-3);
  overflow: hidden;
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  color: var(--ink);
  font-family: var(--font-serif);
  text-align: left;
  box-shadow: var(--elev-2);
  cursor: pointer;
  transition:
    box-shadow var(--dur) var(--ease-out),
    transform var(--dur) var(--ease-out),
    border-color var(--dur) var(--ease-out);
}

/* 悬停或选中时抬起。 */
.node:hover,
.node[aria-pressed='true'] {
  box-shadow: var(--elev-3);
  transform: translateY(-1px);
}

.node[data-kind='branch'],
.node[data-kind='randomizer'] {
  background: var(--surface);
  border: 1.5px solid var(--line-ink);
}

.node[data-kind='end'] {
  background: var(--secondary);
}

.node[aria-pressed='true'] {
  outline: 2px solid var(--clay);
}

/* 选中的节点被键盘聚焦时，焦点框让到描边外面，两者都看得见。 */
.node[aria-pressed='true']:focus-visible {
  outline-color: var(--ring);
  outline-offset: 3px;
}

.caption {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.title {
  overflow: hidden;
  font-size: 15px;
  line-height: 1.5;
  font-weight: 500;
  white-space: nowrap;
  text-overflow: ellipsis;
}

/* 编译报告面板比画布高一层：定位加 z-index，让阴影压在画布上。方向性阴影自带分隔线。 */
.side {
  position: relative;
  z-index: var(--z-panel);
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  padding: var(--space-6);
  overflow-y: auto;
  background: var(--surface);
  box-shadow: var(--elev-side-left);
  font-size: var(--text-label);
}

.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.panel + .panel {
  padding-top: var(--space-5);
  border-top: 1px solid var(--line);
}

h2 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

h2.verdict {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

h3 {
  margin-top: var(--space-2);
  font-family: var(--font-sans);
  font-size: var(--text-label);
}

.stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-2);
}

.stats div {
  padding: var(--space-3);
}

.stats div + div {
  border-left: 1px solid var(--line);
}

.stats strong {
  display: block;
  font-size: 22px;
}

.stats span {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.warning {
  color: var(--warning);
}

.issue {
  padding: var(--space-3);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-2);
}

.issue[data-severity='error'] {
  border-color: var(--danger);
}

.issue-meta {
  display: flex;
  justify-content: space-between;
  gap: var(--space-2);
  margin-top: var(--space-1);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.path {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 48px 84px;
  gap: var(--space-2);
  align-items: center;
  min-height: 32px;
  border-top: 1px solid var(--line);
}

.path .mono {
  font-size: var(--text-xs);
  text-align: right;
}

.muted {
  color: var(--ink-muted);
}

.passed {
  color: var(--success);
}

.row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.tool {
  flex: 1;
  min-height: 34px;
  padding: 0 var(--space-3);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.tool:hover:not(:disabled) {
  background: var(--secondary);
}

.tool:active:not(:disabled) {
  transform: translateY(1px);
}

.tool:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.link {
  align-self: flex-start;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  cursor: pointer;
}

.link:hover:not(:disabled) {
  text-decoration: underline;
}

.link:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.note {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.field {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.field > span {
  font-weight: 500;
}

input,
select,
textarea {
  width: 100%;
  min-height: 34px;
  padding: var(--space-1) var(--space-2);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
}

.entry {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-2);
}

.add {
  min-height: 34px;
  border: 1px dashed var(--ink-muted);
  border-radius: var(--radius);
  background: transparent;
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.add:hover {
  background: var(--secondary);
}

.failure {
  padding: var(--space-3) var(--space-6);
  color: var(--danger);
}

:deep(.vue-flow__handle) {
  width: 1px;
  min-width: 1px;
  height: 1px;
  min-height: 1px;
  background: transparent;
  border: 0;
}

:deep(.vue-flow__edge-path) {
  stroke: var(--ink-muted);
  stroke-width: 1.3;
}

:deep(.edge-jump .vue-flow__edge-path) {
  stroke-dasharray: 4 4;
}

:deep(.vue-flow__edge-textbg) {
  fill: var(--surface-sunken);
}

:deep(.vue-flow__edge-text) {
  fill: var(--ink-muted);
  font-family: var(--font-sans);
  font-size: 12px;
}

:deep(.vue-flow__node) {
  padding: 0;
  border: 0;
  background: transparent;
}

@media (max-width: 1040px) {
  .flow {
    height: auto;
    grid-template-columns: minmax(0, 1fr);
    grid-template-rows: none;
  }

  /* 上下排列时整页滚动，画布按图的高度展开。 */
  .graph {
    flex: none;
    overflow: visible;
  }

  /* 上下排列时，面板从下方压在画布上。 */
  .side {
    box-shadow: var(--elev-up);
  }
}
</style>
