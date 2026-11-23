import { describe, expect, it } from 'vitest'
import type { SurveyDefinition } from '@/protocol/survey'
import { buildCondition, quotaCount, quotaPercent, quotaVariables } from './quota'

const definition = {
  blocks: [
    {
      id: 'b1',
      items: [
        { id: 'i1', code: '性别', type: 'single_choice', title: '你的性别', props: { choices: [{ value: '男', label: '男' }, { value: '女', label: '女' }] } },
        { id: 'i2', code: '用途', type: 'multiple_choice', title: '用途', props: { choices: [{ value: 'study', label: '学习' }, { value: 'code' }] } },
        { id: 'i3', code: '用过', type: 'yes_no', title: '用过吗' },
        { id: 'i4', code: '感想', type: 'short_text', title: '感想' },
        { id: 'i5', type: 'note', title: '说明' },
      ],
    },
  ],
} as unknown as SurveyDefinition

describe('配额条件（DST-10）', () => {
  it('只列能直接选的题', () => {
    const variables = quotaVariables(definition)
    expect(variables.map((variable) => variable.code)).toEqual(['性别', '用途', '用过'])
    expect(variables[1]!.choices[1]).toEqual({ value: 'code', label: 'code' })
  })

  it('单选、多选、是否题各拼成对应的表达式', () => {
    const [gender, usage, used] = quotaVariables(definition)
    expect(buildCondition(gender!, ['女'])).toBe('{性别} = "女"')
    expect(buildCondition(gender!, ['男', '女'])).toBe('{性别} in ["男", "女"]')
    expect(buildCondition(usage!, ['study', 'code'])).toBe('contains({用途}, "study") or contains({用途}, "code")')
    expect(buildCondition(used!, ['true'])).toBe('{用过} = true')
    expect(buildCondition(gender!, [])).toBeNull()
    expect(buildCondition({ ...gender!, choices: [{ value: 'a"b', label: 'x' }] }, ['a"b'])).toBeNull()
  })

  it('进度不超过满格，超额时说明原因', () => {
    expect(quotaPercent({ filled: 3, limit: 4 })).toBe(75)
    expect(quotaPercent({ filled: 6, limit: 4 })).toBe(100)
    expect(quotaCount({ filled: 3, limit: 4 })).toBe('3 / 4')
    expect(quotaCount({ filled: 5, limit: 4 })).toContain('仍能提交')
  })
})
