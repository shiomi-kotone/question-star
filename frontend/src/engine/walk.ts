// 控制流图解释器，和后端 com.wenqu.core.runtime.SurveyWalker 逐函数对应（CHK-09）。
// 只读取走到的、可见的题的答案，所以被隐藏的题即使带着旧答案也不会影响后面的逻辑。
// 随机分组走到时才分配（LOG-15）：填写端用 stopAtUnassigned，走到没有分配结果的 assign 随机分组就停下，
// 由服务端分配后再走；作者预览和一致性用例不停下，没有分配结果时按第一组走。
import { evaluate, isMap, isTrue, own } from './evaluate'
import type {
  ArmEndNode,
  BlockNode,
  Compiled,
  CompiledSymbol,
  Expr,
  ItemNode,
  RandomizerArm,
  RandomizerNode,
  Scope,
  Value,
  ValueMap,
  VisibleItem,
  WalkInput,
  WalkResult,
} from './types'

const STEP_LIMIT = 100_000

export interface WalkOptions {
  /** 走到还没有分配结果的 assign 随机分组时停下，而不是按第一组走。 */
  stopAtUnassigned?: boolean
}

export function walk(compiled: Compiled, input: WalkInput, options: WalkOptions = {}): WalkResult {
  return new Run(compiled, input, options.stopAtUnassigned === true).execute()
}

interface Frame {
  order: string[]
  arms: Map<string, RandomizerArm>
  exit: string | null
  index: number
}

class Run {
  private readonly compiled: Compiled
  private readonly input: WalkInput
  private readonly stopAtUnassigned: boolean
  // 没有原型的对象，变量名是 __proto__ 时也能正常写入。
  private readonly scope: Scope = Object.create(null) as Scope
  private readonly computed: Scope = Object.create(null) as Scope
  private readonly path: string[] = []
  private readonly visible: VisibleItem[] = []
  private readonly frames: Frame[] = []
  private ending: string | null = null
  private pending: string | null = null

  constructor(compiled: Compiled, input: WalkInput, stopAtUnassigned: boolean) {
    this.compiled = compiled
    this.input = input
    this.stopAtUnassigned = stopAtUnassigned
  }

  execute(): WalkResult {
    for (const [name, symbol] of Object.entries(this.compiled.symbols)) {
      if (symbol.kind === 'hidden') {
        this.scope[name] = own(this.input.hidden, name) ?? symbol.default ?? null
      }
    }
    this.updateVariables()
    let current: string | null = this.compiled.entry
    let steps = 0
    while (current != null && steps++ < STEP_LIMIT) {
      current = this.step(current)
    }
    return { path: this.path, items: this.visible, ending: this.ending, pending: this.pending, values: this.scope, computed: this.computed }
  }

  private step(id: string): string | null {
    const node = this.compiled.nodes[id]
    switch (node.kind) {
      case 'block':
        return this.block(node)
      case 'item':
        return this.item(node)
      case 'branch':
        return isTrue(evaluate(node.when, this.scope)) ? node.then : node.else
      case 'randomizer':
        return this.randomizer(node)
      case 'arm_end':
        return this.armEnd(node)
      case 'set':
        this.setValue(node.name, evaluate(node.value, this.scope))
        return node.next
      case 'end':
        this.ending = node.ending
        return null
      default:
        throw new Error(`未知节点：${(node as { kind: string }).kind}`)
    }
  }

  private block(node: BlockNode): string | null {
    const condition = this.compiled.blocks[node.block].visibleIf
    if (condition != null && !isTrue(evaluate(condition, this.scope))) {
      return node.skip
    }
    this.enterBlock(node.block)
    return node.next
  }

  private enterBlock(id: string): void {
    if (this.path.length === 0 || this.path[this.path.length - 1] !== id) {
      this.path.push(id)
    }
  }

  private item(node: ItemNode): string | null {
    const id = node.item
    const info = this.compiled.items[id]
    this.enterBlock(info.block)
    if (!this.holds(info.visibleIf, true)) {
      return node.next
    }
    const enabled = this.holds(info.enableIf, true)
    const required = enabled && (info.required === true || this.holds(info.requiredIf, false))
    this.visible.push({ id, enabled, required })
    if (enabled && info.answerable === true) {
      const code = info.code as string
      const value = normalize(own(this.input.answers, code), own(this.compiled.symbols, code))
      if (value !== null) {
        this.scope[code] = value
        this.updateVariables()
      }
    }
    if (node.jumps != null) {
      for (const jump of node.jumps) {
        if (isTrue(evaluate(jump.when, this.scope))) {
          return jump.to
        }
      }
    }
    return node.next
  }

  private holds(condition: Expr | undefined, whenMissing: boolean): boolean {
    return condition == null ? whenMissing : isTrue(evaluate(condition, this.scope))
  }

  private randomizer(node: RandomizerNode): string | null {
    const arms = new Map<string, RandomizerArm>()
    for (const arm of node.arms) {
      arms.set(arm.value, arm)
    }
    const assignment = own(this.input.assignments, node.id)
    if (node.mode === 'assign') {
      const assigned = typeof assignment === 'string' && arms.has(assignment)
      if (this.stopAtUnassigned && !assigned) {
        this.pending = node.id
        return null
      }
      const chosen = assigned ? assignment : [...arms.keys()][0]
      if (node.saveAs != null) {
        this.setValue(node.saveAs, chosen)
      }
      return (arms.get(chosen) as RandomizerArm).to
    }
    const order = validOrder(assignment, arms) ? assignment : [...arms.keys()]
    if (node.saveAs != null) {
      this.setValue(node.saveAs, order.join(','))
    }
    this.frames.push({ order, arms, exit: node.next, index: 0 })
    return (arms.get(order[0]) as RandomizerArm).to
  }

  private armEnd(node: ArmEndNode): string | null {
    if (this.frames.length === 0) {
      return node.next
    }
    const frame = this.frames[this.frames.length - 1]
    frame.index++
    if (frame.index < frame.order.length) {
      return (frame.arms.get(frame.order[frame.index]) as RandomizerArm).to
    }
    this.frames.pop()
    return frame.exit
  }

  private setValue(name: string, value: Value): void {
    this.scope[name] = value
    this.computed[name] = value
    this.updateVariables()
  }

  private updateVariables(): void {
    for (const variable of this.compiled.variables) {
      const value = evaluate(variable.expr, this.scope)
      this.scope[variable.name] = value
      this.computed[variable.name] = value
    }
  }
}

/** 分配的顺序必须正好是各分组的一个排列，否则按规格用列出的顺序。 */
function validOrder(assignment: Value, arms: Map<string, RandomizerArm>): assignment is string[] {
  return (
    Array.isArray(assignment) &&
    assignment.length === arms.size &&
    new Set(assignment).size === arms.size &&
    assignment.every((value) => typeof value === 'string' && arms.has(value))
  )
}

/** 把原始答案转成表达式里的值：取出 {value, text} 的值，换算分值，空答案记为 null。 */
export function normalize(raw: Value | undefined, symbol: CompiledSymbol | null | undefined): Value {
  if (raw == null || symbol == null) {
    return null
  }
  const scores = symbol.scores
  switch (symbol.shape) {
    case 'list':
      if (!Array.isArray(raw) || raw.length === 0) {
        return null
      }
      return raw.map((element) => unwrap(element))
    case 'map': {
      if (!isMap(raw) || Object.keys(raw).length === 0) {
        return null
      }
      const values = Object.create(null) as ValueMap
      for (const [row, cell] of Object.entries(raw)) {
        values[row] = score(unwrap(cell), scores)
      }
      return values
    }
    default: {
      const value = score(unwrap(raw), scores)
      return value === '' ? null : value
    }
  }
}

/**
 * 答案是对象时取出参与表达式的那个值：带“其他”填写框的选项是 {value, text}，取 value；
 * AI 访谈题是 {text, turns}，取 text。后端 SurveyWalker.unwrap 同一规则。
 */
function unwrap(value: Value): Value {
  if (!isMap(value)) return value
  if (Object.hasOwn(value, 'value')) return value.value ?? null
  return typeof value.text === 'string' ? value.text : value
}

function score(value: Value, scores: Record<string, number> | undefined): Value {
  if (value === null || scores == null) {
    return value
  }
  // 列表和矩阵不是合法的选项值，查不到分值。
  return typeof value === 'object' ? null : own(scores, String(value))
}
