import { http } from './http'

/** 事件总线（EXT-05）记下的一件事。actor 为空表示填写者或系统触发。 */
export interface SurveyEvent {
  id: number
  type: string
  actor: { id: number; displayName: string } | null
  data: Record<string, unknown>
  at: string
}

/** 最新的在前；before 传上一页最后一条的 id。 */
export async function listEvents(surveyId: string | number, params: { before?: number; limit?: number } = {}): Promise<SurveyEvent[]> {
  const { data } = await http.get<SurveyEvent[]>(`/surveys/${surveyId}/events`, { params })
  return data
}
