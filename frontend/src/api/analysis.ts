import type { Value } from '@/engine/types'
import type { CodableItem } from './coding'
import type { PlannedAnalysis, SurveyDefinition } from '@/protocol/survey'
import { http } from './http'
import type { Page } from './surveys'

/**
 * 回收概况（MGT-09）。分类和水流图相同：started = submitted + flagged + declined + screened + dropped + active，
 * 无效和撤回不算开始。completionRate 是百分数。
 */
export interface SurveyOverview {
  started: number
  submitted: number
  flagged: number
  declined: number
  /** 因配额已满结束（DST-10）。 */
  screened: number
  dropped: number
  active: number
  invalid: number
  withdrawn: number
  completionRate: number | null
  medianDurationMs: number | null
  activeWindowMinutes: number
}

export interface ResponseFlag {
  code: string
  message: string
}

/** 答卷质量等级（SEC-07）：signals 是独立信号的种数，reasons 是每条信号的说明。 */
export interface ResponseQuality {
  level: 'ok' | 'doubtful' | 'poor'
  signals: number
  reasons: string[]
}

export interface ResponseSummary {
  id: number
  state: string
  submittedAt: string | null
  startedAt: string | null
  durationMs: number | null
  versionNumber: number | null
  flags: ResponseFlag[]
  quality: ResponseQuality
  answers: Record<string, Value>
}

export interface ResponseDetail extends ResponseSummary {
  path: string[]
  computed: Record<string, Value>
  hiddenFields: Record<string, Value>
  ending: string | null
  assignments: Record<string, Value>
  /** 答卷绑定的那一版问卷，不是当前草稿（MGT-06）。 */
  definition: SurveyDefinition
}

export interface OptionStat {
  value: string
  label: string
  count: number
  percent: number | null
}

export interface NumericStat {
  n: number
  mean: number | null
  sd: number | null
  median: number | null
  min: number | null
  max: number | null
}

export interface NpsStat {
  promoters: number
  passives: number
  detractors: number
  score: number | null
}

export interface MatrixRowStat {
  id: string
  value: string
  label: string
  answered: number
  options: OptionStat[]
  numeric?: NumericStat
}

export interface SummaryResult {
  id: string
  itemId: string
  code: string
  type: string
  title: string
  total: number
  answered: number
  skipped: number
  options?: OptionStat[]
  numeric?: NumericStat
  nps?: NpsStat
  rows?: MatrixRowStat[]
  /** QT-16 多项填空：每一空填了的份数。 */
  blanks?: Array<{ value: string; label: string; filled: number }>
  /** QT-18 排序：按平均名次从前到后，positions[i] 是排第 i+1 名的份数。 */
  ranking?: RankingStat[]
}

export interface RankingStat {
  value: string
  label: string
  ranked: number
  meanRank: number | null
  first: number
  firstPercent: number | null
  positions: number[]
}

export interface AnalysisSummary {
  n: number
  versionId: number | null
  versionNumber: number | null
  results: SummaryResult[]
  /** 这次统计包含和没包含的版本（MGT-10），第一个是目标版本。 */
  versions?: ScopeVersion[]
}

/** level 是相对目标版本的最高改动级别；breaking 是没合并的原因，attention 是合并后要注意的改动（各最多三条）。 */
export interface ScopeVersion {
  number: number
  target: boolean
  included: boolean
  level: 'safe' | 'attention' | 'breaking' | null
  /** 合并的版本是这次统计里的答卷数，没合并的是它收到的答卷数。 */
  responses: number
  breaking: string[]
  attention: string[]
}

export interface CrosstabHeader {
  value: string
  label: string
}

export interface CrosstabCell {
  row: string
  column: string
  count: number
  rowPercent: number | null
  /** 调整后标准化残差（ANA-19），全零的行列或不能检验时为 null。 */
  adjustedResidual?: number | null
}

export interface CrosstabResult {
  id: string
  rowCode: string
  columnCode: string
  n: number
  rows: CrosstabHeader[]
  columns: CrosstabHeader[]
  cells: CrosstabCell[]
  chiSquare: number | null
  df: number | null
  pValue: number | null
  significant: boolean | null
  lowExpected: boolean
  cramersV?: number | null
}

/** 组间比较（ANA-06、ANA-08）可选的分组变量。random 是随机分组，可以作因果解释。 */
export interface CompareGroupVariable {
  code: string
  label: string
  kind: 'random' | 'item' | 'hidden'
}

/** 组间比较可选的数值结果。id 是 compare 请求里的 outcome。 */
export interface CompareOutcomeVariable {
  /** 题目变量名；矩阵行是“变量名.行值”；量表分数是“scale:量表编号:分数编号”。 */
  id: string
  label: string
  kind: 'item' | 'matrix_row' | 'variable' | 'scale'
}

export interface CompareVariables {
  groups: CompareGroupVariable[]
  outcomes: CompareOutcomeVariable[]
}

export interface CompareGroup {
  value: string
  label: string
  n: number
  mean: number | null
  sd: number | null
  /** 均值的 95% 置信区间，n < 2 时为 null。 */
  ciLow: number | null
  ciHigh: number | null
  /** n < 2 的组不参与检验。 */
  tested: boolean
}

/** 均值最高的组减均值最低的组，difference ≥ 0，区间是 Welch 法的 95% 置信区间。 */
export interface CompareContrast {
  from: string
  to: string
  fromLabel: string
  toLabel: string
  difference: number
  ciLow: number | null
  ciHigh: number | null
}

/** 三组及以上时的两两比较：Welch t 检验，p 值经 Holm 校正。difference 是 to 减 from。 */
export interface ComparePair {
  from: string
  to: string
  fromLabel: string
  toLabel: string
  difference: number
  t: number | null
  df: number | null
  pAdjusted: number | null
  significant: boolean
}

export type CompareMethod = 'welch_t' | 'welch_anova' | 'anova'

export interface CompareEffect {
  /** 两组是 Cohen's d（合并标准差），三组及以上是 η²。 */
  kind: 'd' | 'eta_squared'
  value: number
  magnitude: 'negligible' | 'small' | 'medium' | 'large'
}

export interface CompareResult {
  /** compare:分组变量:结果编号 */
  id: string
  type: 'compare'
  groupCode: string
  groupLabel: string
  outcome: string
  outcomeLabel: string
  /** 分组变量是随机分组（mode 为 assign）。 */
  randomized: boolean
  /** 当前范围内的答卷数。 */
  total: number
  /** 参与检验的答卷数：有分组、有结果、所在组 n ≥ 2。 */
  n: number
  groups: CompareGroup[]
  /** 参与检验的组少于 2 个时为 null。 */
  method: CompareMethod | null
  /** t 检验是 t（按 contrast 的方向，≥ 0），方差分析是 F。 */
  statistic: number | null
  /** t 检验的自由度（Welch，保留两位小数）。 */
  df: number | null
  /** 方差分析的分子、分母自由度。 */
  df1: number | null
  df2: number | null
  pValue: number | null
  significant: boolean
  effect: CompareEffect | null
  contrast: CompareContrast | null
  posthoc: ComparePair[]
  /** 有组 2 ≤ n < 10。 */
  lowN: boolean
  /** 中文说明：哪些组太小、有多少答卷没参与、为什么换了检验方法。 */
  notes: string[]
}

/** 结论体检（ANA-19）的判定。 */
export type RobustnessVerdict = 'stable' | 'shifted' | 'changed' | 'weakened' | 'reversed' | 'emerged' | 'insufficient' | 'not_applicable'

export interface RobustnessScenario {
  /** exclude_flagged、exclude_speeding 或 channel:<值>。 */
  id: string
  label: string
  n: number
  excluded: number
  status: 'ok' | 'not_applicable'
  note: string | null
}

export interface RobustnessResult {
  scenario: string
  n: number
  verdict: RobustnessVerdict
  // 数值结果
  mean?: number | null
  d?: number | null
  // 选项结果：变化最大的选项和变化量（百分点）
  top?: string[]
  option?: string | null
  delta?: number | null
  // 交叉表：residual 是基线主要差异格在这个条件下的残差
  pValue?: number | null
  significant?: boolean | null
  cramersV?: number | null
  residual?: number | null
  lowExpected?: boolean
  // 组间比较：difference 是基线 contrast 两组（to 减 from）在这个条件下的均值差，effect 是效应量的值
  difference?: number | null
  effect?: number | null
  // 相关（ANA-13）：这一对在这个条件下的 r 和 Holm 校正后的 p
  r?: number | null
  pAdjusted?: number | null
}

export interface RobustnessCell {
  row: string
  column: string
  rowLabel: string
  columnLabel: string
  count: number
  residual: number | null
}

export interface RobustnessBaseline {
  n: number
  mean?: number | null
  sd?: number | null
  top?: string[]
  options?: Array<{ value: string; label: string; percent: number | null }>
  pValue?: number | null
  significant?: boolean | null
  cramersV?: number | null
  lowExpected?: boolean
  cell?: RobustnessCell | null
  // 组间比较；相关时 method 是 pearson 或 spearman
  method?: CompareMethod | CorrelationResult['method'] | null
  effect?: CompareEffect | null
  contrast?: CompareContrast | null
  // 相关
  r?: number | null
  pAdjusted?: number | null
}

export interface RobustnessFinding {
  id: string
  kind: 'numeric' | 'options' | 'crosstab' | 'compare' | 'correlation'
  title: string
  baseline: RobustnessBaseline
  results: RobustnessResult[]
  overall: RobustnessVerdict
}

export interface RobustnessReport {
  versionId: number
  versionNumber: number
  channel: string | null
  baseline: { n: number }
  scenarios: RobustnessScenario[]
  findings: RobustnessFinding[]
  /** 背景题（带 background 标签）的结果：描述样本构成，不计入 summary。 */
  composition: RobustnessFinding[]
  summary: { total: number; stable: number; sensitive: number; insufficient: number }
  notes: string[]
}

export interface RobustnessRequest {
  versionId?: number
  filter?: string
  crosstabs: Array<{ row: string; column: string }>
  /** 组间比较，最多 10 个。 */
  comparisons?: CompareRequest[]
  /** 相关分析区算过的那组变量（ANA-13），每一对单独体检。 */
  correlation?: CorrelationRequest | null
  /** 不传是不分渠道，distribution 是投放链接，其他值是隐藏字段名。 */
  channel?: string | null
}

export interface CompareRequest {
  group: string
  outcome: string
}

export interface RobustnessChannel {
  value: string
  label: string
}

export interface AnalysisScope {
  versionId?: number
  filter?: string
  excludeFlagged?: boolean
}

export async function getOverview(surveyId: number | string) {
  return (await http.get<SurveyOverview>(`/surveys/${surveyId}/overview`)).data
}

export async function listResponses(
  surveyId: number | string,
  params: { state?: string; page?: number; pageSize?: number; filter?: string } = {},
) {
  return (await http.get<Page<ResponseSummary>>(`/surveys/${surveyId}/responses`, { params })).data
}

export async function getResponse(responseId: number | string) {
  return (await http.get<ResponseDetail>(`/responses/${responseId}`)).data
}

export async function invalidateResponse(responseId: number | string) {
  await http.post(`/responses/${responseId}/invalidate`)
}

/** 答卷批量操作（RSP-06）：changed 是真的改了的份数，skipped 是状态不能这样改的份数。 */
export async function batchResponses(surveyId: number | string, action: 'invalidate' | 'restore', ids: number[]) {
  return (await http.post<{ changed: number; skipped: number }>(`/surveys/${surveyId}/responses/batch`, { action, ids })).data
}

export async function restoreResponse(responseId: number | string) {
  await http.post(`/responses/${responseId}/restore`)
}

export async function getSummary(surveyId: number | string, scope: AnalysisScope = {}) {
  return (await http.get<AnalysisSummary>(`/surveys/${surveyId}/analysis/summary`, { params: scope })).data
}

export async function checkRobustness(surveyId: number | string, body: RobustnessRequest) {
  return (await http.post<RobustnessReport>(`/surveys/${surveyId}/analysis/robustness`, body)).data
}

export async function getRobustnessChannels(surveyId: number | string, versionId?: number) {
  return (await http.get<RobustnessChannel[]>(`/surveys/${surveyId}/analysis/robustness/channels`, { params: { versionId } })).data
}

export async function getCrosstab(surveyId: number | string, body: { row: string; column: string } & AnalysisScope) {
  return (await http.post<CrosstabResult>(`/surveys/${surveyId}/analysis/crosstab`, body)).data
}

/** 组间比较可选的分组变量和数值结果，缺省为当前发布版本。 */
export async function getCompareVariables(surveyId: number | string, versionId?: number) {
  return (await http.get<CompareVariables>(`/surveys/${surveyId}/analysis/compare/variables`, { params: { versionId } })).data
}

/** 组间比较（ANA-06、ANA-08）：两组 Welch t 检验，三组及以上 Welch 方差分析。 */
export async function compareGroups(surveyId: number | string, body: CompareRequest & AnalysisScope) {
  return (await http.post<CompareResult>(`/surveys/${surveyId}/analysis/compare`, body)).data
}

/** 相关分析（ANA-13）。method：auto 时有等级题用斯皮尔曼，否则皮尔逊。 */
export interface CorrelationRequest {
  variables: string[]
  method?: 'auto' | 'pearson' | 'spearman'
}

export interface CorrelationPair {
  /** correlation:甲~乙，解读证据和结论体检用同一个编号。 */
  id: string
  a: string
  b: string
  n: number
  /** 算不出时为 null，原因在 note。 */
  r: number | null
  strength?: 'negligible' | 'weak' | 'moderate' | 'strong'
  /** 少于 10 份时没有 p。 */
  p?: number | null
  /** Holm 校正后的 p；包含关系的对没有。 */
  pAdjusted?: number
  ciLow?: number
  ciHigh?: number
  /** 包含关系：两者由同一批题算出。 */
  partWhole: string | null
  note?: string
}

export interface CorrelationResult {
  id: string
  method: 'pearson' | 'spearman'
  n: number
  variables: Array<{ code: string; label: string; kind: string; n: number }>
  pairs: CorrelationPair[]
  notes: string[]
}

/** 研究报告（RES-04）里的一道题。origin 是 scale、scale_degraded、framework、ai_untouched、ai_edited、self 之一。 */
export interface ReportEntry {
  code: string
  title: string
  type: string
  resultId: string | null
  origin: string
  originLabel: string
  whyAsked: string | null
}

export interface ReportChapter {
  id: string
  text: string
  analysisPlan: string | null
  items: ReportEntry[]
}

export interface ResearchReport {
  title: string
  kind: string
  n: number
  versionNumber: number
  versions: number[]
  filter: string | null
  excludeFlagged: boolean
  generatedAt: string
  chapters: ReportChapter[]
  background: ReportEntry[]
  unlinked: ReportEntry[]
  empty: ReportChapter[]
  provenance: Record<string, number>
  scales: Array<{ scaleId: string; version: string; name: string | null; status: string }>
  results: Record<string, SummaryResult>
  robustness: Record<string, { overall: RobustnessVerdict; scenarios: Array<{ label: string; verdict: RobustnessVerdict }> }>
  /** 开放题编码的频数（RSP-07），只有复核过回答的题；覆盖全部版本的有效答卷，不随范围变化。 */
  coding: Record<string, CodableItem>
  /** 研究问题的计划分析（RES-06），按研究问题和书写顺序。 */
  planned: PlannedEntry[]
  /** 能执行的计划分析，页面原样交给 AI 解读。 */
  plannedRequests: {
    crosstabs: Array<{ row: string; column: string }>
    comparisons: Array<{ group: string; outcome: string }>
    correlation: { variables: string[]; method?: 'auto' | 'pearson' | 'spearman' } | null
  }
}

/** 计划分析是在哪个版本写下的；preregistered 表示那个版本发布前还没有答卷。 */
export interface PlannedOrigin {
  declaredIn: number
  responsesBefore: number
  preregistered: boolean
}

/** 报告里的一项计划分析：result 按 type 是交叉分析、组间比较或相关分析的结果；写错或算不出时 result 为 null，原因在 error。 */
export interface PlannedEntry {
  rq: string
  type: PlannedAnalysis['type']
  key: string
  resultId: string
  label: string
  spec: { row: string | null; column: string | null; group: string | null; outcome: string | null; variables: string[]; method: string | null }
  origin: PlannedOrigin | null
  result: CrosstabResult | CompareResult | CorrelationResult | null
  error: string | null
}

/** 研究页编辑计划分析时的可选变量（按草稿算）。 */
export interface PlanVariables {
  categoricals: PlanVariable[]
  groups: PlanVariable[]
  outcomes: PlanVariable[]
}

export interface PlanVariable {
  code: string
  label: string
  kind: string
}

export async function getPlanVariables(surveyId: number | string) {
  return (await http.get<PlanVariables>(`/surveys/${surveyId}/plan-variables`)).data
}

export async function getReport(surveyId: number | string, scope: AnalysisScope) {
  return (await http.get<ResearchReport>(`/surveys/${surveyId}/analysis/report`, { params: scope })).data
}

/** 可复现包（RPT-10）：范围和选择同分析页，返回下载的文件名。 */
export interface PackageRequest extends AnalysisScope {
  crosstabs: Array<{ row: string; column: string }>
  comparisons: CompareRequest[]
  correlation: CorrelationRequest | null
}

export async function downloadPackage(surveyId: number | string, body: PackageRequest) {
  const { postFile } = await import('./exports')
  return postFile(`/surveys/${surveyId}/analysis/package`, body, '可复现包.zip')
}

export async function getCorrelation(surveyId: number | string, body: CorrelationRequest & AnalysisScope) {
  return (await http.post<CorrelationResult>(`/surveys/${surveyId}/analysis/correlation`, body)).data
}

/** 回收趋势（ANA-01）的一天：started 按开始日期，completed（已提交 + 可疑）按提交日期，日期是数据库时区。 */
export interface TrendDay {
  date: string
  started: number
  completed: number
}

/** 从第一份答卷那天到今天，最多 days 天，没有答卷的日子是 0；还没有答卷时是空数组。 */
export async function getTrend(surveyId: number | string, days = 30) {
  return (await http.get<TrendDay[]>(`/surveys/${surveyId}/analysis/trend`, { params: { days } })).data
}

/** 前后测追踪（PKG-05）：另一次测量可选的问卷。 */
export interface PairedPartner {
  id: number
  title: string
  state: string
}

/** 可以作配对码的单行文本题；tagged 表示标了配对码。 */
export interface PairedCodeItem {
  code: string
  title: string
  tagged: boolean
}

export interface PairedVariables {
  codeItems: PairedCodeItem[]
  partnerCodeItems: PairedCodeItem[]
  /** 两份问卷都有的数值结果，code 是编号。 */
  outcomes: Array<{ code: string; label: string; kind: CompareOutcomeVariable['kind'] }>
}

export interface PairedRequest {
  partnerId: number
  /** 这份问卷的角色。 */
  role: 'post' | 'pre'
  code: string
  partnerCode: string
  outcomes: string[]
  acceptNear: boolean
  excludeFlagged: boolean
}

export interface PairedWave {
  surveyId: number
  title: string
  versionNumber: number
  responses: number
}

export interface PairedMatching {
  pairs: number
  exact: number
  nearAccepted: number
  nearCandidates: Array<{ pre: string; post: string }>
  unmatchedPre: number
  unmatchedPost: number
  unmatchedPreCodes: string[]
  unmatchedPostCodes: string[]
  duplicatePre: Array<{ code: string; count: number }>
  duplicatePost: Array<{ code: string; count: number }>
  invalidPre: number
  invalidPost: number
}

/** 一个结果的配对比较，difference 是后测 − 前测。 */
export interface PairedOutcome {
  id: string
  label: string
  n: number
  preMean: number | null
  postMean: number | null
  difference: number | null
  sd: number | null
  ciLow: number | null
  ciHigh: number | null
  statistic: number | null
  df: number | null
  pValue: number | null
  pHolm: number | null
  significant: boolean
  effect: { kind: 'dz'; value: number; magnitude: CompareEffect['magnitude'] } | null
  notes: string[]
}

export interface PairedResult {
  pre: PairedWave
  post: PairedWave
  acceptNear: boolean
  excludeFlagged: boolean
  matching: PairedMatching
  outcomes: PairedOutcome[]
}

export async function getPairedPartners(surveyId: number | string) {
  return (await http.get<PairedPartner[]>(`/surveys/${surveyId}/analysis/paired/partners`)).data
}

export async function getPairedVariables(surveyId: number | string, partnerId: number) {
  return (await http.get<PairedVariables>(`/surveys/${surveyId}/analysis/paired/variables`, { params: { partnerId } })).data
}

export async function runPaired(surveyId: number | string, body: PairedRequest) {
  return (await http.post<PairedResult>(`/surveys/${surveyId}/analysis/paired`, body)).data
}
