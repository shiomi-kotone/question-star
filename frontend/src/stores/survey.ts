import { defineStore } from 'pinia'
import { ref } from 'vue'
import { getSurvey, type SurveyDetail } from '@/api/surveys'

export const stateLabels: Record<string, string> = {
  draft: '草稿',
  collecting: '收集中',
  paused: '已暂停',
  ended: '已结束',
  archived: '已归档',
}

/** 当前打开的问卷，单份问卷的所有页面共用。 */
export const useSurveyStore = defineStore('survey', () => {
  const current = ref<SurveyDetail | null>(null)

  async function open(id: string) {
    if (current.value && String(current.value.id) !== id) current.value = null
    current.value = await getSurvey(id)
  }

  function replace(detail: SurveyDetail) {
    current.value = detail
  }

  return { current, open, replace }
})
