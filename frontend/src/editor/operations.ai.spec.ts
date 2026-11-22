import { describe, expect, it } from 'vitest'
import type { Item, SurveyDefinition } from '@/protocol/survey'
import { addBlock, addItem, applyRewrite, createDefinition, insertSuggested } from './operations'

function survey(): SurveyDefinition {
  const definition = createDefinition('测试', 'survey')
  addItem(definition, 'b_1', { type: 'yes_no', title: '用过吗' }) // i_1 / Q1
  addItem(definition, 'b_1', {
    type: 'single_choice',
    title: '多久用一次',
    props: {
      choices: [
        { value: '1', label: '每天', score: 1 },
        { value: '2', label: '每周' },
        { value: '3', label: '更少' },
      ],
    },
  }) // i_2 / Q2
  return definition
}

const origin = { type: 'ai_draft', model: 'm', promptVersion: 'wording-review-2', draftHash: 'h' }

describe('插入 AI 候选题（AI-26）', () => {
  it('分配新 id，追加到题组末尾，不重复的变量名保留', () => {
    const definition = survey()
    const block = addBlock(definition, '第二页')
    addItem(definition, block.id, { type: 'number', title: '几岁' }) // i_3 / Q3
    const created = insertSuggested(definition, block.id, [
      { type: 'number', code: 'sport_days', title: '每周运动几天' },
      { type: 'short_text', code: 'sport_kind', title: '常做什么运动' },
    ])
    expect(created.map((item) => item.id)).toEqual(['i_4', 'i_5'])
    expect(created.map((item) => item.code)).toEqual(['sport_days', 'sport_kind'])
    expect(block.items.map((item) => item.id)).toEqual(['i_3', 'i_4', 'i_5'])
    expect(definition.blocks[0].items).toHaveLength(2)
  })

  it('变量名和已有题目、变量、隐藏字段、本批前面的题重复时换新的', () => {
    const definition = survey()
    definition.variables = [{ name: 'Q3', expr: '1' } as never]
    definition.hiddenFields = [{ name: 'src', source: 'url' }]
    const created = insertSuggested(definition, 'b_1', [
      { type: 'number', code: 'Q1', title: 'a' }, // 和题目重复 → Q4（Q3 被变量占用）
      { type: 'number', code: 'src', title: 'b' }, // 和隐藏字段重复 → Q5
      { type: 'number', code: 'x', title: 'c' },
      { type: 'number', code: 'x', title: 'd' }, // 和本批前面的重复 → Q6
    ])
    expect(created.map((item) => item.code)).toEqual(['Q4', 'Q5', 'x', 'Q6'])
  })

  it('候选没有变量名时补一个', () => {
    const definition = survey()
    const [created] = insertSuggested(definition, 'b_1', [{ type: 'number', title: '每周运动几天' }])
    expect(created.code).toBe('Q3')
  })

  it('复制候选，不和传入的对象共用引用', () => {
    const definition = survey()
    const source: Omit<Item, 'id'> = { type: 'single_choice', code: 'k', title: 't', props: { choices: [{ value: '1', label: 'a' }] } }
    const [created] = insertSuggested(definition, 'b_1', [source])
    ;(created.props?.choices as Array<{ label: string }>)[0].label = '改过'
    expect((source.props?.choices as Array<{ label: string }>)[0].label).toBe('a')
  })

  it('题组不存在时报错', () => {
    expect(() => insertSuggested(survey(), 'b_9', [])).toThrow()
  })
})

describe('采纳写法改写（AI-10）', () => {
  it('找不到题目返回 false', () => {
    expect(applyRewrite(survey(), 'i_9', { title: 'x', options: [] }, origin)).toBe(false)
  })

  it('在“其他”前面插一项：同名的选项连同值和设置原样保留，新选项给新值', () => {
    const definition = survey()
    const item = definition.blocks[0].items[1]
    item.props = {
      choices: [
        { value: 'explain', label: '解释知识点' },
        { value: 'code', label: '编程和调试' },
        { value: 'other', label: '其他', allowText: true, pinned: true },
      ],
    }
    applyRewrite(definition, 'i_2', { title: 't', options: ['解释知识点', '编程和调试', '查找资料', '其他'] }, null)
    expect(item.props?.choices).toEqual([
      { value: 'explain', label: '解释知识点' },
      { value: 'code', label: '编程和调试' },
      { value: 'o1', label: '查找资料' },
      { value: 'other', label: '其他', allowText: true, pinned: true },
    ])
  })

  it('有同名也有改名：改名的按顺序对应剩下的原选项，对应不上的删掉', () => {
    const definition = survey()
    const item = definition.blocks[0].items[1]
    item.props = {
      choices: [
        { value: '1', label: 'A' },
        { value: '2', label: 'B' },
        { value: '3', label: 'C' },
        { value: '4', label: '其他', allowText: true },
      ],
    }
    applyRewrite(definition, 'i_2', { title: 't', options: ['A', 'B（改）', '其他'] }, null)
    expect(item.props?.choices).toEqual([
      { value: '1', label: 'A' },
      { value: '2', label: 'B（改）' },
      { value: '4', label: '其他', allowText: true },
    ])
  })

  it('只调换顺序时值跟着文字走', () => {
    const definition = survey()
    applyRewrite(definition, 'i_2', { title: 't', options: ['更少', '每天', '每周'] }, null)
    expect(definition.blocks[0].items[1].props?.choices).toEqual([
      { value: '3', label: '更少' },
      { value: '1', label: '每天', score: 1 },
      { value: '2', label: '每周' },
    ])
  })

  it('全部改名时按顺序对应，保留原值和其他字段', () => {
    const definition = survey()
    expect(applyRewrite(definition, 'i_2', { title: '过去一个月，你多久用一次', options: ['几乎每天', '每周几次', '每月几次'] }, origin)).toBe(true)
    const item = definition.blocks[0].items[1]
    expect(item.title).toBe('过去一个月，你多久用一次')
    expect(item.props?.choices).toEqual([
      { value: '1', label: '几乎每天', score: 1 },
      { value: '2', label: '每周几次' },
      { value: '3', label: '每月几次' },
    ])
  })

  it('数字值的选项变多时取最大值加一', () => {
    const definition = survey()
    const item = definition.blocks[0].items[1]
    ;(item.props!.choices as Array<{ value: string }>)[1].value = '7'
    applyRewrite(definition, 'i_2', { title: 't', options: ['a', 'b', 'c', 'd', 'e'] }, null)
    expect((item.props?.choices as Array<{ value: string }>).map((choice) => choice.value)).toEqual(['1', '7', '3', '8', '9'])
  })

  it('非数字值的选项变多时新值不冲突', () => {
    const definition = survey()
    const item = definition.blocks[0].items[1]
    item.props = { choices: [{ value: 'o1', label: 'x' }, { value: 'yes', label: 'y' }] }
    applyRewrite(definition, 'i_2', { title: 't', options: ['x', 'y', 'z', 'w'] }, null)
    expect((item.props?.choices as Array<{ value: string }>).map((choice) => choice.value)).toEqual(['o1', 'yes', 'o2', 'o3'])
  })

  it('选项变少时去掉末尾', () => {
    const definition = survey()
    applyRewrite(definition, 'i_2', { title: 't', options: ['常用', '不常用'] }, null)
    expect(definition.blocks[0].items[1].props?.choices).toEqual([
      { value: '1', label: '常用', score: 1 },
      { value: '2', label: '不常用' },
    ])
  })

  it('options 为空时不改选项', () => {
    const definition = survey()
    applyRewrite(definition, 'i_2', { title: 't', options: [] }, null)
    expect((definition.blocks[0].items[1].props?.choices as unknown[]).length).toBe(3)
  })

  it('没有选项的题不动 props', () => {
    const definition = survey()
    const item = definition.blocks[0].items[0]
    item.props = { trueLabel: '是' }
    applyRewrite(definition, 'i_1', { title: '你用过吗', options: ['是', '否'] }, null)
    expect(item.title).toBe('你用过吗')
    expect(item.props).toEqual({ trueLabel: '是' })
  })

  it('来源：参照框架的保留，其他替换为 AI 草拟', () => {
    const definition = survey()
    const [first, second] = definition.blocks[0].items
    first.origin = { type: 'framework', framework: 'tam' }
    second.origin = { type: 'self' }
    applyRewrite(definition, 'i_1', { title: 'a', options: [] }, origin)
    applyRewrite(definition, 'i_2', { title: 'b', options: [] }, origin)
    expect(first.origin).toEqual({ type: 'framework', framework: 'tam' })
    expect(second.origin).toEqual(origin)
  })

  it('没有原来源时写入，传入来源为空时不动', () => {
    const definition = survey()
    const [first, second] = definition.blocks[0].items
    applyRewrite(definition, 'i_1', { title: 'a', options: [] }, origin)
    applyRewrite(definition, 'i_2', { title: 'b', options: [] }, null)
    expect(first.origin).toEqual(origin)
    expect(second.origin).toBeUndefined()
  })
})
