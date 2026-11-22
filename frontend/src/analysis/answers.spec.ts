import { describe, expect, it } from 'vitest'
import type { Item, SurveyDefinition } from '@/protocol/survey'
import { blockLabel, buildAnswerList, describeAssignments, endingLabel, formatAnswer, rawAnswerList } from './answers'

const choice: Item = {
  id: 'i1',
  code: 'grade',
  type: 'single_choice',
  title: '年级',
  props: {
    choices: [
      { value: '1', label: '大一' },
      { value: 'other', label: '其他', allowText: true },
    ],
  },
}

const matrix: Item = {
  id: 'i2',
  code: 'm',
  type: 'matrix_single',
  title: '矩阵',
  props: {
    rows: [
      { value: 'a', label: '第一行' },
      { value: 'b', label: '第二行' },
    ],
    columns: [
      { value: '1', label: '不符合' },
      { value: '2', label: '符合' },
    ],
  },
}

const definition: SurveyDefinition = {
  protocolVersion: '1.0',
  meta: { title: 't', kind: 'survey', language: 'zh-CN' },
  blocks: [
    { id: 'b2', title: '第二部分', items: [matrix] },
    { id: 'b1', title: '第一部分', items: [choice] },
    { id: 'b3', items: [{ id: 'i3', code: 'skip', type: 'short_text', title: '没走到' }] },
  ],
  flow: [
    { type: 'block', block: 'b1' },
    {
      type: 'randomizer',
      id: 'r1',
      mode: 'assign',
      saveAs: 'group',
      arms: [
        { value: 'a', label: 'A 组', flow: [{ type: 'block', block: 'b2' }] },
        { value: 'b', label: 'B 组', flow: [{ type: 'block', block: 'b3' }] },
      ],
    },
    { type: 'end', ending: 'done' },
  ],
  endings: [{ id: 'done', title: '感谢参与' }],
}

describe('答案显示', () => {
  it('选项显示名称，带补充文字', () => {
    expect(formatAnswer(choice, '1')).toEqual({ kind: 'text', text: '大一' })
    expect(formatAnswer(choice, { value: 'other', text: '进修' })).toEqual({ kind: 'text', text: '其他（进修）' })
  })

  it('定义里没有的选项显示原值', () => {
    expect(formatAnswer(choice, '9')).toEqual({ kind: 'text', text: '9' })
  })

  it('多选用顿号连接', () => {
    expect(formatAnswer({ ...choice, type: 'multiple_choice' }, ['1', { value: 'other', text: 'x' }])).toEqual({ kind: 'text', text: '大一、其他（x）' })
  })

  it('是否和知情同意显示文字，false 不算没答', () => {
    expect(formatAnswer({ id: 'y', type: 'yes_no', title: '', props: { yesLabel: '有', noLabel: '没有' } }, false)).toEqual({ kind: 'text', text: '没有' })
    expect(formatAnswer({ id: 'c', type: 'consent', title: '' }, true)).toEqual({ kind: 'text', text: '同意' })
  })

  it('量表题带满分，0 分不算没答', () => {
    expect(formatAnswer({ id: 'n', type: 'nps', title: '' }, 0)).toEqual({ kind: 'text', text: '0 / 10' })
    expect(formatAnswer({ id: 'r', type: 'rating', title: '', props: { max: 7 } }, 4)).toEqual({ kind: 'text', text: '4 / 7' })
    expect(formatAnswer({ id: 'l', type: 'likert', title: '', props: { levels: 7 } }, 6)).toEqual({ kind: 'text', text: '6 / 7' })
  })

  it('矩阵逐行显示列名', () => {
    expect(formatAnswer(matrix, { a: '2' })).toEqual({
      kind: 'rows',
      rows: [
        { label: '第一行', value: '符合' },
        { label: '第二行', value: '未作答' },
      ],
    })
  })

  it('空答案', () => {
    expect(formatAnswer(choice, undefined)).toEqual({ kind: 'empty' })
    expect(formatAnswer(choice, '')).toEqual({ kind: 'empty' })
    expect(formatAnswer(matrix, {})).toEqual({ kind: 'empty' })
  })
})

describe('答案列表', () => {
  it('按流程顺序，走过但没答的显示未作答，没走过的不显示', () => {
    const list = buildAnswerList(definition, { grade: '1' }, ['b1', 'b2'])
    expect(list.map((entry) => entry.code)).toEqual(['grade', 'm'])
    expect(list[1].view).toEqual({ kind: 'empty' })
  })

  it('定义里找不到的答案放在最后，不丢数据', () => {
    const list = buildAnswerList(definition, { old: [1, 2], grade: '1' }, ['b1'])
    expect(list.at(-1)).toMatchObject({ code: 'old', orphan: true, view: { kind: 'text', text: '[1,2]' } })
  })

  it('取不到定义时列出原始值', () => {
    expect(rawAnswerList({ a: 1, b: null }).map((entry) => entry.code)).toEqual(['a'])
  })
})

describe('路径和分组', () => {
  it('分组显示名称，嵌套和顺序都能处理', () => {
    expect(describeAssignments(definition, { r1: 'b' })).toEqual([{ key: 'r1', name: 'group', value: 'B 组' }])
    expect(describeAssignments(definition, { r1: ['b', 'a'] })[0].value).toBe('B 组 → A 组')
    expect(describeAssignments(null, { r1: 'b' })).toEqual([{ key: 'r1', name: 'r1', value: 'b' }])
  })

  it('题组和结束页显示标题，没有标题时显示编号', () => {
    expect(blockLabel(definition, 'b1')).toBe('第一部分')
    expect(blockLabel(definition, 'b3')).toBe('b3')
    expect(endingLabel(definition, 'done')).toBe('感谢参与')
    expect(endingLabel(definition, null)).toBeNull()
  })
})
