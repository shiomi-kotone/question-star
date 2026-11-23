import { describe, expect, it } from 'vitest'
import type { ScaleDefinition } from '@/api/scales'
import { addItem, createDefinition } from './operations'
import { assertInsertable, insertScale } from './scaleInsert'

function scale(overrides: Partial<ScaleDefinition> = {}): ScaleDefinition {
  return {
    schemaVersion: '1.0',
    id: 'demo-scale',
    version: '2',
    kind: 'instrument',
    name: { zh: '演示量表', en: 'Demo Scale' },
    abbreviation: 'DS-10',
    citation: { original: '自拟' },
    license: { category: 'public_domain', usage: 'embed', publicRepoAllowed: true, checkedAt: '2026-11-09' },
    audience: { sensitivity: 'neutral', feedbackAllowed: true },
    responseScales: [
      {
        id: 'agree',
        options: [
          { value: 1, label: { zh: '不同意', en: 'Disagree' } },
          { value: 2, label: { en: 'Agree' }, score: 50 },
        ],
      },
    ],
    dimensions: [{ id: 'd', name: { zh: '维度' } }],
    items: [
      { id: 'q1', text: { zh: '中文题干', en: 'English stem' }, dimension: 'd', responseScale: 'agree' },
      { id: 'q2', text: { en: 'Only English' }, dimension: 'd', responseScale: 'agree', reverse: true },
    ],
    ...overrides,
  }
}

const hashes = { q1: 'hash-1', q2: 'hash-2' }

describe('插入量表', () => {
  it('题组指导语放在它管的第一道题前面，署名放在末尾，都带量表来源', () => {
    const definition = createDefinition('测试', 'survey')
    const withPrompt = scale({
      items: [
        { id: 'q1', text: { en: 'Alone' }, dimension: 'd', responseScale: 'agree' },
        { id: 'q2', text: { en: 'Grouped A' }, dimension: 'd', responseScale: 'agree' },
        { id: 'q3', text: { en: 'Grouped B' }, dimension: 'd', responseScale: 'agree' },
      ],
      prompts: [{ id: 'p1', text: { en: 'During the past 4 weeks...' }, items: ['q2', 'q3'] }],
      license: { category: 'terms_required', usage: 'embed', publicRepoAllowed: false, checkedAt: '2026-11-23', creditLine: 'Developed at RAND.' },
    })
    const items = insertScale(definition, withPrompt, { q1: 'h1', q2: 'h2', q3: 'h3' }).items
    expect(items.map((item) => [item.type, item.title])).toEqual([
      ['single_choice', 'Alone'],
      ['note', 'During the past 4 weeks...'],
      ['single_choice', 'Grouped A'],
      ['single_choice', 'Grouped B'],
      ['note', 'Developed at RAND.'],
    ])
    expect(items[1]!.origin).toEqual({ type: 'scale', scaleId: 'demo-scale', scaleVersion: '2', part: 'prompt', promptId: 'p1' })
    expect(items[4]!.origin).toEqual({ type: 'scale', scaleId: 'demo-scale', scaleVersion: '2', part: 'credit' })
    // 说明文字不占变量名
    expect(items[1]!.code).toBeUndefined()
  })

  it('在结束节点之前新增题组，标题用量表名称', () => {
    const definition = createDefinition('测试', 'survey')
    const block = insertScale(definition, scale(), hashes)
    expect(block.title).toBe('演示量表')
    expect(definition.flow).toEqual([
      { type: 'block', block: 'b_1' },
      { type: 'block', block: 'b_2' },
      { type: 'end', ending: 'end_done' },
    ])
  })

  it('题干和选项优先中文，没有中文时保留英文原文', () => {
    const definition = createDefinition('测试', 'survey')
    const [first, second] = insertScale(definition, scale(), hashes).items
    expect(first.type).toBe('single_choice')
    expect(first.required).toBe(true)
    expect(first.title).toBe('中文题干')
    expect(second.title).toBe('Only English')
    expect(first.props?.choices).toEqual([
      { value: '1', label: '不同意' },
      { value: '2', label: 'Agree', score: 50 },
    ])
  })

  it('来源信息使用接口给的哈希', () => {
    const definition = createDefinition('测试', 'survey')
    const [first] = insertScale(definition, scale(), hashes).items
    expect(first.origin).toEqual({ type: 'scale', scaleId: 'demo-scale', scaleVersion: '2', itemId: 'q1', textHash: 'hash-1' })
  })

  it('变量名去掉特殊字符并避开已有变量名', () => {
    const definition = createDefinition('测试', 'survey')
    const existing = addItem(definition, 'b_1', { type: 'number', title: '已有题' })
    existing.code = 'DS10_q1'
    const [first, second] = insertScale(definition, scale(), hashes).items
    expect(first.code).toBe('DS10_q1_2')
    expect(second.code).toBe('DS10_q2')
  })

  it('缩写以数字开头时变量名仍然合法', () => {
    const definition = createDefinition('测试', 'survey')
    const [first] = insertScale(definition, scale({ abbreviation: '36-Item' }), hashes).items
    expect(first.code).toBe('S36Item_q1')
  })

  it('同一份量表不能插入两次，且不改动问卷', () => {
    const definition = createDefinition('测试', 'survey')
    insertScale(definition, scale(), hashes)
    const before = JSON.stringify(definition)
    expect(() => insertScale(definition, scale(), hashes)).toThrow('已经插入过')
    expect(JSON.stringify(definition)).toBe(before)
  })

  it('缺少原文哈希或授权不允许时拒绝', () => {
    const definition = createDefinition('测试', 'survey')
    expect(() => assertInsertable(definition, scale(), { q1: 'hash-1' })).toThrow('缺少原文校验值')
    const restricted = scale({ license: { category: 'noncommercial_research', usage: 'reference_only', publicRepoAllowed: false, checkedAt: '2026-11-09' } })
    expect(() => assertInsertable(definition, restricted, hashes)).toThrow('授权')
  })
})
