import type { PasswordCheck, PasswordLevel } from '@/api/auth'

/** 密码强度的显示（ACC-01）。判断在后端 PasswordPolicy，这里只决定怎么画。 */

export const LEVEL_LABELS: Record<PasswordLevel, string> = {
  weak: '弱',
  medium: '中',
  strong: '强',
  very_strong: '很强',
}

export type SegmentTone = 'empty' | 'danger' | 'warning' | 'success'

/** 四格强度条：0～1 分亮一格红色，2 分两格黄色，3～4 分三到四格绿色。没有结果时全灰。 */
export function meterSegments(check: Pick<PasswordCheck, 'score'> | null): SegmentTone[] {
  if (!check) return ['empty', 'empty', 'empty', 'empty']
  const lit = Math.max(1, Math.min(4, check.score))
  const tone: SegmentTone = check.score <= 1 ? 'danger' : check.score === 2 ? 'warning' : 'success'
  return [0, 1, 2, 3].map((index) => (index < lit ? tone : 'empty'))
}

export function acceptable(check: Pick<PasswordCheck, 'score'> | null): boolean {
  return !!check && check.score >= 2
}
