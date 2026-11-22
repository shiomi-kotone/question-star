import { formatDateTime } from '@/analysis/format'
import type { ImportCheck } from '@/api/surveys'

/** 问卷文件（MGT-15）的前端规则。大小上限和后端 SurveyFile.MAX_BYTES 一致，前端先挡一次只为早点提示。 */

export const MAX_FILE_BYTES = 2 * 1024 * 1024

/** 选中文件后先看大小，不用读内容。 */
export function fileProblem(file: { name: string; size: number }): string | null {
  if (file.size === 0) return `“${file.name}”是空文件`
  if (file.size > MAX_FILE_BYTES) return `“${file.name}”超过 2 MB，不像是一份问卷文件`
  return null
}

export type Parsed = { ok: true; value: unknown } | { ok: false; message: string }

export function parseFile(text: string): Parsed {
  try {
    return { ok: true, value: JSON.parse(text.replace(/^\uFEFF/, '')) }
  } catch {
    return { ok: false, message: '文件不是有效的 JSON，可能不完整或者被改坏了' }
  }
}

export const INTEGRITY_LABELS: Record<ImportCheck['integrity'], string> = {
  verified: '和导出时一致',
  modified: '导出后被改过',
  none: '没有校验和',
}

/** “来自“课程反馈”第 2 版，2026-11-22 16:56 导出”；不是问渠导出的文件返回空串。 */
export function sourceLine(source: ImportCheck['source']): string {
  if (!source) return ''
  const name = source.title ? `“${source.title}”` : '一份问卷'
  const version = source.version ?? ''
  const time = source.exportedAt ? `，${formatDateTime(source.exportedAt)} 导出` : ''
  return `来自${name}${version}${time}`
}

/** 警告在前，提示在后，各自保持后端给的顺序。 */
export function sortedNotes(notes: ImportCheck['notes']): ImportCheck['notes'] {
  return [...notes.filter((note) => note.level === 'warning'), ...notes.filter((note) => note.level !== 'warning')]
}
