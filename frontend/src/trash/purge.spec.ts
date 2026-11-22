import { describe, expect, it } from 'vitest'
import { confirmMatches } from './purge'

describe('彻底删除的确认', () => {
  it('去掉首尾空白后和标题完全一致', () => {
    expect(confirmMatches('课程反馈', '课程反馈')).toBe(true)
    expect(confirmMatches('课程反馈', ' 课程反馈  ')).toBe(true)
    expect(confirmMatches('课程反馈', '课程')).toBe(false)
    expect(confirmMatches('课程反馈', '')).toBe(false)
    expect(confirmMatches('Course', 'course')).toBe(false)
  })
})
