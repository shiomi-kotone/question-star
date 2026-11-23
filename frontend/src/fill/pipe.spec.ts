import { describe, expect, it } from 'vitest'
import type { Item } from '@/protocol/survey'
import { answerText, pipeItem, pipeText, UNANSWERED } from './pipe'

const grade: Item = { id: 'i1', code: '年级', type: 'single_choice', title: '年级', props: { choices: [{ value: '1', label: '大一' }, { value: '2', label: '大二' }, { value: '9', label: '其他' }] } }
const tools: Item = { id: 'i2', code: '工具', type: 'multiple_choice', title: '工具', props: { choices: [{ value: 'a', label: 'ChatGPT' }, { value: 'b', label: '文心' }] } }
const name: Item = { id: 'i3', code: 'name', type: 'short_text', title: '昵称' }
const used: Item = { id: 'i4', code: '用过', type: 'yes_no', title: '用过吗', props: { yesLabel: '用过', noLabel: '没用过' } }
const matrix: Item = { id: 'i5', code: '依赖', type: 'matrix_single', title: '依赖', props: { rows: [{ value: 'a', label: '先问 AI' }], columns: [{ value: '1', label: '不符合' }, { value: '5', label: '符合' }] } }
const byCode = new Map([grade, tools, name, used, matrix].map((item) => [item.code as string, item]))

describe('答案引用', () => {
  it('各题型的显示文字', () => {
    expect(answerText(grade, '2')).toBe('大二')
    expect(answerText(grade, { value: '9', text: '研究生' })).toBe('其他（研究生）')
    expect(answerText(tools, ['a', 'b'])).toBe('ChatGPT、文心')
    expect(answerText(used, false)).toBe('没用过')
    expect(answerText(matrix, { a: '5' }, 'a')).toBe('符合')
    expect(answerText(name, 12)).toBe('12')
    expect(answerText(name, undefined)).toBe(UNANSWERED)
    expect(answerText(tools, [])).toBe(UNANSWERED)
  })

  it('替换文字里的引用，双大括号还原成字面大括号，不认识的照写', () => {
    const answers = { 年级: '1', name: '小王', 依赖: { a: '1' } }
    expect(pipeText('{name}同学，你是{年级}的学生吗？', byCode, answers)).toBe('小王同学，你是大一的学生吗？')
    expect(pipeText('你说“{依赖.a}”', byCode, answers)).toBe('你说“不符合”')
    expect(pipeText('格式写成 {{变量}}，{没有这题}', byCode, answers)).toBe('格式写成 {变量}，{没有这题}')
    expect(pipeText('没有引用', byCode, answers)).toBe('没有引用')
  })

  it('题目副本：题干、说明、选项都换，原题不动', () => {
    const item: Item = { id: 'q', code: 'q', type: 'single_choice', title: '为什么用{工具}？', description: '你是{年级}', props: { choices: [{ value: '1', label: '因为{工具}好用' }] } }
    const piped = pipeItem(item, byCode, { 工具: ['b'], 年级: '2' })
    expect(piped.title).toBe('为什么用文心？')
    expect(piped.description).toBe('你是大二')
    expect((piped.props?.choices as Array<{ label: string }>)[0]!.label).toBe('因为文心好用')
    expect(item.title).toBe('为什么用{工具}？')
    // 没有大括号时直接返回原对象
    expect(pipeItem(name, byCode, {})).toBe(name)
  })
})

describe('外审第 19、22 条', () => {
  const nickname: Item = { id: 'n1', code: '昵称', type: 'short_text', title: '昵称' }
  const codes = new Map([['昵称', nickname]])

  it('填写者答的双大括号原样保留，模板里的双大括号还原成单个', () => {
    expect(pipeText('你好，{昵称}。格式：{{示例}}', codes, { 昵称: '{{小王}}' })).toBe('你好，{{小王}}。格式：{示例}')
  })

  it('矩阵的行和列文字里的引用也会换掉', () => {
    const matrix: Item = {
      id: 'm1',
      code: '评价',
      type: 'matrix_multiple',
      title: '评价',
      props: { rows: [{ value: 'r', label: '同学{昵称}' }], columns: [{ value: 'a', label: '{昵称}同意' }] },
    }
    const piped = pipeItem(matrix, codes, { 昵称: '小王' })
    expect(piped.props?.rows).toEqual([{ value: 'r', label: '同学小王' }])
    expect(piped.props?.columns).toEqual([{ value: 'a', label: '小王同意' }])
  })
})
