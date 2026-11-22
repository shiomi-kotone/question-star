import { describe, expect, it } from 'vitest'
import type { SurveyDefinition } from '@/protocol/survey'
import { parseExpression, toExpression } from './conditions'
import { History } from './history'
import { addBlock, addItem, blocksInFlowOrder, createDefinition, duplicateItem, moveItem, removeBlock, renameCode } from './operations'

function survey(): SurveyDefinition {
  const definition = createDefinition('测试', 'survey')
  addItem(definition, 'b_1', { type: 'yes_no', title: '用过吗', required: true })
  addItem(definition, 'b_1', { type: 'number', title: '几次' })
  return definition
}

describe('题目操作', () => {
  it('新题的编号和变量名不重复', () => {
    const definition = survey()
    expect(definition.blocks[0].items.map((item) => item.id)).toEqual(['i_1', 'i_2'])
    expect(definition.blocks[0].items.map((item) => item.code)).toEqual(['Q1', 'Q2'])
  })

  it('说明文字没有变量名', () => {
    const definition = survey()
    const note = addItem(definition, 'b_1', { type: 'note', title: '说明' }, undefined, false)
    expect(note.code).toBeUndefined()
  })

  it('复制题目时换新编号并去掉跳转', () => {
    const definition = survey()
    definition.blocks[0].items[0].jumps = [{ when: '{Q1} = true', to: { kind: 'ending', id: 'end_done' } }]
    const copy = duplicateItem(definition, 'i_1')
    expect(copy?.id).toBe('i_3')
    expect(copy?.code).toBe('Q3')
    expect(copy?.jumps).toBeUndefined()
    expect(definition.blocks[0].items.map((item) => item.id)).toEqual(['i_1', 'i_3', 'i_2'])
  })

  it('可以跨题组移动', () => {
    const definition = survey()
    const block = addBlock(definition, '第二页')
    moveItem(definition, 'i_1', block.id, 0)
    expect(definition.blocks[0].items.map((item) => item.id)).toEqual(['i_2'])
    expect(block.items.map((item) => item.id)).toEqual(['i_1'])
  })
})

describe('题组和流程', () => {
  it('新题组插在结束节点之前', () => {
    const definition = survey()
    addBlock(definition, '第二页')
    expect(definition.flow.map((node) => node.type)).toEqual(['block', 'block', 'end'])
  })

  it('删除题组时同步清理流程里的嵌套引用', () => {
    const definition = survey()
    const inner = addBlock(definition, '分支页')
    definition.flow = [
      { type: 'block', block: 'b_1' },
      { type: 'branch', id: 'f1', when: '{Q1} = true', then: [{ type: 'block', block: inner.id }] },
      { type: 'end', ending: 'end_done' },
    ]
    removeBlock(definition, inner.id)
    expect(JSON.stringify(definition.flow)).not.toContain(inner.id)
  })

  it('按流程顺序列出题组', () => {
    const definition = survey()
    const second = addBlock(definition, '第二页')
    definition.flow = [{ type: 'block', block: second.id }, { type: 'block', block: 'b_1' }, { type: 'end', ending: 'end_done' }]
    expect(blocksInFlowOrder(definition).map((block) => block.id)).toEqual([second.id, 'b_1'])
  })
})

describe('改变量名', () => {
  it('同步修改所有表达式，包括矩阵的行', () => {
    const definition = survey()
    definition.blocks[0].items[1].visibleIf = '{Q1} = true and {Q10} = 1'
    definition.variables = [{ name: '得分', type: 'number', expr: 'avg({Q1.a}, {Q2})' }]
    definition.flow.splice(1, 0, { type: 'branch', id: 'f1', when: '{Q1} = true', then: [{ type: 'set', id: 's1', name: 'x', value: '{Q1}' }] })
    renameCode(definition, 'Q1', '用过')
    expect(definition.blocks[0].items[0].code).toBe('用过')
    expect(definition.blocks[0].items[1].visibleIf).toBe('{用过} = true and {Q10} = 1')
    expect(definition.variables[0].expr).toBe('avg({用过.a}, {Q2})')
    expect(JSON.stringify(definition.flow)).toContain('{用过} = true')
    expect(JSON.stringify(definition.flow)).toContain('"value":"{用过}"')
  })
})

describe('撤销重做', () => {
  it('撤销和重做互相恢复', () => {
    const history = new History()
    history.record('a')
    expect(history.undo('b')).toBe('a')
    expect(history.redo('a')).toBe('b')
  })

  it('短时间内相同的合并键算一步', () => {
    let time = 0
    const history = new History(100, 800, () => time)
    history.record('a', 'title')
    time = 100
    history.record('ab', 'title')
    expect(history.undo('abc')).toBe('a')
    expect(history.canUndo).toBe(false)
  })

  it('超过合并时间后算新的一步', () => {
    let time = 0
    const history = new History(100, 800, () => time)
    history.record('a', 'title')
    time = 900
    history.record('ab', 'title')
    expect(history.undo('abc')).toBe('ab')
    expect(history.undo('ab')).toBe('a')
  })

  it('新的修改会清空重做', () => {
    const history = new History()
    history.record('a')
    history.undo('b')
    history.record('a')
    expect(history.canRedo).toBe(false)
  })
})

describe('条件构建器', () => {
  const definition = survey()
  definition.blocks[0].items.push({ id: 'i_3', code: '年级', type: 'single_choice', title: '年级', props: { choices: [] } })
  definition.blocks[0].items.push({ id: 'i_4', code: '场景', type: 'multiple_choice', title: '场景', props: { choices: [] } })

  it('按题型决定值的写法', () => {
    expect(toExpression({ join: 'and', rows: [{ code: 'Q1', operator: '=', value: 'true' }] }, definition)).toBe('{Q1} = true')
    expect(toExpression({ join: 'and', rows: [{ code: 'Q2', operator: '>=', value: '3' }] }, definition)).toBe('{Q2} >= 3')
    expect(toExpression({ join: 'and', rows: [{ code: '年级', operator: '=', value: '3' }] }, definition)).toBe('{年级} = "3"')
    expect(toExpression({ join: 'and', rows: [{ code: '场景', operator: 'contains', value: 'code' }] }, definition)).toBe('contains({场景}, "code")')
  })

  it('多行用连接词拼接，文本里的引号要转义', () => {
    const group = { join: 'or' as const, rows: [{ code: '年级', operator: 'in' as const, value: '3，4' }, { code: '年级', operator: '=' as const, value: 'a"b' }] }
    expect(toExpression(group, definition)).toBe('{年级} in ["3", "4"] or {年级} = "a\\"b"')
  })

  it('能把简单表达式还原成条件行', () => {
    expect(parseExpression('{Q2} >= 3 and not isEmpty({年级})')).toEqual({
      join: 'and',
      rows: [
        { code: 'Q2', operator: '>=', value: '3' },
        { code: '年级', operator: 'notEmpty', value: '' },
      ],
    })
    expect(parseExpression('contains({场景}, "code") or {年级} in ["3", "4"]')).toEqual({
      join: 'or',
      rows: [
        { code: '场景', operator: 'contains', value: 'code' },
        { code: '年级', operator: 'in', value: '3, 4' },
      ],
    })
  })

  it('字符串里的 and 不会被当成连接词', () => {
    expect(parseExpression('{年级} = "a and b"')).toEqual({ join: 'and', rows: [{ code: '年级', operator: '=', value: 'a and b' }] })
  })

  it('复杂表达式返回空，界面退回文本编辑', () => {
    expect(parseExpression('{Q2} > 1 and {Q2} < 5 or {Q1} = true')).toBeNull()
    expect(parseExpression('avg({Q2}, 1) > 3')).toBeNull()
  })
})
