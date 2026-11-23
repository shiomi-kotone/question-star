import type { Item } from '@/protocol/survey'
import { http } from './http'

/** 批量建题（EDT-12、EDT-13）：后端只解析、返回建议的题目，不改问卷。 */
export interface ImportResult {
  items: Array<Omit<Item, 'id'>>
  warnings: string[]
}

export async function importFromText(surveyId: number | string, text: string) {
  return (await http.post<ImportResult>(`/surveys/${surveyId}/import-questions/text`, { text })).data
}

export async function importFromExcel(surveyId: number | string, file: File) {
  const form = new FormData()
  form.append('file', file)
  return (await http.post<ImportResult>(`/surveys/${surveyId}/import-questions/excel`, form)).data
}

export async function downloadImportTemplate(surveyId: number | string) {
  const { downloadFile } = await import('./exports')
  return downloadFile(`/surveys/${surveyId}/import-questions/template`, {}, '批量建题模板.xlsx')
}
