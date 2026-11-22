import type { CheckReport, SurveyDefinition } from '@/protocol/survey'
import { downloadFile } from './exports'
import { http } from './http'
import type { TemplateFacts } from './templates'

export type SurveyState = 'draft' | 'collecting' | 'paused' | 'ended' | 'archived'
export type LifecycleAction = 'pause' | 'resume' | 'end' | 'reopen' | 'archive' | 'unarchive'

export interface SurveySummary {
  id: number
  title: string
  kind: string
  state: SurveyState
  responseCount: number
  publishedVersion: number | null
  updatedAt: string
}

export interface SurveyDetail extends SurveySummary {
  /** 当前状态下可以执行的操作，由后端状态机决定。 */
  actions: Array<LifecycleAction | 'publish'>
  fillCode: string | null
}

export interface Page<T> {
  items: T[]
  total: number
}

export interface VersionSummary {
  id: number
  number: number
  publishedAt: string
  responseCount: number
}

export async function listSurveys(params: { q?: string; state?: string; trashed?: boolean; page?: number; pageSize?: number } = {}) {
  return (await http.get<Page<SurveySummary>>('/surveys', { params })).data
}

/** template：模板 key（MGT-13），给了就用模板的定义和类型。 */
export async function createSurvey(body: { title: string; kind: string; definition?: SurveyDefinition; template?: string }) {
  return (await http.post<SurveyDetail>('/surveys', body)).data
}

export async function getSurvey(id: number | string) {
  return (await http.get<SurveyDetail>(`/surveys/${id}`)).data
}

export async function deleteSurvey(id: number | string) {
  await http.delete(`/surveys/${id}`)
}

export async function restoreSurvey(id: number | string) {
  return (await http.post<SurveyDetail>(`/surveys/${id}/restore`)).data
}

export async function duplicateSurvey(id: number | string) {
  return (await http.post<SurveyDetail>(`/surveys/${id}/duplicate`)).data
}

export async function getDraft(id: number | string) {
  return (await http.get<{ revision: number; definition: SurveyDefinition }>(`/surveys/${id}/draft`)).data
}

export async function saveDraft(id: number | string, revision: number, definition: SurveyDefinition) {
  return (await http.put<{ revision: number }>(`/surveys/${id}/draft`, { revision, definition })).data
}

export async function checkDraft(id: number | string) {
  return (await http.post<CheckReport>(`/surveys/${id}/check`)).data
}

/** acknowledgeBreaking：确认相对当前发布版本的破坏性改动（MGT-10），没确认时后端返回 409 VERSION_BREAKING_UNCONFIRMED。 */
export async function publishSurvey(id: number | string, acknowledgeWarnings: boolean, acknowledgeBreaking = false) {
  return (await http.post<SurveyDetail>(`/surveys/${id}/publish`, { acknowledgeWarnings, acknowledgeBreaking })).data
}

export async function changeSurveyState(id: number | string, action: LifecycleAction) {
  return (await http.post<SurveyDetail>(`/surveys/${id}/${action}`)).data
}

export async function listVersions(id: number | string) {
  return (await http.get<VersionSummary[]>(`/surveys/${id}/versions`)).data
}

/** 版本对比的一边：发布版本的编号、草稿 draft 或当前发布版本 published。 */
export type VersionKey = number | 'draft' | 'published'
export type ChangeLevel = 'safe' | 'attention' | 'breaking'

export interface VersionChange {
  level: ChangeLevel
  target: 'item' | 'block' | 'flow' | 'variable' | 'hidden' | 'ending' | 'rq' | 'settings' | 'meta'
  id: string | null
  label: string
  kind: 'added' | 'removed' | 'changed' | 'moved'
  summary: string
  reason: string
  details: Array<{ field: string; before: string | null; after: string | null }>
}

export interface VersionDiffView {
  from: { key: string; label: string; number: number | null; responseCount: number | null }
  to: { key: string; label: string; number: number | null; responseCount: number | null }
  /** 最高的级别，没有改动时为空。 */
  level: ChangeLevel | null
  counts: Record<ChangeLevel, number>
  changes: VersionChange[]
}

/** MGT-10：按“新旧答卷还能不能放在一起分析”给每处改动分级。 */
export async function getVersionDiff(id: number | string, from: VersionKey, to: VersionKey) {
  return (await http.get<VersionDiffView>(`/surveys/${id}/versions/${from}/diff/${to}`)).data
}

/** MGT-11：把某个发布版本的内容恢复成草稿，按草稿修订号检查冲突。 */
export async function rollbackVersion(id: number | string, number: number, revision: number) {
  return (await http.post<{ revision: number; restoredFrom: number }>(`/surveys/${id}/versions/${number}/rollback`, { revision })).data
}

/** 问卷文件（MGT-15）。version 是 draft、published 或版本号；文件只有问卷定义，不含答卷。 */
export async function downloadSurveyFile(id: number | string, version: VersionKey = 'draft') {
  return downloadFile(`/surveys/${id}/file`, { version }, '问卷.wenqu.json')
}

export interface ImportCheck {
  title: string
  kind: string
  kindLabel: string
  /** 只有问渠导出的文件才有。 */
  source: { title: string | null; kind: string | null; version: string | null; number: number | null; exportedAt: string | null } | null
  /** verified：校验和对得上；modified：导出后被改过；none：没有校验和。 */
  integrity: 'verified' | 'modified' | 'none'
  facts: TemplateFacts
  notes: Array<{ level: 'warning' | 'info'; text: string }>
}

/** file 是文件里的 JSON 原样，后端认外壳也认裸的问卷定义。 */
export async function checkImport(file: unknown) {
  return (await http.post<ImportCheck>('/surveys/import/check', { file })).data
}

export async function importSurvey(file: unknown, title: string) {
  return (await http.post<SurveyDetail>('/surveys/import', { file, title })).data
}

/** 彻底删除（MGT-16）。responses 是非测试答卷，等于 valid + invalid + withdrawn + unfinished；tests 另算。 */
export interface PurgeCounts {
  versions: number
  responses: number
  valid: number
  invalid: number
  withdrawn: number
  unfinished: number
  tests: number
  receipts: number
  distributions: number
  events: number
  templates: number
  aiCalls: number
}

export interface PurgePreview {
  title: string
  counts: PurgeCounts
  deleted: string[]
  kept: string[]
  notes: string[]
}

export interface PurgeRecord {
  id: number
  surveyId: number
  title: string
  purgedAt: string
  counts: PurgeCounts
  deleted: string[]
  kept: string[]
}

export async function getPurgePreview(id: number | string) {
  return (await http.get<PurgePreview>(`/surveys/${id}/purge`)).data
}

/** confirmTitle 要和问卷标题一致，后端再核对一次。 */
export async function purgeSurvey(id: number | string, confirmTitle: string) {
  return (await http.post<PurgeRecord>(`/surveys/${id}/purge`, { confirmTitle })).data
}

export async function listPurges() {
  return (await http.get<PurgeRecord[]>('/surveys/purges')).data
}
