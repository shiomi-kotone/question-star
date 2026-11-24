<script setup lang="ts">
// 对应功能：EDT-01 三栏布局
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { ApiError } from '@/api/http'
import { getVersionDiff, publishSurvey, type VersionDiffView } from '@/api/surveys'
import AiSuggestPanel from '@/ai/AiSuggestPanel.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import DryRunPanel from '@/dryrun/DryRunPanel.vue'
import EditorCanvas from '@/editor/EditorCanvas.vue'
import EditorInspector from '@/editor/EditorInspector.vue'
import EditorPalette from '@/editor/EditorPalette.vue'
import ProblemPanel from '@/editor/ProblemPanel.vue'
import { diagnosticSubject } from '@/editor/diagnostics'
import { addItem, blocksInFlowOrder, findBlockOfItem } from '@/editor/operations'
import { findQuestionType, type QuestionTypeDefinition } from '@/questions/registry'
import { useEditorStore } from '@/stores/editor'
import { useSurveyStore } from '@/stores/survey'
import VersionDiffList from '@/versions/VersionDiffList.vue'
import { breakingConsequence, diffHeadline } from '@/versions/diff'

const route = useRoute()
const router = useRouter()
const store = useEditorStore()
const surveys = useSurveyStore()
const surveyId = String(route.params.surveyId)

const failure = ref('')
const publishOpen = ref(false)
const publishing = ref(false)
const publishError = ref('')
/** 发布前看草稿相对当前发布版本改了什么（MGT-10）。有破坏性改动时要勾选确认。 */
const pending = ref<VersionDiffView | null>(null)
const pendingError = ref('')
const breakingConfirmed = ref(false)
const hasBreaking = computed(() => (pending.value?.counts.breaking ?? 0) > 0)

async function loadPending() {
  pending.value = null
  pendingError.value = ''
  breakingConfirmed.value = false
  if (surveys.current?.publishedVersion == null) return
  try {
    pending.value = await getVersionDiff(surveyId, 'published', 'draft')
  } catch (cause) {
    pendingError.value = (cause as ApiError).message
  }
}

/** 发布前空跑（CHK-18）。先把没保存的修改存上，空跑读的是服务端的草稿。 */
const dryRunOpen = ref(false)

async function openDryRun() {
  await store.flush()
  publishOpen.value = false
  dryRunOpen.value = true
}

function onDryRunLocate(itemId: string) {
  dryRunOpen.value = false
  locate(itemId)
}

/** AI 补题抽屉（AI-26）。从问题面板打开时预选那个研究问题。 */
const suggestOpen = ref(false)
const suggestRq = ref<string | null>(null)

function openSuggest(rq: string | null = null) {
  suggestRq.value = rq
  suggestOpen.value = true
}

function onSuggested(itemId: string) {
  suggestOpen.value = false
  locate(itemId)
}

const saveText = computed(() => {
  switch (store.saveState) {
    case 'saved':
      return '已自动保存'
    case 'dirty':
    case 'saving':
      return '正在保存'
    case 'conflict':
      return '内容在别处被修改过，请刷新页面'
    default:
      return '保存失败，内容已保留在本机'
  }
})

const blockers = computed(() => (store.report?.diagnostics ?? []).filter((entry) => entry.severity === 'error'))
const warnings = computed(() => (store.report?.diagnostics ?? []).filter((entry) => entry.severity === 'warning'))

function placeNew(type: QuestionTypeDefinition, blockId: string, index?: number) {
  store.mutate((draft) => {
    const created = addItem(draft, blockId, { type: type.type, ...type.create() }, index, type.answerable)
    store.selectedItemId = created.id
  })
  void scrollTo(store.selectedItemId)
}

function addFromPalette(type: QuestionTypeDefinition) {
  const definition = store.definition
  if (!definition) return
  const selected = store.selectedItemId
  const block = selected ? findBlockOfItem(definition, selected) : blocksInFlowOrder(definition).at(-1)
  if (!block) return
  const index = selected ? block.items.findIndex((item) => item.id === selected) + 1 : block.items.length
  placeNew(type, block.id, index)
}

function addFromDrop(type: string, blockId: string, index: number) {
  const definition = findQuestionType(type)
  if (definition) placeNew(definition, blockId, index)
}

async function scrollTo(itemId: string | null) {
  await nextTick()
  // 脚本里指定的平滑滚动不受样式表控制，系统要求减少动态效果时要自己关掉。
  const behavior = window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth'
  if (itemId) document.getElementById(`editor-item-${itemId}`)?.scrollIntoView({ behavior, block: 'center' })
}

function locate(itemId: string) {
  store.selectedItemId = itemId
  void scrollTo(itemId)
}

async function openPublish() {
  publishError.value = ''
  await store.flush()
  await Promise.all([store.runCheck(), loadPending()])
  publishOpen.value = true
}

async function publish() {
  publishing.value = true
  publishError.value = ''
  try {
    surveys.replace(await publishSurvey(surveyId, true, breakingConfirmed.value))
    publishOpen.value = false
    void router.push({ name: 'survey-distribute', params: route.params })
  } catch (cause) {
    const error = cause as ApiError
    publishError.value = error.message
    // 对比没读到或打开后草稿又变了：重新读一遍，让确认框出现。
    if (error.code === 'VERSION_BREAKING_UNCONFIRMED') await loadPending()
  } finally {
    publishing.value = false
  }
}

function onKeydown(event: KeyboardEvent) {
  if (!(event.ctrlKey || event.metaKey) || event.key.toLowerCase() !== 'z') return
  const target = event.target as HTMLElement
  if (target.matches('input, textarea, select')) return
  event.preventDefault()
  if (event.shiftKey) store.redo()
  else store.undo()
}

onMounted(async () => {
  window.addEventListener('keydown', onKeydown)
  try {
    await store.load(surveyId)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  void store.flush()
})
</script>

<template>
  <Teleport to="#survey-header-actions">
    <span class="save sans" :data-state="store.saveState" aria-live="polite">
      <span :key="saveText" class="save-text">{{ saveText }}</span>
    </span>
    <button type="button" class="tool sans" :disabled="!store.canUndo" @click="store.undo()">撤销</button>
    <button type="button" class="tool sans" :disabled="!store.canRedo" @click="store.redo()">重做</button>
    <RouterLink class="tool sans" :to="{ name: 'survey-preview', params: route.params }">预览</RouterLink>
    <button type="button" class="tool sans" title="生成模拟答卷，走通统计和导出" @click="openDryRun">空跑</button>
    <button type="button" class="publish sans" @click="openPublish">发布</button>
  </Teleport>

  <p v-if="failure" class="failure sans" role="alert">{{ failure }}</p>
  <p v-if="store.restoredBackup" class="notice sans">已恢复上次没有保存成功的内容。</p>

  <div v-if="store.definition" class="editor">
    <div class="columns">
      <EditorPalette @add="addFromPalette" @locate="locate" @suggest="openSuggest()" />
      <EditorCanvas @drop-type="addFromDrop" />
      <EditorInspector />
    </div>
    <ProblemPanel @locate="locate" @suggest="openSuggest" />
  </div>

  <UiDrawer v-model="suggestOpen" title="AI 补题" :close-on-scrim="false">
    <AiSuggestPanel :initial-rq="suggestRq" @inserted="onSuggested" @cancel="suggestOpen = false" />
  </UiDrawer>

  <UiDrawer v-model="dryRunOpen" title="发布前空跑" width="42rem">
    <DryRunPanel :survey-id="surveyId" @locate="onDryRunLocate" />
  </UiDrawer>

  <UiDialog v-model="publishOpen" title="发布问卷">
    <template v-if="blockers.length">
      <p class="danger">还有 {{ blockers.length }} 个错误，修复后才能发布。</p>
      <ul class="entries"><li v-for="(entry, index) in blockers" :key="index"><span class="mono">{{ entry.code }}</span> <strong v-if="diagnosticSubject(store.definition, entry)">{{ diagnosticSubject(store.definition, entry) }}</strong> {{ entry.message }}</li></ul>
    </template>
    <template v-else>
      <p>发布后会保存一份不可变的版本，答卷绑定这个版本。之后的修改需要再次发布才生效。</p>
      <p class="hint">
        发布前可以先<button type="button" class="link" @click="openDryRun">空跑一遍</button>：按流程生成模拟答卷，看有没有填不下去的题，统计和导出能不能跑通。
      </p>
      <template v-if="warnings.length">
        <p class="warning">有 {{ warnings.length }} 个警告，确认后可以继续发布：</p>
        <ul class="entries"><li v-for="(entry, index) in warnings" :key="index"><span class="mono">{{ entry.code }}</span> <strong v-if="diagnosticSubject(store.definition, entry)">{{ diagnosticSubject(store.definition, entry) }}</strong> {{ entry.message }}</li></ul>
      </template>
      <section v-if="pending" class="changes" aria-label="这次发布的改动">
        <p class="changes-head" :data-level="pending.level ?? 'none'">{{ diffHeadline(pending) }}</p>
        <!-- 确认框放在列表前面：改动多时不用滚到底才能确认。 -->
        <div v-if="hasBreaking" class="breaking">
          <p>{{ breakingConsequence(pending) }}</p>
          <label class="confirm"><input v-model="breakingConfirmed" type="checkbox" /> 我知道新旧版本的答卷要分开统计</label>
        </div>
        <VersionDiffList v-if="pending.changes.length" :changes="pending.changes" compact />
      </section>
      <p v-else-if="pendingError" class="hint">没能读取这次的改动：{{ pendingError }}</p>
    </template>
    <p v-if="publishError" class="danger" role="alert">{{ publishError }}</p>
    <template #footer>
      <button type="button" class="button button--ghost" @click="publishOpen = false">{{ blockers.length ? '返回修改' : '取消' }}</button>
      <button v-if="!blockers.length" type="button" class="button button--primary" :disabled="publishing || (hasBreaking && !breakingConfirmed)" @click="publish">{{ warnings.length || hasBreaking ? '确认并发布' : '发布' }}</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.changes {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
}

.changes-head {
  font-weight: 500;
}

.changes-head[data-level='breaking'] {
  color: var(--danger);
}

.breaking {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--danger-tint);
  color: var(--ink);
  font-size: var(--text-sm);
}

.confirm {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-weight: 500;
}

.editor {
  display: flex;
  flex-direction: column;
  height: calc(100vh - 56px - 42px);
  min-height: 480px;
}

.columns {
  display: grid;
  flex: 1;
  grid-template-columns: 264px minmax(0, 1fr) 320px;
  grid-template-rows: minmax(0, 1fr);
  min-height: 0;
}

/* 留出最常见文字的宽度并靠右对齐，文字切换时旁边的按钮不会跟着跳。 */
.save {
  display: inline-block;
  min-width: 5em;
  font-size: var(--text-xs);
  color: var(--ink-muted);
  text-align: right;
  transition: color var(--dur) var(--ease-out);
}

/* 文字内容变了才会换一个节点（key 是文字本身），新节点做一次短的淡入，旧的直接换掉，不做淡出。 */
.save-text {
  animation: save-in var(--dur-fast) var(--ease-out);
}

@keyframes save-in {
  from {
    opacity: 0;
  }
}

.save[data-state='failed'],
.save[data-state='conflict'] {
  color: var(--danger);
}

.tool {
  display: inline-flex;
  align-items: center;
  height: 36px;
  padding: 0 14px;
  background: transparent;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  color: var(--ink);
  font-size: var(--text-label);
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.tool:hover:not(:disabled) {
  background: var(--secondary);
  color: var(--ink);
}

.tool:active:not(:disabled),
.publish:active {
  box-shadow: none;
  transform: translateY(1px);
}

.tool:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.publish {
  height: 36px;
  padding: 0 18px;
  background: var(--primary);
  border: 0;
  border-radius: var(--radius);
  color: var(--on-primary);
  font-size: var(--text-label);
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    box-shadow var(--dur) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.publish:hover {
  background: var(--primary-strong);
  box-shadow: var(--elev-2);
}

.publish:active {
  box-shadow: none;
}

.failure,
.notice {
  padding: var(--space-3) var(--space-6);
  font-size: var(--text-label);
}

.failure {
  color: var(--danger);
}

.notice {
  color: var(--info);
  background: var(--info-tint);
}

.entries {
  padding-left: var(--space-5);
  margin: 0;
}

.entries .mono {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.danger {
  color: var(--danger);
}

.warning {
  color: var(--warning);
}

.hint {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.link {
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary-strong);
  font: inherit;
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}

/* 1024px 也要能三栏编辑（设计规范第五节），两侧收窄，画布留出 500px 左右。 */
@media (max-width: 1279px) {
  .columns {
    grid-template-columns: 224px minmax(0, 1fr) 288px;
  }
}

/* 单栏时题目在最前面，题型面板和属性面板排在后面，不用先滚过整块题型按钮。 */
@media (max-width: 960px) {
  .editor {
    height: auto;
  }

  .canvas {
    order: -1;
  }

  .columns {
    grid-template-columns: minmax(0, 1fr);
    grid-template-rows: none;
  }
}
</style>
