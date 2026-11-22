<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import AiMark from '@/ai/AiMark.vue'
import { useAiStatus } from '@/ai/useAiStatus'
import { reviewSurvey, reviewTypeLabels, type ReviewIssue, type WritingReview } from '@/api/ai'
import type { ApiError } from '@/api/http'
import { useEditorStore } from '@/stores/editor'
import type { Diagnostic, Item } from '@/protocol/survey'
import { diagnosticSubject } from './diagnostics'
import { allItems, applyRewrite } from './operations'

const emit = defineEmits<{ locate: [itemId: string]; suggest: [rq: string | null] }>()
const store = useEditorStore()
const open = ref(false)

const { reason: aiReason, ready: aiReady } = useAiStatus()
const review = shallowRef<WritingReview | null>(null)
const reviewing = ref(false)
const reviewError = ref('')
const reviewStarted = ref(false)

function findItem(itemId: string): Item | undefined {
  return store.definition ? allItems(store.definition).find((item) => item.id === itemId) : undefined
}

function itemTitle(itemId: string, code: string) {
  return findItem(itemId)?.title || code
}

/** 题干加选项文字，用来判断检查之后题目有没有被改过。 */
function wordingOf(item: Item | undefined) {
  if (!item) return null
  const choices = Array.isArray(item.props?.choices) ? (item.props.choices as Array<{ label?: unknown }>) : []
  return JSON.stringify([item.title, choices.map((choice) => String(choice.label ?? ''))])
}

/** AI-10：检查结果到达时每道相关题的写法；本次忽略的条目（按序号）。 */
const snapshots = shallowRef(new Map<string, string | null>())
const ignored = ref(new Set<number>())

/** 采纳之后题目应有的写法：新题干，选项没改时沿用检查时的选项。 */
function rewrittenWording(issue: ReviewIssue) {
  const snapshot = snapshots.value.get(issue.itemId)
  if (!issue.rewrite || !snapshot) return null
  const [, options] = JSON.parse(snapshot) as [string, string[]]
  return JSON.stringify([issue.rewrite.title, issue.rewrite.options.length ? issue.rewrite.options : options])
}

/**
 * 每条改写的状态从题目当前的写法推出来，撤销、重做后自动跟着变：
 * 和检查时一样可以采纳；和改写后一样是已采纳；都不是说明题目被改过。
 */
function rewriteState(issue: ReviewIssue): 'ready' | 'adopted' | 'changed' {
  const current = wordingOf(findItem(issue.itemId))
  if (current !== null && current === rewrittenWording(issue)) return 'adopted'
  return current === snapshots.value.get(issue.itemId) ? 'ready' : 'changed'
}

/** 一次 mutate 算一步撤销。 */
function adopt(issue: ReviewIssue) {
  const rewrite = issue.rewrite
  if (!rewrite || rewriteState(issue) !== 'ready') return
  store.mutate((draft) => {
    applyRewrite(draft, issue.itemId, rewrite, issue.origin ?? null)
  })
}

/** AI-22：只给建议，不改题目。检查的是后端保存的草稿，所以先保存。 */
async function runReview() {
  if (!store.surveyId) return
  open.value = true
  reviewStarted.value = true
  reviewing.value = true
  reviewError.value = ''
  review.value = null
  ignored.value = new Set()
  try {
    await store.flush()
    if (store.saveState !== 'saved') {
      reviewError.value = store.saveError ?? '内容还没有保存完，请稍后再试'
      return
    }
    const result = await reviewSurvey(store.surveyId)
    snapshots.value = new Map(result.issues.map((issue) => [issue.itemId, wordingOf(findItem(issue.itemId))]))
    review.value = result
  } catch (cause) {
    reviewError.value = (cause as ApiError).message
  } finally {
    reviewing.value = false
  }
}

const order = { error: 0, warning: 1, hint: 2 }

const diagnostics = computed(() => [...(store.report?.diagnostics ?? [])].sort((a, b) => order[a.severity] - order[b.severity]))
const fastest = computed(() => {
  const paths = store.report?.paths ?? []
  if (paths.length === 0) return null
  const min = Math.min(...paths.map((path) => path.seconds.min))
  const max = Math.max(...paths.map((path) => path.seconds.max))
  return { min: Math.ceil(min / 60), max: Math.ceil(max / 60), count: paths.length, truncated: store.report?.pathsTruncated }
})

const summary = computed(() => {
  const { errors, warnings, hints } = store.counts
  if (errors + warnings + hints === 0) return '没有发现问题'
  return [errors && `${errors} 个错误`, warnings && `${warnings} 个警告`, hints && `${hints} 条提示`].filter(Boolean).join('，')
})

const severityLabel = { error: '错误', warning: '警告', hint: '提示' }

function locate(diagnostic: Diagnostic) {
  if (diagnostic.location.kind === 'item') emit('locate', diagnostic.location.id)
}
</script>

<template>
  <footer class="bar sans">
    <Transition name="fold">
      <div v-if="open" class="fold">
        <div class="fold-inner">
          <section class="panel" aria-label="问题面板">
            <div v-if="reviewStarted" class="review">
              <p class="review-head"><AiMark>AI 建议，仅供参考</AiMark><span v-if="review" class="mono">{{ review.model }}</span></p>
              <p v-if="reviewing" role="status">正在检查写法，可能需要一两分钟。</p>
              <p v-else-if="reviewError" class="danger" role="alert">{{ reviewError }}</p>
              <p v-else-if="review && review.issues.length === 0">AI 没有发现写法问题。</p>
              <ul v-else-if="review">
                <template v-for="(issue, index) in review.issues" :key="index">
                  <li v-if="!ignored.has(index)">
                    <button type="button" class="issue" @click="emit('locate', issue.itemId)">
                      <span class="issue-title">{{ itemTitle(issue.itemId, issue.code) }}</span>
                      <span class="tag">{{ reviewTypeLabels[issue.type] ?? issue.type }}</span>
                      <span>摘录：“{{ issue.evidence }}”</span>
                      <span>建议：{{ issue.suggestion }}</span>
                    </button>
                    <div v-if="issue.rewrite" class="rewrite">
                      <p class="rewrite-label">改为</p>
                      <p class="rewrite-title">{{ issue.rewrite.title }}</p>
                      <p v-if="issue.rewrite.options.length" class="rewrite-options">选项：{{ issue.rewrite.options.join('、') }}</p>
                      <p v-if="rewriteState(issue) === 'adopted'" class="rewrite-note" role="status">已采纳，可以撤销</p>
                      <p v-else class="rewrite-actions">
                        <span v-if="rewriteState(issue) === 'changed'" class="rewrite-note">题目已经改过，请重新检查</span>
                        <button type="button" class="act" :disabled="rewriteState(issue) !== 'ready'" @click="adopt(issue)">采纳</button>
                        <button type="button" class="act act--quiet" @click="ignored.add(index)">忽略</button>
                      </p>
                    </div>
                  </li>
                </template>
              </ul>
            </div>
            <ul>
              <li v-for="(diagnostic, index) in diagnostics" :key="index" :data-severity="diagnostic.severity" :class="{ 'has-action': diagnostic.location.kind === 'rq' }">
                <button type="button" :disabled="diagnostic.location.kind !== 'item'" @click="locate(diagnostic)">
                  <span class="tag">{{ severityLabel[diagnostic.severity] }}</span>
                  <span class="code mono">{{ diagnostic.code }}</span>
                  <span class="message"><strong v-if="diagnosticSubject(store.definition, diagnostic)" class="subject">{{ diagnosticSubject(store.definition, diagnostic) }}</strong>{{ diagnostic.message }}</span>
                </button>
                <!-- RES-03：研究问题还没有题目时，直接让 AI 针对它补题（AI-26）。 -->
                <button v-if="diagnostic.location.kind === 'rq'" type="button" class="act" @click="emit('suggest', diagnostic.location.id)">让 AI 补题</button>
              </li>
            </ul>
            <div v-if="store.report?.paths.length" class="paths">
              <p class="caption">路径（{{ store.report.paths.length }}{{ store.report.pathsTruncated ? '+' : '' }} 条）</p>
              <p v-for="path in store.report.paths.slice(0, 12)" :key="path.id" class="path">
                <span class="mono">{{ path.id }}</span>
                <span class="message">{{ path.label || '主路径' }}</span>
                <span class="mono">{{ path.itemCount }} 题 · {{ Math.ceil(path.seconds.min / 60) }}–{{ Math.ceil(path.seconds.max / 60) }} 分钟</span>
              </p>
            </div>
          </section>
        </div>
      </div>
    </Transition>
    <div class="line">
      <span>
        <span :class="store.counts.errors ? 'danger' : store.counts.warnings ? 'warning' : 'ok'">{{ store.checking ? '检查中' : summary }}</span>
        <span v-if="fastest" class="muted">约 {{ fastest.min }}–{{ fastest.max }} 分钟 · {{ fastest.count }} 条路径</span>
      </span>
      <span class="actions">
        <span v-if="!aiReady" class="muted">{{ aiReason }}</span>
        <button type="button" class="toggle" :disabled="!aiReady || reviewing" @click="runReview">{{ reviewing ? '检查中' : 'AI 检查写法' }}</button>
        <button type="button" class="toggle" :aria-expanded="open" @click="open = !open">{{ open ? '收起问题面板' : '打开问题面板' }}</button>
      </span>
    </div>
  </footer>
</template>

<style scoped>
/* 底栏比画布和两侧面板都高一层。 */
.bar {
  position: relative;
  z-index: var(--z-panel-top);
  flex: none;
  background: var(--surface);
  box-shadow: var(--elev-up);
  font-size: var(--text-label);
}

/* 展开和收起：用网格行高从 0fr 到 1fr 过渡，不需要知道内容的高度。 */
.fold {
  display: grid;
  grid-template-rows: 1fr;
}

.fold-inner {
  min-height: 0;
  overflow: hidden;
}

.fold-enter-active,
.fold-leave-active {
  transition:
    grid-template-rows var(--dur-slow) var(--ease-in-out),
    opacity var(--dur-slow) var(--ease-in-out);
}

.fold-enter-from,
.fold-leave-to {
  grid-template-rows: 0fr;
  opacity: 0;
}

.line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2) var(--space-4);
  min-height: 44px;
  padding: var(--space-2) var(--space-6);
}

.danger {
  color: var(--danger);
  font-weight: 600;
}

.warning {
  color: var(--warning);
  font-weight: 600;
}

.ok {
  color: var(--success);
  font-weight: 600;
}

.muted {
  margin-left: var(--space-3);
  color: var(--ink-muted);
}

.toggle {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-weight: 500;
  cursor: pointer;
  transition: color var(--dur-fast) var(--ease-out);
}

.toggle:hover:not(:disabled) {
  color: var(--primary);
  text-decoration: underline;
}

.toggle:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-4);
}

.actions .muted {
  margin-left: 0;
}

.review {
  grid-column: 1 / -1;
  padding-bottom: var(--space-3);
  border-bottom: 1px solid var(--line);
}

.review-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  margin-bottom: var(--space-1);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

li button.issue {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 2px var(--space-3);
}

.issue-title {
  font-weight: 500;
  overflow-wrap: anywhere;
}

.issue .tag {
  color: var(--warning);
}

.issue span:nth-child(n + 3) {
  grid-column: 1 / -1;
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

.panel {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
  gap: var(--space-6);
  max-height: 260px;
  padding: var(--space-3) var(--space-6);
  overflow-y: auto;
  border-bottom: 1px solid var(--line);
}

ul {
  padding: 0;
  margin: 0;
  list-style: none;
}

li button {
  display: flex;
  gap: var(--space-2);
  width: calc(100% + var(--space-4));
  padding: var(--space-1) var(--space-2);
  margin: 0 calc(var(--space-2) * -1);
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

li button:hover:not(:disabled) {
  background: var(--secondary);
}

/* 行内的小操作按钮：文字链接样式，不占满整行。 */
li button.act {
  flex: none;
  width: auto;
  padding: 0 var(--space-1);
  margin: 0;
  color: var(--primary-strong);
  font-weight: 500;
}

li button.act:hover:not(:disabled) {
  background: transparent;
  color: var(--primary);
  text-decoration: underline;
}

li button.act:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

li button.act--quiet {
  color: var(--ink-muted);
}

li.has-action {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
}

li.has-action > button:first-child {
  flex: 1;
  min-width: 0;
  width: auto;
  margin: 0;
}

li.has-action > button.act {
  padding-top: var(--space-1);
}

.rewrite {
  padding: var(--space-1) 0 var(--space-1) var(--space-3);
  margin: 2px 0 var(--space-2);
  border-left: 2px solid var(--clay);
}

.rewrite-label {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.rewrite-title {
  font-weight: 500;
  overflow-wrap: anywhere;
}

.rewrite-options {
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

.rewrite-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  margin-top: var(--space-1);
}

.rewrite-note {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

li button:disabled {
  color: inherit;
  cursor: default;
}

.tag {
  flex: none;
  font-weight: 600;
}

li[data-severity='error'] .tag {
  color: var(--danger);
}

li[data-severity='warning'] .tag {
  color: var(--warning);
}

li[data-severity='hint'] .tag {
  color: var(--ink-muted);
}

.code {
  flex: none;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.caption {
  margin-bottom: var(--space-1);
  font-weight: 500;
}

.path {
  display: flex;
  gap: var(--space-2);
  justify-content: space-between;
  font-size: var(--text-xs);
}

.message {
  flex: 1;
  min-width: 0;
}

.subject {
  margin-right: var(--space-2);
  font-weight: 500;
}

@media (max-width: 800px) {
  .panel {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
