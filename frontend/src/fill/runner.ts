// 对应功能：LOG-06 选项随机、LOG-09 选项级显示、LOG-12 动态必填和禁用、LOG-14 题目和题组随机
import { computed, ref, shallowRef, type ComputedRef, type Ref } from 'vue'
import { evaluate, isTrue } from '@/engine/evaluate'
import type { Compiled, Value } from '@/engine/types'
import { walk } from '@/engine/walk'
import { findQuestionType } from '@/questions/registry'
import type { Block, Choice, Item, SurveyDefinition } from '@/protocol/survey'

export interface PageItem {
  item: Item
  enabled: boolean
  required: boolean
  /** 选项随机和选项级显示之后，实际要显示的选项 value。 */
  visibleChoices: string[] | undefined
}

export interface FillPage {
  key: string
  block: Block
  items: PageItem[]
}

export interface Problem {
  itemId: string
  message: string
}

export interface FillRunner {
  answers: Ref<Record<string, Value>>
  pages: ComputedRef<FillPage[]>
  index: Ref<number>
  page: ComputedRef<FillPage | undefined>
  isLast: ComputedRef<boolean>
  ending: ComputedRef<string | null>
  /** 停在哪个还没分配的随机分组前（走到时才分配，LOG-15）。 */
  pending: ComputedRef<string | null>
  /** 正在请服务端分配。 */
  assigning: Ref<boolean>
  assignError: Ref<string>
  path: ComputedRef<string[]>
  progress: ComputedRef<{ percent: number; remaining: number; seconds: number }>
  problems: Ref<Problem[]>
  setAnswer(code: string, value: unknown): void
  /** 校验这一页并翻到下一页。下一页在还没分配的随机分组后面时，先请服务端分配，所以可能是异步的。 */
  next(): boolean | Promise<boolean>
  /** 请服务端分配当前停住的随机分组；没有停住时什么也不做。 */
  resolvePending(): Promise<boolean>
  previous(): void
  validateAll(): boolean
  /**
   * 提交被服务端拒绝时（FIL-04），把 details 里逐题的问题标到题目上并翻到第一道所在的页。
   * 返回标上的题数；不认识的题（比如路径之外的）不标，返回 0 时调用方给统一提示。
   */
  showServerProblems(details: unknown[]): number
}

/** 用种子打乱，同一份答卷每次看到的顺序相同。 */
export function seededShuffle<T>(values: T[], seed: string): T[] {
  let state = 2166136261
  for (let i = 0; i < seed.length; i++) {
    state = Math.imul(state ^ seed.charCodeAt(i), 16777619)
  }
  const result = [...values]
  for (let i = result.length - 1; i > 0; i--) {
    state = Math.imul(state ^ (state >>> 15), 2246822519) + 1
    const j = (state >>> 0) % (i + 1)
    ;[result[i], result[j]] = [result[j], result[i]]
  }
  return result
}

export function arrangeItems(block: Block, seed: string): Item[] {
  let items = block.shuffleItems ? seededShuffle(block.items, `${seed}:${block.id}`) : block.items
  if (block.pickItems !== undefined) {
    const picked = new Set(seededShuffle(block.items, `${seed}:${block.id}:pick`).slice(0, block.pickItems).map((item) => item.id))
    items = items.filter((item) => picked.has(item.id))
  }
  return items
}

function arrangeChoices(item: Item, seed: string): Choice[] {
  const choices = (item.props?.choices as Choice[] | undefined) ?? []
  if (!item.props?.shuffle) return choices
  const pinned = choices.filter((choice) => choice.pinned)
  return [...seededShuffle(choices.filter((choice) => !choice.pinned), `${seed}:${item.id}`), ...pinned]
}

const SECONDS_PER_ITEM = 12

/** 填写端的状态。显示、跳转和进度都由解释器按当前答案实时算出（FIL-02、FIL-13）。 */
export function createRunner(
  definition: SurveyDefinition,
  compiled: Compiled,
  options: {
    assignments: Record<string, Value>
    hidden: Record<string, Value>
    seed: string
    initialAnswers?: Record<string, Value>
    /**
     * 走到时才分配（LOG-15）：给了它，解释器走到没分配的随机分组就停下，翻页时调它请服务端分配。
     * 作者预览不给，随机分组按预览里选的组走。
     */
    resolveAssignment?: (answers: Record<string, Value>) => Promise<Record<string, Value>>
    /**
     * 配额（DST-10）：页上有 codes 里的题（或 everyPage）时，翻页前先问服务端。
     * run 返回 false 表示这次作答已经结束（名额已满），不再翻页，由调用方换成结束画面。
     */
    checkpoint?: { codes: string[]; everyPage: boolean; run: (answers: Record<string, Value>) => Promise<boolean> }
  },
): FillRunner {
  const answers = ref<Record<string, Value>>({ ...(options.initialAnswers ?? {}) })
  const assignments = shallowRef<Record<string, Value>>({ ...options.assignments })
  const assigning = ref(false)
  const assignError = ref('')
  const lazy = options.resolveAssignment !== undefined
  const index = ref(0)
  const problems = shallowRef<Problem[]>([])
  const itemsById = new Map(definition.blocks.flatMap((block) => block.items.map((item) => [item.id, item] as const)))
  const blocksById = new Map(definition.blocks.map((block) => [block.id, block]))
  const singleMode = definition.settings?.displayMode === 'single'
  let highestProgress = 0

  const result = computed(() =>
    walk(compiled, { answers: answers.value, hidden: options.hidden, assignments: assignments.value }, { stopAtUnassigned: lazy }),
  )

  const pages = computed<FillPage[]>(() => {
    const visible = new Map(result.value.items.map((entry) => [entry.id, entry]))
    const built: FillPage[] = []
    for (const blockId of result.value.path) {
      const block = blocksById.get(blockId)
      if (!block) continue
      const entries: PageItem[] = arrangeItems(block, options.seed).flatMap((item) => {
        const entry = visible.get(item.id)
        return entry ? [{ item, enabled: entry.enabled, required: entry.required, visibleChoices: choicesFor(item) }] : []
      })
      if (entries.length === 0) continue
      if (singleMode) {
        entries.forEach((entry) => built.push({ key: entry.item.id, block, items: [entry] }))
      } else {
        built.push({ key: block.id, block, items: entries })
      }
    }
    return built
  })

  function choicesFor(item: Item): string[] | undefined {
    if (!item.props?.choices) return undefined
    const conditions = compiled.items[item.id]?.choices
    return arrangeChoices(item, options.seed)
      .filter((choice) => !conditions?.[choice.value] || isTrue(evaluate(conditions[choice.value], result.value.values)))
      .map((choice) => choice.value)
  }

  const page = computed(() => pages.value[Math.min(index.value, Math.max(pages.value.length - 1, 0))])
  const pending = computed(() => result.value.pending ?? null)
  const isLast = computed(() => index.value >= pages.value.length - 1 && pending.value === null)
  const ending = computed(() => result.value.ending ?? null)
  const path = computed(() => result.value.path)

  /** 诚实进度：按当前路径算剩余题数，进度只增不减。 */
  const progress = computed(() => {
    const allEntries = pages.value.flatMap((candidate) => candidate.items).filter((entry) => findQuestionType(entry.item.type)?.answerable)
    const answered = allEntries.filter((entry) => isAnswered(entry.item)).length
    const total = allEntries.length
    highestProgress = Math.max(highestProgress, total === 0 ? 0 : Math.round((answered / total) * 100))
    const remaining = total - answered
    return { percent: highestProgress, remaining, seconds: remaining * SECONDS_PER_ITEM }
  })

  function isAnswered(item: Item): boolean {
    const definitionOfType = findQuestionType(item.type)
    if (!definitionOfType || !item.code) return false
    return definitionOfType.isAnswered(answers.value[item.code], item)
  }

  function setAnswer(code: string, value: unknown) {
    answers.value = { ...answers.value, [code]: value as Value }
    if (problems.value.length > 0) {
      problems.value = problems.value.filter((problem) => itemsById.get(problem.itemId)?.code !== code)
    }
  }

  /** 前端校验只用于提示，最终结果以服务端重放为准。 */
  function validatePage(target: FillPage): Problem[] {
    const found: Problem[] = []
    for (const entry of target.items) {
      if (!entry.required || !entry.enabled) continue
      if (!isAnswered(entry.item)) found.push({ itemId: entry.item.id, message: '这道题必须回答' })
    }
    for (const entry of target.items) {
      const validations = compiled.items[entry.item.id]?.validations
      if (!validations || !entry.item.code || !isAnswered(entry.item)) continue
      const failed = validations.find((validation) => !isTrue(evaluate(validation.expr, result.value.values)))
      if (failed) found.push({ itemId: entry.item.id, message: failed.message })
    }
    return found
  }

  function next(): boolean | Promise<boolean> {
    const current = page.value
    if (!current) return false
    const found = validatePage(current)
    problems.value = found
    if (found.length > 0) return false
    if (needsCheckpoint(current)) return runCheckpoint().then((go) => (go ? advance() : false))
    return advance()
  }

  function needsCheckpoint(target: FillPage): boolean {
    const checkpoint = options.checkpoint
    if (!checkpoint) return false
    return checkpoint.everyPage || target.items.some((entry) => entry.item.code !== undefined && checkpoint.codes.includes(entry.item.code))
  }

  /** 和分组共用“忙”的状态：问的时候翻页按钮不可点，出错时显示在同一个位置。 */
  async function runCheckpoint(): Promise<boolean> {
    if (assigning.value || !options.checkpoint) return false
    assigning.value = true
    assignError.value = ''
    try {
      return await options.checkpoint.run(answers.value)
    } catch (cause) {
      assignError.value = (cause as { message?: string }).message ?? '网络不稳定，请再点一次'
      return false
    } finally {
      assigning.value = false
    }
  }

  function advance(): boolean | Promise<boolean> {
    if (index.value >= pages.value.length - 1 && pending.value !== null) {
      // 这一页后面是还没分配的随机分组：分配好了再翻页。
      const before = pages.value.length
      return resolvePending().then((resolved) => {
        if (resolved && pages.value.length > before) index.value = before
        return resolved
      })
    }
    index.value = Math.min(index.value + 1, pages.value.length - 1)
    return true
  }

  async function resolvePending(): Promise<boolean> {
    if (pending.value === null || !options.resolveAssignment) return true
    if (assigning.value) return false
    assigning.value = true
    assignError.value = ''
    try {
      assignments.value = { ...assignments.value, ...(await options.resolveAssignment(answers.value)) }
      return true
    } catch (cause) {
      assignError.value = (cause as { message?: string }).message ?? '分组失败，请稍后再试'
      return false
    } finally {
      assigning.value = false
    }
  }

  function previous() {
    problems.value = []
    index.value = Math.max(index.value - 1, 0)
  }

  function validateAll(): boolean {
    const found = pages.value.flatMap(validatePage)
    problems.value = found
    if (found.length > 0) {
      const first = pages.value.findIndex((candidate) => candidate.items.some((entry) => entry.item.id === found[0].itemId))
      if (first >= 0) index.value = first
      return false
    }
    return true
  }

  function showServerProblems(details: unknown[]): number {
    const onPath = new Set(pages.value.flatMap((candidate) => candidate.items.map((entry) => entry.item.id)))
    const found: Problem[] = []
    for (const detail of details) {
      if (typeof detail !== 'object' || detail === null) continue
      const { itemId, message } = detail as { itemId?: unknown; message?: unknown }
      if (typeof itemId !== 'string' || !onPath.has(itemId) || found.some((problem) => problem.itemId === itemId)) continue
      found.push({ itemId, message: typeof message === 'string' && message ? message : '这道题的答案没有通过校验' })
    }
    if (found.length === 0) return 0
    problems.value = found
    const first = pages.value.findIndex((candidate) => candidate.items.some((entry) => entry.item.id === found[0].itemId))
    if (first >= 0) index.value = first
    return found.length
  }

  return {
    answers,
    pages,
    index,
    page,
    isLast,
    ending,
    pending,
    assigning,
    assignError,
    path,
    progress,
    problems,
    setAnswer,
    next,
    resolvePending,
    previous,
    validateAll,
    showServerProblems,
  }
}
