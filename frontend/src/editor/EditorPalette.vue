<script setup lang="ts">
// 对应功能：EDT-02 添加题目、EDT-03 题目大纲
import { computed, ref } from 'vue'
import ScalePicker from '@/library/ScalePicker.vue'
import ImportDrawer from './ImportDrawer.vue'
import { questionGroups, type QuestionTypeDefinition } from '@/questions/registry'
import { useEditorStore } from '@/stores/editor'
import { blocksInFlowOrder } from './operations'

const emit = defineEmits<{ add: [type: QuestionTypeDefinition]; locate: [itemId: string]; suggest: [] }>()
const store = useEditorStore()
const pickerOpen = ref(false)
const importOpen = ref(false)

function onInserted(itemId: string) {
  pickerOpen.value = false
  emit('locate', itemId)
}

const outline = computed(() => (store.definition ? blocksInFlowOrder(store.definition) : []))

function onDragStart(event: DragEvent, type: string) {
  event.dataTransfer?.setData('application/x-wenqu-type', type)
  if (event.dataTransfer) event.dataTransfer.effectAllowed = 'copy'
}

function severityOf(itemId: string) {
  const diagnostics = store.diagnosticsFor(itemId)
  if (diagnostics.some((entry) => entry.severity === 'error')) return 'error'
  if (diagnostics.some((entry) => entry.severity === 'warning')) return 'warning'
  return undefined
}

function pad(number: number) {
  return String(number).padStart(2, '0')
}
</script>

<template>
  <aside class="palette sans" aria-label="题型和大纲">
    <div v-for="group in questionGroups" :key="group.name" class="group">
      <p class="caption">{{ group.name }}</p>
      <div class="grid">
        <button
          v-for="type in group.items"
          :key="type.type"
          type="button"
          class="type"
          draggable="true"
          @click="emit('add', type)"
          @dragstart="onDragStart($event, type.type)"
        >
          {{ type.label }}
        </button>
        <!-- AI-26：不是题型，点开补题抽屉，所以不能拖。 -->
        <button v-if="group.name === '研究与 AI'" type="button" class="type type--action" @click="emit('suggest')">AI 补题</button>
      </div>
    </div>

    <div class="group">
      <p class="caption">量表库</p>
      <button type="button" class="library" @click="pickerOpen = true">插入成熟量表</button>
    </div>
    <div class="group">
      <p class="caption">批量</p>
      <button type="button" class="library" @click="importOpen = true">粘贴文本 / Excel 建题</button>
    </div>
    <ImportDrawer v-model="importOpen" @inserted="emit('locate', $event)" />
    <ScalePicker v-if="pickerOpen" @close="pickerOpen = false" @inserted="onInserted" />

    <p class="caption outline-caption">大纲</p>
    <nav aria-label="题目大纲">
      <div v-for="(block, index) in outline" :key="block.id" class="outline-block">
        <p class="outline-title"><span class="mono">{{ pad(index + 1) }}</span>{{ block.title || '未命名题组' }}</p>
        <button
          v-for="item in block.items"
          :key="item.id"
          type="button"
          class="outline-item"
          :class="{ 'is-selected': store.selectedItemId === item.id }"
          @click="emit('locate', item.id)"
        >
          <span class="outline-text">{{ item.title || '未填写题干' }}</span>
          <span v-if="severityOf(item.id)" class="marker" :data-severity="severityOf(item.id)" :aria-label="severityOf(item.id) === 'error' ? '有错误' : '有警告'" />
        </button>
      </div>
    </nav>
  </aside>
</template>

<style scoped>
/* 面板比画布高一层：定位加 z-index，让阴影压在画布上。 */
.palette {
  position: relative;
  z-index: var(--z-panel);
  padding: var(--space-4);
  overflow-y: auto;
  background: var(--surface);
  box-shadow: var(--elev-side-right);
}

.caption {
  margin-bottom: var(--space-2);
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

.group {
  margin-bottom: var(--space-4);
}

.grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 6px;
}

.type,
.library {
  height: 34px;
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
  transition:
    border-color var(--dur-fast) var(--ease-out),
    box-shadow var(--dur) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.type {
  cursor: grab;
}

.type.type--action,
.type.type--action:active {
  cursor: pointer;
}

.library {
  width: 100%;
  cursor: pointer;
}

/* 题型是可以拿起来的小纸片：悬停时浮起，按下时落回去。 */
.type:hover,
.library:hover {
  border-color: var(--clay);
  box-shadow: var(--elev-2);
  transform: translateY(-1px);
}

.type:active,
.library:active {
  box-shadow: none;
  transform: none;
}

.type:active {
  cursor: grabbing;
}

.outline-caption {
  padding-top: var(--space-4);
  border-top: 1px solid var(--line);
}

.outline-block {
  margin-bottom: var(--space-2);
}

.outline-title {
  display: flex;
  gap: var(--space-2);
  font-size: var(--text-label);
  font-weight: 500;
}

.outline-title .mono {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.outline-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
  width: 100%;
  padding: 3px var(--space-2) 3px var(--space-5);
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-muted);
  font-size: var(--text-label);
  text-align: left;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.outline-item:hover {
  background: var(--secondary);
  color: var(--ink);
}

.outline-item.is-selected {
  background: var(--clay-tint);
  color: var(--ink);
}

.outline-text {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.marker {
  flex: none;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--warning);
}

.marker[data-severity='error'] {
  background: var(--danger);
}

/* 窄屏时三栏竖排（画布在最上面），侧向阴影不再贴合布局，改成顶部一条分隔线。 */
@media (max-width: 960px) {
  .palette {
    box-shadow: 0 -1px 0 var(--line);
  }
}
</style>
