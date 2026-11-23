import { describe, expect, it } from 'vitest'
import { createSSRApp, h, type Component } from 'vue'
import { renderToString } from 'vue/server-renderer'
import type { Choice, Item } from '@/protocol/survey'
import { isOptionLimited, optionsOf, setMatrixCell, toggleOption, visibleOptions } from './model'
import { findQuestionType, questionGroups, questionTypes, type QuestionTypeDefinition } from './registry'
import { appendOption, applyBatch, hasScores, moveOption, nextNumericValue, nextRowValue, withScores } from './settings/options'

const ALL_TYPES = [
  'single_choice',
  'multiple_choice',
  'dropdown',
  'yes_no',
  'short_text',
  'multi_line_text',
  'number',
  'date',
  'rating',
  'nps',
  'likert',
  'matrix_single',
  'matrix_multiple',
  'slider',
  'ranking',
  'multi_blank',
  'consent',
  'note',
  'ai.interview',
]

function definition(type: string): QuestionTypeDefinition {
  const found = findQuestionType(type)
  if (!found) throw new Error(`题型未注册：${type}`)
  return found
}

function itemOf(type: string): Item {
  return { id: 'i_1', type, ...definition(type).create() }
}

function render(component: Component, props: Record<string, unknown>): Promise<string> {
  return renderToString(createSSRApp({ render: () => h(component, props) }))
}

function values(options: Choice[]): string[] {
  return options.map((option) => option.value)
}

describe('注册表', () => {
  it('每个题型都能查到，查不到的返回 undefined', () => {
    for (const type of ALL_TYPES) expect(definition(type).type).toBe(type)
    expect(findQuestionType('no_such_type')).toBeUndefined()
    expect(questionTypes).toHaveLength(ALL_TYPES.length)
  })

  it('分组和顺序与编辑器原型一致', () => {
    expect(questionGroups.map((group) => [group.name, group.items.map((item) => item.label)])).toEqual([
      ['选择', ['单选', '多选', '下拉', '是否', '排序']],
      ['填写', ['单行文本', '多行文本', '数字', '日期', '多项填空']],
      ['量表', ['星级', 'NPS', '李克特', '矩阵', '矩阵多选', '滑块']],
      ['研究与 AI', ['知情同意', '说明文字', 'AI 访谈']],
    ])
  })

  it('只有说明文字不作答', () => {
    expect(questionTypes.filter((type) => !type.answerable).map((type) => type.type)).toEqual(['note'])
  })
})

describe('create()', () => {
  it('题目都不为空，每次返回新对象', () => {
    for (const type of questionTypes) {
      expect(type.create().title.trim()).not.toBe('')
      expect(type.create()).not.toBe(type.create())
    }
    const first = definition('single_choice').create()
    const second = definition('single_choice').create()
    expect(first.props!.choices).not.toBe(second.props!.choices)
  })

  it.each(['single_choice', 'multiple_choice', 'dropdown'])('%s 有 3 个不重复的选项', (type) => {
    const choices = optionsOf(itemOf(type))
    expect(choices).toEqual([
      { value: '1', label: '选项 1' },
      { value: '2', label: '选项 2' },
      { value: '3', label: '选项 3' },
    ])
  })

  it('矩阵是 2 行 5 列，列带 1 到 5 的分值', () => {
    const item = itemOf('matrix_single')
    expect(values(optionsOf(item, 'rows'))).toEqual(['a', 'b'])
    expect(optionsOf(item, 'columns')).toEqual([
      { value: '1', label: '完全不符合', score: 1 },
      { value: '2', label: '比较不符合', score: 2 },
      { value: '3', label: '一般', score: 3 },
      { value: '4', label: '比较符合', score: 4 },
      { value: '5', label: '完全符合', score: 5 },
    ])
  })

  it('量表和 AI 访谈的默认属性能通过后端的 checkProps', () => {
    expect(itemOf('rating').props).toEqual({ max: 5 })
    expect(itemOf('likert').props).toMatchObject({ levels: 5, minLabel: '完全不同意', maxLabel: '完全同意' })
    const interview = itemOf('ai.interview').props!
    expect(String(interview.goal).trim()).not.toBe('')
    expect(interview).toMatchObject({ maxFollowUps: 2, fallback: 'plain_text' })
  })
})

describe('isAnswered', () => {
  const answered = (type: string, value: unknown) => definition(type).isAnswered(value, itemOf(type))

  it('未作答的值', () => {
    for (const type of ALL_TYPES) {
      expect(answered(type, undefined)).toBe(false)
      expect(answered(type, null)).toBe(false)
    }
  })

  it('空字符串和空白不算答了', () => {
    for (const type of ['short_text', 'multi_line_text', 'ai.interview', 'date', 'single_choice', 'dropdown']) {
      expect(answered(type, '')).toBe(false)
    }
    expect(answered('short_text', '   ')).toBe(false)
    expect(answered('short_text', '有内容')).toBe(true)
  })

  it('空数组不算答了，有元素算答了', () => {
    expect(answered('multiple_choice', [])).toBe(false)
    expect(answered('multiple_choice', ['1'])).toBe(true)
    expect(answered('multiple_choice', [{ value: '1', text: '' }])).toBe(true)
  })

  it('false 算答了', () => {
    expect(answered('yes_no', false)).toBe(true)
    expect(answered('consent', false)).toBe(true)
  })

  it('0 算答了，NaN 不算', () => {
    expect(answered('number', 0)).toBe(true)
    expect(answered('nps', 0)).toBe(true)
    expect(answered('number', Number.NaN)).toBe(false)
  })

  it('单选的两种答案形式', () => {
    expect(answered('single_choice', '3')).toBe(true)
    expect(answered('single_choice', { value: '3', text: '补充' })).toBe(true)
    expect(answered('single_choice', { value: '', text: '补充' })).toBe(false)
  })

  it('矩阵要每一行都答完', () => {
    expect(answered('matrix_single', {})).toBe(false)
    expect(answered('matrix_single', { a: '4' })).toBe(false)
    expect(answered('matrix_single', { a: '4', b: null })).toBe(false)
    expect(answered('matrix_single', { a: '4', b: '2' })).toBe(true)
  })

  it('没有行的矩阵不算答了', () => {
    const item: Item = { id: 'i_1', type: 'matrix_single', title: '空', props: { rows: [] } }
    expect(definition('matrix_single').isAnswered({}, item)).toBe(false)
  })

  it('说明文字永远不算答了', () => {
    expect(answered('note', 'x')).toBe(false)
  })
})

describe('多选的互斥和上限', () => {
  const item: Item = {
    id: 'i_1',
    type: 'multiple_choice',
    title: '多选',
    props: {
      maxSelected: 2,
      choices: [
        { value: 'a', label: 'A' },
        { value: 'b', label: 'B' },
        { value: 'c', label: 'C', allowText: true },
        { value: 'none', label: '都没有', exclusive: true },
      ],
    },
  }
  const choice = (value: string) => optionsOf(item).find((option) => option.value === value)!

  it('选中互斥项清掉其他项', () => {
    expect(toggleOption(item, ['a', 'b'], choice('none'))).toEqual(['none'])
  })

  it('选其他项清掉互斥项', () => {
    expect(toggleOption(item, ['none'], choice('a'))).toEqual(['a'])
  })

  it('再点一次取消，答案按选项定义的顺序', () => {
    expect(toggleOption(item, ['a', 'b'], choice('a'))).toEqual(['b'])
    expect(toggleOption(item, ['b'], choice('a'))).toEqual(['a', 'b'])
  })

  it('允许填写文字的选项变成 { value, text }', () => {
    expect(toggleOption(item, ['a'], choice('c'))).toEqual(['a', { value: 'c', text: '' }])
  })

  it('到上限后禁用未选的普通项，已选项和互斥项不禁用', () => {
    expect(isOptionLimited(item, ['a', 'b'], choice('c'))).toBe(true)
    expect(isOptionLimited(item, ['a', 'b'], choice('a'))).toBe(false)
    expect(isOptionLimited(item, ['a', 'b'], choice('none'))).toBe(false)
    expect(isOptionLimited(item, ['a'], choice('c'))).toBe(false)
  })

  it('选了互斥项时不占名额', () => {
    const one: Item = { ...item, props: { ...item.props, maxSelected: 1 } }
    expect(isOptionLimited(one, ['none'], choice('a'))).toBe(false)
  })
})

describe('显示顺序和矩阵答案', () => {
  const item = itemOf('single_choice')

  it('按 visibleChoices 的顺序，跳过不存在的值', () => {
    expect(values(visibleOptions(item, ['3', 'x', '1']))).toEqual(['3', '1'])
    expect(values(visibleOptions(item))).toEqual(['1', '2', '3'])
  })

  it('写入矩阵的一行，保留其他行，去掉已删除的行', () => {
    const matrix = itemOf('matrix_single')
    expect(setMatrixCell(matrix, { a: '1' }, 'b', '4')).toEqual({ a: '1', b: '4' })
    expect(setMatrixCell(matrix, { a: '1', gone: '2' }, 'a', '5')).toEqual({ a: '5' })
  })
})

describe('选项编辑', () => {
  const base: Choice[] = [
    { value: '1', label: '甲', score: 1 },
    { value: '5', label: '乙', score: 7 },
  ]

  it('新值不重复，会跳过非数字的值', () => {
    expect(nextNumericValue(base)).toBe('6')
    expect(nextNumericValue([{ value: 'other', label: '其他' }])).toBe('1')
    expect(nextNumericValue([])).toBe('1')
  })

  it('矩阵行的新值依次取字母', () => {
    expect(nextRowValue([{ value: 'a', label: '' }, { value: 'c', label: '' }])).toBe('b')
    const full = Array.from({ length: 26 }, (_, i) => ({ value: String.fromCharCode(97 + i), label: '' }))
    expect(nextRowValue(full)).toBe('r27')
  })

  it('分值要么全有要么全无', () => {
    expect(hasScores(base)).toBe(true)
    expect(appendOption(base, '6', '丙').at(-1)).toEqual({ value: '6', label: '丙', score: 8 })
    const plain = withScores(base, false)
    expect(hasScores(plain)).toBe(false)
    expect(plain.every((option) => !('score' in option))).toBe(true)
    expect(withScores(plain, true).map((option) => option.score)).toEqual([1, 2])
    expect(appendOption(plain, '6', '丙').at(-1)).toEqual({ value: '6', label: '丙' })
  })

  it('移动不越界，不改原数组', () => {
    expect(values(moveOption(base, 0, 1))).toEqual(['5', '1'])
    expect(moveOption(base, 0, -1)).toBe(base)
    expect(values(base)).toEqual(['1', '5'])
  })

  it('批量粘贴：同文案保留原属性，新行避开已删除的值，分值保持全有', () => {
    const result = applyBatch(base, '\n乙\r\n  丙  \n\n丁\n')
    expect(result).toEqual([
      { value: '5', label: '乙', score: 7 },
      { value: '6', label: '丙', score: 8 },
      { value: '7', label: '丁', score: 9 },
    ])
  })

  it('批量粘贴：重复的行各占一个选项，值不重复', () => {
    const result = applyBatch([{ value: '1', label: '甲' }], '甲\n甲')
    expect(result).toEqual([
      { value: '1', label: '甲' },
      { value: '2', label: '甲' },
    ])
  })
})

describe('组件渲染', () => {
  it.each(ALL_TYPES)('%s 的 readonly 状态下所有控件都不能操作', async (type) => {
    const html = await render(definition(type).widget, { item: itemOf(type), readonly: true })
    const controls = html.match(/<(button|input|select|textarea)\b[^>]*>/g) ?? []
    if (type !== 'note') expect(controls.length).toBeGreaterThan(0)
    for (const control of controls) expect(control).toMatch(/\sdisabled(=|\s|>)/)
  })

  it.each(ALL_TYPES)('%s 的属性面板能渲染', async (type) => {
    const settings = definition(type).settings
    if (settings) expect(await render(settings, { item: itemOf(type) })).toContain('qs-panel')
  })

  it('选项按 visibleChoices 的顺序显示', async () => {
    const html = await render(definition('single_choice').widget, { item: itemOf('single_choice'), visibleChoices: ['3', '1'] })
    expect(html.indexOf('选项 3')).toBeLessThan(html.indexOf('选项 1'))
    expect(html).not.toContain('选项 2')
  })

  it('答案反映在按钮的 aria-pressed 上', async () => {
    const html = await render(definition('matrix_single').widget, { item: itemOf('matrix_single'), modelValue: { a: '4' } })
    expect(html.match(/aria-pressed="true"/g)).toHaveLength(1)
    expect(html).toMatch(/aria-label="4，比较符合" aria-pressed="true"|aria-pressed="true"[^>]*aria-label="4，比较符合"/)
  })

  it('NPS 有 0 到 10 共 11 个按钮', async () => {
    const html = await render(definition('nps').widget, { item: itemOf('nps') })
    expect(html.match(/<button/g)).toHaveLength(11)
  })

  it('AI 访谈只有文本框，没有假的追问', async () => {
    const html = await render(definition('ai.interview').widget, { item: itemOf('ai.interview') })
    expect(html).toContain('<textarea')
    expect(html).not.toContain('追问')
  })
})
