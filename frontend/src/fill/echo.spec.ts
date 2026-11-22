import { describe, expect, it } from 'vitest'
import type { Echo, EchoItem } from '@/api/fill'
import { barWidth, itemNote, mineText, optionText, waitingText } from './echo'

function option(label: string, count: number | null, percent: number | null, mine = false) {
  return { value: label, label, count, percent, suppressed: count === null, mine }
}

const single: EchoItem = {
  code: '满意', title: '你对这门课满意吗？', type: 'single_choice', answered: 12, multiple: false,
  options: [option('满意', 6, 50, true), option('一般', null, null), option('不满意', null, null)],
}

describe('回声的显示', () => {
  it('不够门槛时说还差多少', () => {
    const echo: Echo = { status: 'waiting', n: 9, threshold: 30, items: [], notes: [] }
    expect(waitingText(echo, true)).toBe('已经收到 9 份答卷，满 30 份后这里会显示大家怎么回答（还差 21 份）。之后可以凭回执码回来看。')
    expect(waitingText(echo, false)).toBe('已经收到 9 份答卷，满 30 份后这里会显示大家怎么回答（还差 21 份）。')
  })

  it('遮住的选项不写人数也不画条', () => {
    expect(optionText(single.options[0])).toBe('6 人 · 50%')
    expect(optionText(single.options[1])).toBe('少于 5 人')
    expect(barWidth(single.options[0])).toBe(50)
    expect(barWidth(single.options[1])).toBe(0)
  })

  it('“你的选择”', () => {
    expect(mineText(single)).toBe('你选了“满意”，和 50% 的人一样')
    const rare = { ...single, options: [option('满意', 6, 50), option('一般', null, null, true)] }
    expect(mineText(rare)).toBe('你选了“一般”，选它的人不多')
    const multi = { ...single, multiple: true, options: [option('查资料', 9, 100, true), option('编程', null, null, true)] }
    expect(mineText(multi)).toBe('你选了 “查资料”、“编程”')
    expect(mineText({ ...single, options: [option('满意', 6, 50)] })).toBe('')
    expect(itemNote(multi)).toBe('12 人作答，可以多选，比例加起来会超过 100%')
  })
})
