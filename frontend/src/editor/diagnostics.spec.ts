import { describe, expect, it } from 'vitest'
import type { Diagnostic, SurveyDefinition } from '@/protocol/survey'
import { diagnosticSubject } from './diagnostics'

const definition = {
  meta: { title: '测试' },
  settings: {},
  blocks: [
    {
      id: 'b1',
      title: '使用情况',
      items: [
        { id: 'i1', code: '使用场景', type: 'multiple_choice', title: '你主要在哪些场景使用 AI？' },
        { id: 'i2', type: 'note', title: '说明文字' },
      ],
    },
  ],
} as unknown as SurveyDefinition

function at(kind: Diagnostic['location']['kind'], id: string): Diagnostic {
  return { code: 'RES-03', severity: 'warning', message: '这道题没有挂靠任何研究问题', location: { kind, id } }
}

describe('编译问题说的是哪道题', () => {
  it('题目用变量名，没有变量名时用题干', () => {
    expect(diagnosticSubject(definition, at('item', 'i1'))).toBe('使用场景')
    expect(diagnosticSubject(definition, at('item', 'i2'))).toBe('说明文字')
  })

  it('题组用标题', () => {
    expect(diagnosticSubject(definition, at('block', 'b1'))).toBe('使用情况')
  })

  it('找不到或其他位置时不写', () => {
    expect(diagnosticSubject(definition, at('item', 'missing'))).toBeNull()
    expect(diagnosticSubject(definition, at('rq', 'rq1'))).toBeNull()
    expect(diagnosticSubject(null, at('item', 'i1'))).toBeNull()
  })
})
