import { http } from './http'

/** 模板卡片上的信息（MGT-13），全部由编译器算出。 */
export interface TemplateFacts {
  blocks: number
  questions: number
  minMinutes: number | null
  maxMinutes: number | null
  scales: string[]
  features: string[]
  errors: number
  warnings: number
}

export interface TemplateCard {
  /** builtin:xxx 或数字编号。 */
  key: string
  name: string
  description: string | null
  kind: string
  kindLabel: string
  /** builtin 内置，mine 自己存的，shared 别人共享的。 */
  source: 'builtin' | 'mine' | 'shared'
  owner: string | null
  shared: boolean
  facts: TemplateFacts
  updatedAt: string | null
}

export interface TemplateDetail {
  card: TemplateCard
  outline: Array<{ title: string; items: Array<{ title: string; type: string; locked: boolean }> }>
}

/** 存为模板前的检查（MGT-14）：会去掉什么、可能的个人信息、存下来的模板长什么样。 */
export interface TemplateCheck {
  report: {
    removed: string[]
    findings: Array<{ where: string; kind: string; masked: string }>
  }
  facts: TemplateFacts
  sourceVersion: number | null
}

export interface TemplateSaveRequest {
  name: string
  description?: string
  source: 'draft' | 'published'
  shared: boolean
}

export async function listTemplates() {
  return (await http.get<TemplateCard[]>('/templates')).data
}

export async function getTemplate(key: string) {
  return (await http.get<TemplateDetail>(`/templates/${encodeURIComponent(key)}`)).data
}

export async function checkTemplate(surveyId: number | string, body: TemplateSaveRequest) {
  return (await http.post<TemplateCheck>(`/surveys/${surveyId}/template/check`, body)).data
}

export async function saveTemplate(surveyId: number | string, body: TemplateSaveRequest) {
  return (await http.post<TemplateCard>(`/surveys/${surveyId}/template`, body)).data
}

export async function updateTemplate(key: string, body: { name?: string; description?: string; shared?: boolean }) {
  return (await http.patch<TemplateCard>(`/templates/${encodeURIComponent(key)}`, body)).data
}

export async function deleteTemplate(key: string) {
  await http.delete(`/templates/${encodeURIComponent(key)}`)
}
