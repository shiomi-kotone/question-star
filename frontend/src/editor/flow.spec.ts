import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import type { SurveyDefinition } from '@/protocol/survey'
import { describeCondition } from './conditions'
import { addArm, addElseBranch, isEndingUsed, removeArm, unwrap, wrapInBranch, wrapInRandomizer, moveInFlow } from './flowOperations'
import { layoutFlow, NODE_WIDTH } from './flowLayout'
import { addBlock, addItem, createDefinition } from './operations'

function sample(): SurveyDefinition {
  return JSON.parse(readFileSync('../protocol/samples/survey-ai-study.json', 'utf8'))
}

function twoPages(): SurveyDefinition {
  const definition = createDefinition('测试', 'survey')
  addItem(definition, 'b_1', { type: 'yes_no', title: '用过吗', required: true })
  addBlock(definition, '第二页')
  return definition
}

describe('流程布局', () => {
  it('样例问卷的每个题组和结束页都有节点', () => {
    const graph = layoutFlow(sample())
    const ids = graph.nodes.map((node) => node.id)
    for (const id of ['block:b_consent', 'block:b_profile', 'branch:f_used', 'randomizer:f_group', 'block:b_frame_a', 'block:b_frame_b', 'block:b_usage', 'block:b_reason', 'block:b_end', 'ending:end_done', 'ending:end_declined']) {
      expect(ids).toContain(id)
    }
    expect(new Set(ids).size).toBe(ids.length)
  })

  it('分支的两侧都汇合到后面的题组', () => {
    const edges = layoutFlow(sample()).edges
    const into = (target: string) => edges.filter((edge) => edge.target === target).map((edge) => edge.source)
    expect(into('block:b_usage').sort()).toEqual(['block:b_frame_a', 'block:b_frame_b'])
    expect(into('block:b_end').sort()).toEqual(['block:b_reason', 'block:b_usage'])
  })

  it('分支和分组的出边带标签，跳转是虚线', () => {
    const edges = layoutFlow(sample()).edges
    expect(edges.find((edge) => edge.source === 'branch:f_used' && edge.target === 'randomizer:f_group')?.label).toBe('是')
    expect(edges.find((edge) => edge.source === 'branch:f_used' && edge.target === 'block:b_reason')?.label).toBe('否')
    expect(edges.find((edge) => edge.source === 'randomizer:f_group' && edge.target === 'block:b_frame_a')?.label).toBe('正向表述')
    const jump = edges.find((edge) => edge.target === 'ending:end_declined')
    expect(jump?.source).toBe('block:b_consent')
    expect(jump?.dashed).toBe(true)
  })

  it('同一层的节点不重叠', () => {
    const graph = layoutFlow(sample())
    for (const a of graph.nodes) {
      for (const b of graph.nodes) {
        if (a !== b && a.y === b.y) expect(Math.abs(a.x - b.x)).toBeGreaterThanOrEqual(NODE_WIDTH)
      }
    }
  })
})

describe('流程修改', () => {
  it('把题组包进分支时默认引用前面的题', () => {
    const definition = twoPages()
    wrapInBranch(definition, 'block:b_2')
    expect(definition.flow[1]).toMatchObject({ type: 'branch', when: 'not isEmpty({Q1})', then: [{ type: 'block', block: 'b_2' }] })
  })

  it('随机分组会新建一个题组作为另一组，且只出现一次', () => {
    const definition = twoPages()
    wrapInRandomizer(definition, 'block:b_2')
    const node = definition.flow[1]
    expect(node.type).toBe('randomizer')
    expect(definition.blocks).toHaveLength(3)
    const text = JSON.stringify(definition.flow)
    expect(text.match(/"block":"b_3"/g)).toHaveLength(1)
    expect(definition.flow).toHaveLength(3)
  })

  it('解除分组后内容放回原位', () => {
    const definition = twoPages()
    wrapInRandomizer(definition, 'block:b_2')
    const id = (definition.flow[1] as { id: string }).id
    unwrap(definition, `randomizer:${id}`)
    expect(definition.flow.map((node) => node.type)).toEqual(['block', 'block', 'block', 'end'])
  })

  it('否则分支只能加一次', () => {
    const definition = twoPages()
    wrapInBranch(definition, 'block:b_2')
    const id = (definition.flow[1] as { id: string }).id
    addElseBranch(definition, `branch:${id}`)
    addElseBranch(definition, `branch:${id}`)
    expect(definition.blocks).toHaveLength(3)
    expect(definition.flow).toHaveLength(3)
  })

  it('分组至少保留两个，删除时清掉空题组', () => {
    const definition = twoPages()
    wrapInRandomizer(definition, 'block:b_2')
    const id = `randomizer:${(definition.flow[1] as { id: string }).id}`
    addArm(definition, id)
    expect(definition.blocks).toHaveLength(4)
    removeArm(definition, id, 'C')
    expect(definition.blocks).toHaveLength(3)
    removeArm(definition, id, 'B')
    expect((definition.flow[1] as { arms: unknown[] }).arms).toHaveLength(2)
  })

  it('同层移动，超出范围时不动', () => {
    const definition = twoPages()
    moveInFlow(definition, 'block:b_2', -1)
    expect(definition.flow[0]).toEqual({ type: 'block', block: 'b_2' })
    moveInFlow(definition, 'block:b_2', -1)
    expect(definition.flow[0]).toEqual({ type: 'block', block: 'b_2' })
  })

  it('被流程或跳转引用的结束页算在用', () => {
    const definition = sample()
    expect(isEndingUsed(definition, 'end_done')).toBe(true)
    expect(isEndingUsed(definition, 'end_declined')).toBe(true)
    expect(isEndingUsed(definition, 'end_none')).toBe(false)
  })
})

describe('条件翻译', () => {
  it('选项显示文案，真假值显示是否', () => {
    const definition = sample()
    expect(describeCondition('{用过AI} = true', definition)).toBe('用过AI等于是')
    expect(describeCondition('{年级} in ["3", "4"]', definition)).toBe('年级是其中之一大三、大四')
  })

  it('翻译不了时返回原文', () => {
    expect(describeCondition('avg({a}, 1) > 3', sample())).toBe('avg({a}, 1) > 3')
  })
})
