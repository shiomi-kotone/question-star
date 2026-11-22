import type { LifecycleAction, SurveyState } from '@/api/surveys'

export const actionLabels: Record<LifecycleAction, string> = {
  pause: '暂停收集',
  resume: '继续收集',
  end: '结束收集',
  reopen: '重新开放',
  archive: '归档',
  unarchive: '取消归档',
}

export const surveyStateNotes: Record<SurveyState, string> = {
  draft: '还没有发布，填写者看不到这份问卷。',
  collecting: '正在收集，拿到链接的人都可以填写。',
  paused: '已暂停，打开链接的人会看到暂停提示，已有答卷不受影响。',
  ended: '已结束，链接不再接受新答卷。',
  archived: '已归档，链接不再接受新答卷。',
}

export const responseStateLabels: Record<string, string> = {
  submitted: '已提交',
  flagged: '可疑',
  in_progress: '进行中',
  abandoned: '放弃',
  invalid: '无效',
}

export const responseStateFilters = [
  { value: '', label: '全部' },
  ...Object.entries(responseStateLabels).map(([value, label]) => ({ value, label })),
]

/** 只有这些状态的问卷能移入回收站，规则由后端最终判断（MGT-08）。 */
const DELETABLE_STATES: readonly SurveyState[] = ['draft', 'ended', 'archived']

export function canDeleteSurvey(state: SurveyState): boolean {
  return DELETABLE_STATES.includes(state)
}
