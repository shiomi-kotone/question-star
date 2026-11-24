// 对应功能：EXT-01 问卷协议
/** 问卷协议的 TypeScript 形式，字段含义见 protocol/survey.schema.json。 */

export interface Choice {
  value: string
  label: string
  score?: number
  exclusive?: boolean
  allowText?: boolean
  pinned?: boolean
  visibleIf?: string
}

export type TargetKind = 'item' | 'block' | 'ending'

export interface Target {
  kind: TargetKind
  id: string
}

export interface Jump {
  when: string
  to: Target
}

export interface Validation {
  expr: string
  message: string
}

export interface Item {
  id: string
  code?: string
  type: string
  title: string
  description?: string
  required?: boolean
  visibleIf?: string
  enableIf?: string
  requiredIf?: string
  validations?: Validation[]
  jumps?: Jump[]
  props?: Record<string, unknown>
  tags?: string[]
  rq?: string[]
  whyAsked?: string
  origin?: Record<string, unknown>
  classification?: Classification
}

export interface Classification {
  framework: string
  dimension?: string
  direction?: 'positive' | 'reverse'
  status: 'suggested' | 'confirmed' | 'unclassified'
  confidence?: number
  reason?: string
  model?: string
}

export interface Block {
  id: string
  title?: string
  visibleIf?: string
  shuffleItems?: boolean
  pickItems?: number
  items: Item[]
}

export interface Ending {
  id: string
  title: string
  body?: string
  redirectUrl?: string
}

export interface Arm {
  value: string
  label: string
  weight?: number
  flow: FlowNode[]
}

export type FlowNode =
  | { type: 'block'; block: string }
  | { type: 'branch'; id: string; when: string; then: FlowNode[]; else?: FlowNode[] }
  | {
      type: 'randomizer'
      id: string
      mode: 'assign' | 'shuffle'
      saveAs?: string
      balance?: 'even' | 'weighted' | 'random'
      arms: Arm[]
    }
  | { type: 'set'; id: string; name: string; value: string }
  | { type: 'end'; ending: string }

export interface Variable {
  name: string
  type: 'number' | 'string' | 'boolean'
  expr: string
  label?: string
}

export interface HiddenField {
  name: string
  source: 'url' | 'invite' | 'distribution'
  default?: string | number | boolean | null
}

/** 研究问题下预先计划、可以自动执行的分析（RES-06）。 */
export type PlannedAnalysis =
  | { type: 'crosstab'; row: string; column: string }
  | { type: 'compare'; group: string; outcome: string }
  | { type: 'correlation'; variables: string[]; method?: 'auto' | 'pearson' | 'spearman' }

export interface ResearchQuestion {
  id: string
  text: string
  analysisPlan?: string
  analyses?: PlannedAnalysis[]
}

export interface SurveySettings {
  displayMode?: 'page' | 'single'
  showProgress?: boolean
  showQuestionNumber?: boolean
  allowBack?: boolean
  /** 提交前做人机验证（SEC-02），填写端在后台算工作量证明。 */
  humanCheck?: boolean
  timeLimitSeconds?: number
  themeId?: string
  aiEnabled?: boolean
  anonymity?: 'anonymous' | 'confidential' | 'identified'
  receipt?: { enabled?: boolean; allowWithdraw?: boolean; withdrawDays?: number }
  echo?: { enabled: boolean; minResponses?: number; items?: string[] }
  /** 结果页（PKG-06）：只在打开了结果反馈能力的场景包（测评）里生效。 */
  result?: { variables?: string[]; scales?: boolean }
}

export interface SurveyDefinition {
  protocolVersion: '1.0'
  meta: { title: string; description?: string; kind: string; language: string }
  settings?: SurveySettings
  hiddenFields?: HiddenField[]
  variables?: Variable[]
  researchQuestions?: ResearchQuestion[]
  blocks: Block[]
  flow: FlowNode[]
  endings: Ending[]
  extensions?: Record<string, unknown>
}

export type Severity = 'error' | 'warning' | 'hint'

export interface DiagnosticLocation {
  kind: 'survey' | 'item' | 'block' | 'ending' | 'variable' | 'flow' | 'rq'
  id: string
  field?: string
  offset?: number
  length?: number
}

export interface Diagnostic {
  code: string
  severity: Severity
  message: string
  location: DiagnosticLocation
}

export interface PathSummary {
  id: string
  label: string
  itemCount: number
  seconds: { min: number; max: number }
  nodes: string[]
}

export interface CheckReport {
  canPublish: boolean
  diagnostics: Diagnostic[]
  paths: PathSummary[]
  pathsTruncated: boolean
  scales: ScaleUse[]
  /** 数值计算变量由表达式推出的取值范围（全部作答时），旧的报告没有。 */
  ranges?: VariableRange[]
}

export interface VariableRange {
  name: string
  label: string
  min: number
  max: number
}

/** 问卷里使用的量表，降级时 issues 写明原因（SCL-05）。 */
export interface ScaleUse {
  scaleId: string
  version: string
  name: string
  status: 'intact' | 'degraded'
  issues: string[]
}
