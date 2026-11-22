import type { Block, Choice, FlowNode, Item, SurveyDefinition } from '@/protocol/survey'

/** 对问卷定义的纯函数操作，编辑器的所有修改都经过这里，便于测试和撤销。 */

export function createDefinition(title: string, kind: string): SurveyDefinition {
  return {
    protocolVersion: '1.0',
    meta: { title, kind, language: 'zh-CN' },
    settings: { displayMode: 'page', showProgress: true, anonymity: 'confidential' },
    blocks: [{ id: 'b_1', title: '第一页', items: [] }],
    flow: [
      { type: 'block', block: 'b_1' },
      { type: 'end', ending: 'end_done' },
    ],
    endings: [{ id: 'end_done', title: '感谢参与', body: '你的回答已提交。' }],
  }
}

/** 生成在这份问卷里不重复的编号。 */
export function nextId(prefix: string, taken: Iterable<string>): string {
  const used = new Set(taken)
  for (let n = 1; ; n++) {
    const id = `${prefix}${n}`
    if (!used.has(id)) return id
  }
}

export function allItems(definition: SurveyDefinition): Item[] {
  return definition.blocks.flatMap((block) => block.items)
}

export function nextCode(definition: SurveyDefinition): string {
  const taken = new Set<string>([
    ...allItems(definition).flatMap((item) => (item.code ? [item.code] : [])),
    ...(definition.variables ?? []).map((variable) => variable.name),
    ...(definition.hiddenFields ?? []).map((field) => field.name),
  ])
  return nextId('Q', taken)
}

export function findBlockOfItem(definition: SurveyDefinition, itemId: string): Block | undefined {
  return definition.blocks.find((block) => block.items.some((item) => item.id === itemId))
}

export function addItem(definition: SurveyDefinition, blockId: string, item: Omit<Item, 'id' | 'code'>, index?: number, answerable = true): Item {
  const block = definition.blocks.find((candidate) => candidate.id === blockId)
  if (!block) throw new Error(`题组不存在：${blockId}`)
  const created: Item = {
    ...item,
    id: nextId('i_', allItems(definition).map((existing) => existing.id)),
    ...(answerable ? { code: nextCode(definition) } : {}),
  }
  block.items.splice(index ?? block.items.length, 0, created)
  return created
}

/**
 * AI-26：把用户勾选的候选题追加到题组末尾，返回插入的题目。
 * 逐个分配新 id；变量名和已有题目、变量、隐藏字段或本批前面的题重复时换一个新的，否则保留。
 */
export function insertSuggested(definition: SurveyDefinition, blockId: string, items: Omit<Item, 'id'>[]): Item[] {
  const block = definition.blocks.find((candidate) => candidate.id === blockId)
  if (!block) throw new Error(`题组不存在：${blockId}`)
  const created: Item[] = []
  for (const source of items) {
    const copy = JSON.parse(JSON.stringify(source)) as Omit<Item, 'id'>
    const taken = new Set<string>([
      ...allItems(definition).flatMap((item) => (item.code ? [item.code] : [])),
      ...(definition.variables ?? []).map((variable) => variable.name),
      ...(definition.hiddenFields ?? []).map((field) => field.name),
    ])
    const item: Item = { ...copy, id: nextId('i_', allItems(definition).map((existing) => existing.id)) }
    // 候选题都是作答题，没有变量名时也补一个。
    if (!item.code || taken.has(item.code)) item.code = nextCode(definition)
    block.items.push(item)
    created.push(item)
  }
  return created
}

export interface Rewrite {
  title: string
  /** 完整的新选项文字，空数组表示不改选项。 */
  options: string[]
}

/**
 * AI-10：采纳写法检查给的改写。替换题干；有选项时按新列表的顺序重排选项：
 * 1. 文字没变的选项原样保留（值、“允许填写文字”“固定在末尾”等设置都跟着它）；
 * 2. 其余新文字按顺序对应剩下的原选项，算改名，保留原值，已有答卷仍对得上；
 * 3. 还多出来的是新增选项，给不冲突的新值；没对应上的原选项删掉。
 * 只按序号对应会出错：在“其他”前面插一项时，新选项会继承“其他”的值和填写框。
 * 来源改为 AI 草拟，原来参照框架的保留。找不到题目时返回 false。
 */
export function applyRewrite(definition: SurveyDefinition, itemId: string, rewrite: Rewrite, origin: Record<string, unknown> | null): boolean {
  const item = allItems(definition).find((candidate) => candidate.id === itemId)
  if (!item) return false
  item.title = rewrite.title
  const choices = item.props?.choices
  if (rewrite.options.length > 0 && Array.isArray(choices)) {
    item.props = { ...item.props, choices: rematchChoices(choices as Choice[], rewrite.options) }
  }
  if (origin) {
    const keep = item.origin?.type === 'framework'
    if (!keep) item.origin = { ...origin }
  }
  return true
}

function rematchChoices(original: Choice[], labels: string[]): Choice[] {
  const unused = [...original]
  const result: Array<Choice | null> = labels.map((label) => {
    const index = unused.findIndex((choice) => String(choice.label).trim() === label.trim())
    return index < 0 ? null : unused.splice(index, 1)[0]
  })
  const values = original.map((choice) => String(choice.value))
  const numeric = values.every((value) => /^\d+$/.test(value))
  let counter = numeric ? Math.max(0, ...values.map(Number)) : 0
  const taken = new Set(values)
  return result.map((matched, index) => {
    const label = labels[index]
    if (matched) return matched
    const renamed = unused.shift()
    if (renamed) return { ...renamed, label }
    let value: string
    if (numeric) {
      counter += 1
      value = String(counter)
    } else {
      value = nextId('o', taken)
    }
    taken.add(value)
    return { value, label }
  })
}

export function removeItem(definition: SurveyDefinition, itemId: string): void {
  const block = findBlockOfItem(definition, itemId)
  if (!block) return
  block.items = block.items.filter((item) => item.id !== itemId)
}

export function duplicateItem(definition: SurveyDefinition, itemId: string): Item | undefined {
  const block = findBlockOfItem(definition, itemId)
  const source = block?.items.find((item) => item.id === itemId)
  if (!block || !source) return undefined
  const copy: Item = JSON.parse(JSON.stringify(source))
  copy.id = nextId('i_', allItems(definition).map((existing) => existing.id))
  if (copy.code) copy.code = nextCode(definition)
  delete copy.jumps
  block.items.splice(block.items.indexOf(source) + 1, 0, copy)
  return copy
}

/** 把题目移到某个题组的 index 位置，index 是移除自身之后的位置。 */
export function moveItem(definition: SurveyDefinition, itemId: string, targetBlockId: string, index: number): void {
  const source = findBlockOfItem(definition, itemId)
  const target = definition.blocks.find((block) => block.id === targetBlockId)
  const item = source?.items.find((candidate) => candidate.id === itemId)
  if (!source || !target || !item) return
  source.items = source.items.filter((candidate) => candidate.id !== itemId)
  target.items.splice(Math.max(0, Math.min(index, target.items.length)), 0, item)
}

/** 新题组放在 afterBlockId 后面，同时接进流程；不指定时放在结束节点之前。 */
export function addBlock(definition: SurveyDefinition, title: string, afterBlockId?: string): Block {
  const block: Block = { id: nextId('b_', definition.blocks.map((existing) => existing.id)), title, items: [] }
  const position = afterBlockId ? definition.blocks.findIndex((existing) => existing.id === afterBlockId) + 1 : definition.blocks.length
  definition.blocks.splice(position, 0, block)
  const node: FlowNode = { type: 'block', block: block.id }
  if (!afterBlockId || !insertAfterBlock(definition.flow, afterBlockId, node)) {
    const endIndex = definition.flow.findIndex((candidate) => candidate.type === 'end')
    definition.flow.splice(endIndex < 0 ? definition.flow.length : endIndex, 0, node)
  }
  return block
}

function insertAfterBlock(flow: FlowNode[], blockId: string, node: FlowNode): boolean {
  for (let i = 0; i < flow.length; i++) {
    const current = flow[i]
    if (current.type === 'block' && current.block === blockId) {
      flow.splice(i + 1, 0, node)
      return true
    }
    for (const nested of childLists(current)) {
      if (insertAfterBlock(nested, blockId, node)) return true
    }
  }
  return false
}

function childLists(node: FlowNode): FlowNode[][] {
  if (node.type === 'branch') return node.else ? [node.then, node.else] : [node.then]
  if (node.type === 'randomizer') return node.arms.map((arm) => arm.flow)
  return []
}

export function removeBlock(definition: SurveyDefinition, blockId: string): void {
  definition.blocks = definition.blocks.filter((block) => block.id !== blockId)
  definition.flow = withoutBlock(definition.flow, blockId)
}

function withoutBlock(flow: FlowNode[], blockId: string): FlowNode[] {
  const result: FlowNode[] = []
  for (const node of flow) {
    if (node.type === 'block' && node.block === blockId) continue
    if (node.type === 'branch') {
      result.push({ ...node, then: withoutBlock(node.then, blockId), ...(node.else ? { else: withoutBlock(node.else, blockId) } : {}) })
    } else if (node.type === 'randomizer') {
      result.push({ ...node, arms: node.arms.map((arm) => ({ ...arm, flow: withoutBlock(arm.flow, blockId) })) })
    } else {
      result.push(node)
    }
  }
  return result
}

/** 题组的显示顺序：先按流程里出现的顺序，没放进流程的排在最后。 */
export function blocksInFlowOrder(definition: SurveyDefinition): Block[] {
  const seen: string[] = []
  const visit = (flow: FlowNode[]) => {
    for (const node of flow) {
      if (node.type === 'block') seen.push(node.block)
      childLists(node).forEach(visit)
    }
  }
  visit(definition.flow)
  const byId = new Map(definition.blocks.map((block) => [block.id, block]))
  const ordered = seen.flatMap((id) => (byId.has(id) ? [byId.get(id) as Block] : []))
  return [...ordered, ...definition.blocks.filter((block) => !seen.includes(block.id))]
}

/** 改变量名时同步改掉所有表达式里的引用（协议第三节的要求）。 */
export function renameCode(definition: SurveyDefinition, oldCode: string, newCode: string): void {
  const pattern = new RegExp(`\\{${escapeRegExp(oldCode)}(\\.[^}]*)?\\}`, 'g')
  const rewrite = (expression: string) => expression.replace(pattern, (_, path = '') => `{${newCode}${path}}`)
  for (const block of definition.blocks) {
    if (block.visibleIf) block.visibleIf = rewrite(block.visibleIf)
    for (const item of block.items) {
      if (item.code === oldCode) item.code = newCode
      for (const field of ['visibleIf', 'enableIf', 'requiredIf'] as const) {
        const value = item[field]
        if (value) item[field] = rewrite(value)
      }
      item.validations?.forEach((validation) => (validation.expr = rewrite(validation.expr)))
      item.jumps?.forEach((jump) => (jump.when = rewrite(jump.when)))
    }
  }
  definition.variables?.forEach((variable) => (variable.expr = rewrite(variable.expr)))
  const visit = (flow: FlowNode[]) => {
    for (const node of flow) {
      if (node.type === 'branch') node.when = rewrite(node.when)
      if (node.type === 'set') node.value = rewrite(node.value)
      childLists(node).forEach(visit)
    }
  }
  visit(definition.flow)
}

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
}
