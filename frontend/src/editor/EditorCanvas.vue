<script setup lang="ts">
// 对应功能：EDT-08 分页和题组
import { computed, ref } from 'vue'
import { findQuestionType } from '@/questions/registry'
import { useEditorStore } from '@/stores/editor'
import type { Block, Item } from '@/protocol/survey'
import { addBlock, blocksInFlowOrder, duplicateItem, findBlockOfItem, moveItem, removeBlock, removeItem } from './operations'

const emit = defineEmits<{ dropType: [type: string, blockId: string, index: number] }>()
const store = useEditorStore()

const blocks = computed(() => (store.definition ? blocksInFlowOrder(store.definition) : []))
const dropTarget = ref<string | null>(null)
/** 正在被拖的题卡，只用于样式。 */
const draggingId = ref<string | null>(null)
let dragTimer = 0

const numbers = computed(() => {
  const map = new Map<string, number>()
  let count = 0
  for (const block of blocks.value) {
    for (const item of block.items) {
      if (findQuestionType(item.type)?.answerable) map.set(item.id, ++count)
    }
  }
  return map
})

function select(item: Item) {
  store.selectedItemId = item.id
}

function move(item: Item, delta: number) {
  store.mutate((draft) => {
    const block = findBlockOfItem(draft, item.id)
    if (!block) return
    const index = block.items.findIndex((candidate) => candidate.id === item.id)
    moveItem(draft, item.id, block.id, index + delta)
  })
}

function copy(item: Item) {
  store.mutate((draft) => {
    const created = duplicateItem(draft, item.id)
    if (created) store.selectedItemId = created.id
  })
}

function remove(item: Item) {
  store.mutate((draft) => removeItem(draft, item.id))
  if (store.selectedItemId === item.id) store.selectedItemId = null
}

function renameBlock(block: Block, title: string) {
  store.mutate((draft) => {
    const target = draft.blocks.find((candidate) => candidate.id === block.id)
    if (target) target.title = title
  }, `block-title:${block.id}`)
}

function insertBlock(after?: string) {
  store.mutate((draft) => {
    addBlock(draft, `第 ${draft.blocks.length + 1} 页`, after)
  })
}

function deleteBlock(block: Block) {
  if (block.items.length > 0 && !window.confirm(`删除“${block.title ?? block.id}”和里面的 ${block.items.length} 道题？可以撤销。`)) return
  store.mutate((draft) => removeBlock(draft, block.id))
}

function onDragStart(event: DragEvent, item: Item) {
  event.dataTransfer?.setData('application/x-wenqu-item', item.id)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'move'
  // 浏览器在 dragstart 之后才截取跟着指针走的拖影，样式晚一拍再变，拖影保持题卡原样。
  dragTimer = window.setTimeout(() => (draggingId.value = item.id))
}

function endDrag() {
  window.clearTimeout(dragTimer)
  draggingId.value = null
}

function onDragEnd() {
  endDrag()
  dropTarget.value = null
}

function onDragOver(event: DragEvent, key: string) {
  event.preventDefault()
  dropTarget.value = key
}

function onDrop(event: DragEvent, block: Block, index: number) {
  event.preventDefault()
  dropTarget.value = null
  endDrag()
  const itemId = event.dataTransfer?.getData('application/x-wenqu-item')
  const type = event.dataTransfer?.getData('application/x-wenqu-type')
  if (type) {
    emit('dropType', type, block.id, index)
  } else if (itemId) {
    const sameBlockIndex = block.items.findIndex((candidate) => candidate.id === itemId)
    const adjusted = sameBlockIndex >= 0 && sameBlockIndex < index ? index - 1 : index
    store.mutate((draft) => moveItem(draft, itemId, block.id, adjusted))
  }
}

function pad(number: number) {
  return String(number).padStart(2, '0')
}

function badges(item: Item): string[] {
  const list: string[] = []
  if (item.origin?.type === 'scale') list.push(item.origin.part === 'prompt' ? '量表指导语' : item.origin.part === 'credit' ? '量表署名' : '量表原题')
  if (item.visibleIf) list.push('有显示条件')
  if (item.jumps?.length) list.push(`跳转 ${item.jumps.length} 条`)
  if (item.tags?.includes('attention-check')) list.push('注意力题')
  if (item.tags?.includes('background')) list.push('背景题')
  if (item.tags?.includes('pair-code')) list.push('配对码')
  return list
}
</script>

<template>
  <main class="canvas">
    <div class="column">
      <section v-for="(block, blockIndex) in blocks" :key="block.id" class="block">
        <header class="block-header">
          <span class="index mono">{{ pad(blockIndex + 1) }}</span>
          <input class="block-title" :value="block.title" placeholder="题组标题" aria-label="题组标题" @input="renameBlock(block, ($event.target as HTMLInputElement).value)" />
          <span class="meta sans">{{ block.items.length }} 题</span>
          <button type="button" class="tool sans" :disabled="blocks.length === 1" @click="deleteBlock(block)">删除</button>
        </header>

        <p v-if="block.visibleIf" class="meta sans condition">显示条件：<code class="mono">{{ block.visibleIf }}</code></p>

        <!-- 每道题连同它上方的落点包成一项，新增、删除、换位时由 TransitionGroup 做过渡。定位用的 id 仍在题卡上。 -->
        <TransitionGroup name="item" tag="div" class="items">
          <div v-for="(item, index) in block.items" :key="item.id" class="item">
            <div class="drop" :class="{ 'is-over': dropTarget === item.id }" @dragover="onDragOver($event, item.id)" @dragleave="dropTarget = null" @drop="onDrop($event, block, index)" />
            <article
              :id="`editor-item-${item.id}`"
              class="card"
              :class="{ 'is-selected': store.selectedItemId === item.id, 'is-dragging': draggingId === item.id }"
              draggable="true"
              tabindex="0"
              @click="select(item)"
              @keydown.enter.self="select(item)"
              @dragstart="onDragStart($event, item)"
              @dragend="onDragEnd"
            >
              <div class="card-head">
                <h3 v-if="item.type !== 'note'">
                  <span v-if="numbers.get(item.id)" class="number mono">Q{{ numbers.get(item.id) }}</span>
                  {{ item.title || '未填写题干' }}
                  <span v-if="item.required" class="required">*</span>
                </h3>
                <div class="badges sans">
                  <span v-for="badge in badges(item)" :key="badge" class="badge">{{ badge }}</span>
                  <span v-if="store.diagnosticsFor(item.id).length" class="badge badge--warn">{{ store.diagnosticsFor(item.id).length }} 个问题</span>
                </div>
              </div>
              <p v-if="item.description" class="description sans">{{ item.description }}</p>
              <component :is="findQuestionType(item.type)?.widget" v-if="findQuestionType(item.type)" :item="item" :model-value="undefined" :readonly="true" />
              <p v-else class="description sans">未知题型：{{ item.type }}</p>
              <Transition name="tools">
                <div v-if="store.selectedItemId === item.id" class="tools sans">
                  <button type="button" class="tool" :disabled="index === 0" @click.stop="move(item, -1)">上移</button>
                  <button type="button" class="tool" :disabled="index === block.items.length - 1" @click.stop="move(item, 1)">下移</button>
                  <button type="button" class="tool" @click.stop="copy(item)">复制</button>
                  <button type="button" class="tool tool--danger" @click.stop="remove(item)">删除</button>
                </div>
              </Transition>
            </article>
          </div>
        </TransitionGroup>

        <div
          class="drop drop--end sans"
          :class="{ 'is-over': dropTarget === `end:${block.id}`, 'drop--empty': block.items.length === 0 }"
          @dragover="onDragOver($event, `end:${block.id}`)"
          @dragleave="dropTarget = null"
          @drop="onDrop($event, block, block.items.length)"
        >
          {{ block.items.length === 0 ? '点击左侧题型添加，或把题型拖到这里' : '' }}
        </div>
        <button type="button" class="add-block sans" @click="insertBlock(block.id)">在这里添加一页</button>
      </section>
    </div>
  </main>
</template>

<style scoped>
/* 画布是下沉的桌面，题卡是放在上面的纸。 */
.canvas {
  /* 题型组件里有绝对定位的隐藏输入框，容器要定位才能把它们裁在滚动区域内。 */
  position: relative;
  padding: var(--space-6) var(--space-8);
  overflow-y: auto;
  background: var(--surface-sunken);
  box-shadow: var(--elev-sunken);
}

@media (max-width: 640px) {
  .canvas {
    padding: var(--space-4);
  }
}

.column {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  width: 100%;
  max-width: 720px;
  margin: 0 auto;
}

.block-header {
  display: flex;
  align-items: center;
  gap: var(--space-3);
}

.index {
  padding: 3px 6px;
  background: var(--secondary);
  border-radius: var(--radius-sm);
  font-size: var(--text-xs);
}

.block-title {
  flex: 1;
  min-width: 0;
  padding: 2px 4px;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  font-size: var(--text-h3);
  font-weight: 500;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out);
}

.block-title:hover,
.block-title:focus {
  border-color: var(--line);
  background: var(--surface-raised);
}

.meta {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.condition {
  margin: var(--space-1) 0 0 var(--space-8);
}

/* 离场的题卡脱离文档流，要有定位的容器来保持它的位置和宽度。 */
.items {
  position: relative;
}

.card {
  padding: var(--space-5) 22px;
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-2);
  cursor: pointer;
  transition:
    box-shadow var(--dur) var(--ease-out),
    transform var(--dur) var(--ease-out),
    border-color var(--dur) var(--ease-out),
    background-color var(--dur) var(--ease-out),
    opacity var(--dur) var(--ease-out);
}

/* 悬停时抬起；选中后保持抬起，并保留陶土色描边。 */
.card:hover,
.card.is-selected {
  box-shadow: var(--elev-3);
  transform: translateY(-1px);
}

.card.is-selected {
  border-color: var(--clay);
  outline: 2px solid var(--clay);
}

/* 选中的题卡被键盘聚焦时，焦点框让到描边外面，两者都看得见。 */
.card.is-selected:focus-visible {
  outline-offset: 3px;
}

/* 拿起来了：原位只留下一个虚线的空位，纸在指针上。 */
.card.is-dragging {
  background: transparent;
  border-color: var(--ink-muted);
  border-style: dashed;
  outline-color: transparent;
  box-shadow: var(--elev-sunken);
  opacity: 0.5;
  transform: scale(0.985);
}

.card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

h3 {
  margin-bottom: var(--space-3);
  font-size: var(--text-body);
  line-height: 1.6;
}

.number {
  margin-right: var(--space-2);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.required {
  margin-left: var(--space-1);
  color: var(--danger);
}

.description {
  margin: calc(var(--space-2) * -1) 0 var(--space-3);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.badges {
  display: flex;
  flex: none;
  gap: var(--space-1);
}

.badge {
  display: inline-flex;
  align-items: center;
  height: 22px;
  padding: 0 8px;
  border-radius: var(--radius-pill);
  background: var(--clay-tint);
  color: var(--primary-strong);
  font-size: var(--text-xs);
  font-weight: 500;
}

.badge--warn {
  background: var(--warning-tint);
  color: var(--warning);
}

.tools {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-1);
  margin-top: var(--space-3);
}

/* 工具条进场：淡入并从上方落到位。离场不做动画，取消选中时立刻收起。 */
.tools-enter-active {
  transition:
    opacity var(--dur) var(--ease-out),
    transform var(--dur) var(--ease-out);
}

.tools-enter-from {
  opacity: 0;
  transform: translateY(calc(var(--space-2) * -1));
}

.tool {
  height: 28px;
  padding: 0 var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: transparent;
  font-size: var(--text-xs);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out),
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

.tool--danger {
  color: var(--danger);
}

.tool--danger:hover:not(:disabled) {
  background: var(--danger-tint);
  border-color: var(--danger);
}

/*
 * 落点。平时是题卡之间的空隙；拖到上面时空隙撑开，中间出现一条带端点的插入线。
 * 线和端点用伪元素画，不能换成子元素：指针移到子元素上会触发 dragleave，指示会闪。
 */
.drop {
  position: relative;
  height: var(--space-3);
  transition: height var(--dur) var(--ease-out);
}

.drop::before,
.drop::after {
  position: absolute;
  top: 50%;
  content: '';
  opacity: 0;
  pointer-events: none;
  transition:
    opacity var(--dur-fast) var(--ease-out),
    transform var(--dur) var(--ease-out);
}

.drop::before {
  right: 0;
  left: 0;
  height: 2px;
  margin-top: -1px;
  background: var(--clay);
  border-radius: var(--radius-pill);
  transform: scaleX(0.4);
  transform-origin: left center;
}

.drop::after {
  left: -5px;
  width: 10px;
  height: 10px;
  margin-top: -5px;
  background: var(--surface-sunken);
  border: 2px solid var(--clay);
  border-radius: 50%;
  transform: scale(0.4);
}

.drop.is-over {
  height: var(--space-6);
}

.drop.is-over::before {
  opacity: 1;
  transform: scaleX(1);
}

.drop.is-over::after {
  opacity: 1;
  transform: scale(1);
}

.drop--end,
.drop--end.is-over {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: var(--space-6);
  height: auto;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

/* 空题组的落点是一个虚线框，拖到上面时整框亮起，不画插入线。 */
.drop--empty {
  min-height: var(--space-12);
  padding: var(--space-3);
  border: 1px dashed var(--line);
  border-radius: var(--radius);
  text-align: center;
  transition:
    background-color var(--dur) var(--ease-out),
    border-color var(--dur) var(--ease-out),
    color var(--dur) var(--ease-out);
}

.drop--empty::before,
.drop--empty::after {
  display: none;
}

.drop--empty.is-over {
  background: var(--clay-tint);
  border-color: var(--clay);
  color: var(--ink);
}

/* 题目列表的进出和换位。 */
.item-enter-active {
  transition:
    opacity var(--dur-slow) var(--ease-out),
    transform var(--dur-slow) var(--ease-out);
}

.item-leave-active {
  position: absolute;
  right: 0;
  left: 0;
  pointer-events: none;
  transition:
    opacity var(--dur) var(--ease-in-out),
    transform var(--dur) var(--ease-in-out);
}

.item-enter-from {
  opacity: 0;
  transform: translateY(calc(var(--space-3) * -1));
}

.item-leave-to {
  opacity: 0;
  transform: scale(0.97);
}

.item-move {
  transition: transform var(--dur-slow) var(--ease-out);
}

.add-block {
  width: 100%;
  height: 32px;
  margin-top: var(--space-1);
  border: 1px dashed var(--line);
  border-radius: var(--radius);
  background: transparent;
  color: var(--ink-muted);
  font-size: var(--text-xs);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.add-block:hover {
  background: var(--surface-raised);
  border-color: var(--clay);
  color: var(--ink);
}
</style>
