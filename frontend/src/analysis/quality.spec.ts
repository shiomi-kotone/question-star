import { describe, expect, it } from 'vitest'
import { qualityLabel, qualityNote } from './quality'

describe('答卷质量等级', () => {
  it('按后端给的等级显示名称', () => {
    expect(qualityLabel({ level: 'ok', signals: 0, reasons: [] })).toBe('正常')
    expect(qualityLabel({ level: 'doubtful', signals: 1, reasons: ['用时过短'] })).toBe('存疑')
    expect(qualityLabel({ level: 'poor', signals: 2, reasons: ['a', 'b'] })).toBe('高度存疑')
    // 旧数据没有这个字段时按正常显示
    expect(qualityLabel(undefined)).toBe('正常')
  })

  it('说明写出信号种数，并提醒作废由研究者决定', () => {
    expect(qualityNote({ level: 'ok', signals: 0, reasons: [] })).toBe('没有发现质量问题。')
    expect(qualityNote({ level: 'doubtful', signals: 1, reasons: ['x'] })).toContain('1 种')
    const poor = qualityNote({ level: 'poor', signals: 3, reasons: ['x', 'y', 'z'] })
    expect(poor).toContain('3 种')
    expect(poor).toContain('由你决定')
  })
})
