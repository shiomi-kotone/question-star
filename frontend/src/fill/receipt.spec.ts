import { describe, expect, it } from 'vitest'
import type { SurveyDefinition } from '@/protocol/survey'
import { displayReceipt, formatMoment, receiptDisclosure, receiptDoneNote, receiptPolicy, tidyReceipt } from './receipt'

function withReceipt(receipt: unknown): SurveyDefinition {
  return { settings: { receipt } } as unknown as SurveyDefinition
}

describe('receiptPolicy', () => {
  it('跟后端一样读取开关和缺省值', () => {
    expect(receiptPolicy(null).enabled).toBe(false)
    expect(receiptPolicy({ settings: {} } as unknown as SurveyDefinition).enabled).toBe(false)
    expect(receiptPolicy(withReceipt({ enabled: false })).enabled).toBe(false)
    expect(receiptPolicy(withReceipt({}))).toEqual({ enabled: true, allowWithdraw: true, withdrawDays: 7 })
    expect(receiptPolicy(withReceipt({ allowWithdraw: false, withdrawDays: 30 }))).toEqual({ enabled: true, allowWithdraw: false, withdrawDays: 30 })
  })
})

describe('tidyReceipt', () => {
  it.each(['清泉-远山-明月-37', ' 清泉 远山 明月 37 ', '清泉远山明月37', '清泉—远山—明月—３７', '清泉·远山·明月·37', '清泉－远山–明月-37'])('接受 %s', (input) => {
    expect(tidyReceipt(input)).toBe('清泉-远山-明月-37')
  })

  it.each(['', '清泉-远山-明月', '清泉-远山-明月-7', '清泉-远山-明月-370', 'abcdef-37', '清泉_远山_明月_37'])('拒绝 %s', (input) => {
    expect(tidyReceipt(input)).toBeNull()
  })
})

describe('文案', () => {
  it('展示时分隔符两侧留空', () => {
    expect(displayReceipt('清泉-远山-明月-37')).toBe('清泉 - 远山 - 明月 - 37')
  })

  it('透明声明按实际设置生成', () => {
    expect(receiptDisclosure({ enabled: false, allowWithdraw: false, withdrawDays: 0 })).toBeNull()
    expect(receiptDisclosure({ enabled: true, allowWithdraw: true, withdrawDays: 7 })).toContain('提交后 7 天内撤回')
    const noWithdraw = receiptDisclosure({ enabled: true, allowWithdraw: false, withdrawDays: 7 })
    expect(noWithdraw).toContain('确认答卷已收到')
    expect(noWithdraw).not.toContain('撤回')
  })

  it('不允许撤回时完成页不写后半句', () => {
    expect(receiptDoneNote({ enabled: true, allowWithdraw: true, withdrawDays: 14 })).toContain('并在 14 天内撤回')
    expect(receiptDoneNote({ enabled: true, allowWithdraw: false, withdrawDays: 14 })).not.toContain('撤回')
  })

  it('时间显示到分钟，非法值为空', () => {
    const local = new Date(2026, 10, 23, 9, 5)
    expect(formatMoment(local.toISOString())).toBe('2026 年 11 月 23 日 09:05')
    expect(formatMoment(null)).toBe('')
    expect(formatMoment('not a date')).toBe('')
  })
})
