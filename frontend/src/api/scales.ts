import type { AnalysisScope } from './analysis'
import { http } from './http'

/** 量表库和量表分析的接口，量表结构见 protocol/scale.schema.json。 */

export interface LocalText {
  zh?: string
  en?: string
}

/** 有中文取中文，否则取英文。只选语言，不翻译。 */
export function localText(text: LocalText | null | undefined): string {
  return text?.zh ?? text?.en ?? ''
}

export type ScaleKind = 'instrument' | 'framework' | 'scenario'
export type ScaleUsage = 'embed' | 'reference_only' | 'excluded'

export interface ScaleSummary {
  slug: string
  version: string
  kind: ScaleKind
  name: string
  abbreviation: string | null
  usage: ScaleUsage
  demo: boolean
}

export interface ScaleOption {
  value: number
  label: LocalText
  score?: number
}

export interface ResponseScale {
  id: string
  options: ScaleOption[]
}

export interface ScaleDimension {
  id: string
  name: LocalText
  description?: LocalText
  guidance?: string
  reliability?: { alpha: number; sample?: string; source: string }
}

export interface ScaleItem {
  id: string
  text: LocalText
  dimension: string
  responseScale: string
  reverse?: boolean
}

export interface ScaleScore {
  id: string
  label: LocalText
  source: { dimension: string } | { items: string[] } | { allItems: true }
  aggregate: 'sum' | 'mean'
  missing: { policy: 'require_all' | 'min_answered'; minAnswered?: number }
  transform?: { type: 'none' } | { type: 'rescale'; to: [number, number] }
  decimals?: number
  norm?: { type: 'normal' | 'table'; population: string; source: string }
}

export interface ScaleDefinition {
  schemaVersion: '1.0'
  id: string
  version: string
  kind: ScaleKind
  demo?: boolean
  name: LocalText
  abbreviation?: string
  description?: LocalText
  citation: { original: string; translation?: string; url?: string }
  license: {
    category: string
    usage: ScaleUsage
    publicRepoAllowed: boolean
    terms?: string
    url?: string
    checkedAt: string
    /** 条款要求向填写者展示的署名，插入问卷时放在题组末尾。 */
    creditLine?: string
  }
  audience: { sensitivity: 'neutral' | 'clinical'; feedbackAllowed: boolean }
  transcription?: { status: 'verified' | 'pending' | 'not_applicable'; sourceDocument?: string; verifiedBy?: string; verifiedAt?: string }
  responseScales?: ResponseScale[]
  dimensions: ScaleDimension[]
  items?: ScaleItem[]
  scoring?: { scores: ScaleScore[] }
  sections?: Array<{ id: string; title: string; purpose?: string; dimensions?: string[] }>
  /** 题组指导语：原文里放在 items 这几题前面的说明，逐字取自原文。 */
  prompts?: Array<{ id: string; text: LocalText; items: string[] }>
}

export interface ScaleDetail {
  definition: ScaleDefinition
  textHashes: Record<string, string>
}

export interface ScaleScoreResult {
  id: string
  scoreId: string
  label: LocalText
  n: number
  mean: number | null
  sd: number | null
  rangeMin: number | null
  rangeMax: number | null
  midpoint: number | null
  literatureAlpha: number | null
}

export interface ScaleFinding {
  severity: string
  code: string
  dimension: string | null
  item: string | null
  value: number | null
  message: string
}

export interface ScaleAnalysis {
  id: string
  scaleId: string
  version: string
  name: LocalText
  abbreviation: string | null
  status: 'intact' | 'degraded'
  issues: string[]
  n: number
  scores: ScaleScoreResult[]
  postCheck: {
    completeResponses: number
    alphaByDimension: Record<string, number | null>
    findings: ScaleFinding[]
    comparableToLiterature: boolean
  }
}

export async function listScales() {
  return (await http.get<ScaleSummary[]>('/scales')).data
}

export async function getScale(slug: string) {
  return (await http.get<ScaleDetail>(`/scales/${encodeURIComponent(slug)}`)).data
}

export async function getScaleAnalysis(surveyId: number | string, scope: AnalysisScope = {}) {
  return (await http.get<ScaleAnalysis[]>(`/surveys/${surveyId}/analysis/scales`, { params: scope })).data
}
