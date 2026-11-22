// 问卷编译产物的类型，结构由后端 CompiledWriter 决定，规格见 docs/功能细化.md 第一节。

/** 求值结果和答案都是 JSON 值：空值、真假值、数字、文本、列表、矩阵。 */
export type Value = null | boolean | number | string | Value[] | ValueMap

export interface ValueMap {
  [key: string]: Value
}

export type Scope = Record<string, Value>

// 语法树

export interface LitExpr {
  lit: string | number | boolean | null
}

export interface VarExpr {
  var: string
  path?: string
}

export interface ListExpr {
  list: Expr[]
}

export interface OpExpr {
  op: string
  args: Expr[]
}

export type Expr = LitExpr | VarExpr | ListExpr | OpExpr

// 控制流图节点

export interface BlockNode {
  kind: 'block'
  block: string
  next: string | null
  skip: string | null
}

export interface Jump {
  when: Expr
  to: string
}

export interface ItemNode {
  kind: 'item'
  item: string
  next: string | null
  jumps?: Jump[]
}

export interface BranchNode {
  kind: 'branch'
  id: string
  when: Expr
  then: string | null
  else: string | null
}

export interface RandomizerArm {
  value: string
  label: string
  weight?: number
  to: string
  end?: string
}

export interface RandomizerNode {
  kind: 'randomizer'
  id: string
  mode: 'assign' | 'shuffle'
  balance: string
  saveAs?: string
  arms: RandomizerArm[]
  next: string | null
}

export interface ArmEndNode {
  kind: 'arm_end'
  next: string | null
}

export interface SetNode {
  kind: 'set'
  name: string
  value: Expr
  next: string | null
}

export interface EndNode {
  kind: 'end'
  ending: string
}

export type CfgNode = BlockNode | ItemNode | BranchNode | RandomizerNode | ArmEndNode | SetNode | EndNode

// 编译产物

export interface CompiledSymbol {
  kind: 'question' | 'hidden' | 'variable' | 'set'
  shape: 'scalar' | 'list' | 'map'
  item?: string
  scores?: Record<string, number>
  default?: Value
}

export interface CompiledVariable {
  name: string
  expr: Expr
}

export interface CompiledValidation {
  expr: Expr
  message: string
}

export interface CompiledItem {
  code?: string
  block: string
  answerable: boolean
  required: boolean
  visibleIf?: Expr
  enableIf?: Expr
  requiredIf?: Expr
  validations?: CompiledValidation[]
  choices?: Record<string, Expr>
}

export interface CompiledBlock {
  visibleIf?: Expr
}

export interface Compiled {
  engine: number
  entry: string
  nodes: Record<string, CfgNode>
  symbols: Record<string, CompiledSymbol>
  variables: CompiledVariable[]
  items: Record<string, CompiledItem>
  blocks: Record<string, CompiledBlock>
}

// 走查

export interface WalkInput {
  answers: Record<string, Value>
  hidden: Record<string, Value>
  /** assign 模式的值是分组 value，shuffle 模式的值是分组 value 的列表。 */
  assignments: Record<string, Value>
}

export interface VisibleItem {
  id: string
  enabled: boolean
  required: boolean
}

export interface WalkResult {
  path: string[]
  items: VisibleItem[]
  ending: string | null
  /** 停在哪个还没分配的 assign 随机分组前（stopAtUnassigned），没停下时为 null。 */
  pending: string | null
  values: Scope
  computed: Scope
}
