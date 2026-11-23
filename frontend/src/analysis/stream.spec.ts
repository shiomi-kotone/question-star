import { describe, expect, it } from 'vitest'
import type { StreamNode, SurveyStream } from '@/api/stream'
import type { FlowGraph } from '@/editor/flowLayout'
import type { SurveyDefinition } from '@/protocol/survey'
import { blockFunnel, completionRate, dropPoints, edgeWidth, matchEdges, ratio, topDropBlock, topDropItem } from './stream'

function node(kind: StreamNode['kind'], patch: Partial<StreamNode> = {}): StreamNode {
  return { kind, passed: 0, entered: 0, skipped: 0, arrived: 0, left: 0, active: 0, ...patch }
}

const definition = {
  protocolVersion: '1.0',
  meta: { title: '测试', kind: 'general', language: 'zh-CN' },
  settings: {},
  blocks: [
    { id: 'b1', title: '第一页', items: [{ id: 'q1', type: 'short_text', title: '题一' }, { id: 'q2', type: 'short_text', title: '题二' }] },
    { id: 'b2', title: '第二页', items: [{ id: 'q3', type: 'short_text', title: '题三' }] },
  ],
  flow: [{ type: 'block', block: 'b1' }, { type: 'block', block: 'b2' }, { type: 'end', ending: 'end_ok' }],
  endings: [{ id: 'end_ok', title: '结束' }],
} as unknown as SurveyDefinition

// b1 进入 20 人，q1 看到 20 走 2，q2 看到 18 走 6；b2 进入 12 人，q3 看到 12 走 1，答完没提交 3。
const stream: SurveyStream = {
  versionId: 1,
  versionNumber: 1,
  definition,
  totals: { started: 20, completed: 8, declined: 0, screened: 0, dropped: 12, active: 0, mismatch: 0 },
  nodes: {
    'block:b1': node('block', { passed: 20, entered: 20, left: 8 }),
    'block:b2': node('block', { passed: 12, entered: 12, left: 4 }),
    'ending:end_ok': node('end', { passed: 8, arrived: 8 }),
  },
  items: {
    q1: { block: 'b1', shown: 20, left: 2 },
    q2: { block: 'b1', shown: 18, left: 6 },
    q3: { block: 'b2', shown: 12, left: 1 },
  },
  blockExits: { b1: 0, b2: 3 },
  transitions: [],
  activeWindowMinutes: 30,
}

describe('线宽', () => {
  it('按人数占最大值的平方根加粗', () => {
    // 1.5 + 10 × √(4/16) = 6.5；最大的边 1.5 + 10 = 11.5。
    expect(edgeWidth(4, 16)).toBeCloseTo(6.5)
    expect(edgeWidth(16, 16)).toBeCloseTo(11.5)
  })

  it('0 人或没有数据时用最细的线', () => {
    expect(edgeWidth(0, 16)).toBe(1.5)
    expect(edgeWidth(0, 0)).toBe(1.5)
  })
})

describe('流向对边', () => {
  const graph: FlowGraph = {
    nodes: [],
    width: 0,
    height: 0,
    edges: [
      { id: 'e1', source: 'block:b1', target: 'block:b2' },
      { id: 'e2', source: 'block:b2', target: 'ending:end_ok' },
      { id: 'j1', source: 'block:b1', target: 'block:b2', dashed: true },
      { id: 'j2', source: 'block:b1', target: 'block:b2', dashed: true },
    ],
  }

  it('实线对 flow、虚线对 jump，重复的虚线只留一条', () => {
    const { edges, unmatched } = matchEdges(graph, [
      { from: 'block:b1', to: 'block:b2', via: 'flow', count: 9 },
      { from: 'block:b1', to: 'block:b2', via: 'jump', count: 4 },
      { from: 'block:b2', to: 'ending:end_ok', via: 'flow', count: 1 },
      { from: 'block:bx', to: 'block:by', via: 'flow', count: 2 },
    ])

    expect(edges.map((edge) => [edge.id, edge.count])).toEqual([
      ['e1', 9],
      ['e2', 1],
      ['j1', 4],
    ])
    // 最大 9 人：1.5 + 10 × √(4/9) = 1.5 + 20/3。
    expect(edges[2].width).toBeCloseTo(1.5 + 20 / 3)
    expect(edges[0].width).toBeCloseTo(11.5)
    expect(unmatched).toEqual([{ from: 'block:bx', to: 'block:by', via: 'flow', count: 2 }])
  })

  it('跳转不会算到同起止的实线上', () => {
    const { edges } = matchEdges(graph, [{ from: 'block:b2', to: 'ending:end_ok', via: 'jump', count: 5 }])

    expect(edges.every((edge) => edge.count === 0)).toBe(true)
  })
})

describe('流失点', () => {
  it('按人数从多到少排，答完没提交也算一个点', () => {
    const points = dropPoints(definition, stream)

    expect(points.map((point) => [point.kind, point.itemId, point.left, point.base])).toEqual([
      ['item', 'q2', 6, 18],
      ['afterLast', null, 3, 12],
      ['item', 'q1', 2, 20],
      ['item', 'q3', 1, 12],
    ])
    // 6 / 18 = 33.3%，3 / 12 = 25%。
    expect(points[0].ratio).toBeCloseTo(100 / 3)
    expect(points[1].ratio).toBe(25)
  })

  it('流失最多的题组按占进入人数算比例', () => {
    // b1 走 8 人 / 进入 20 = 40%。
    expect(topDropBlock(definition, stream)).toEqual({ blockId: 'b1', title: '第一页', left: 8, entered: 20, ratio: 40 })
    expect(topDropItem(definition, stream)?.itemId).toBe('q2')
  })

  it('人数相同时比例高的排在前面', () => {
    // q1 走 3 / 看到 20 = 15%，q3 走 3 / 看到 12 = 25%；b1 走 3 / 进入 20，b2 走 3 / 进入 12。
    const tied: SurveyStream = {
      ...stream,
      nodes: {
        'block:b1': node('block', { passed: 20, entered: 20, left: 3 }),
        'block:b2': node('block', { passed: 12, entered: 12, left: 3 }),
      },
      items: {
        q1: { block: 'b1', shown: 20, left: 3 },
        q2: { block: 'b1', shown: 17, left: 0 },
        q3: { block: 'b2', shown: 12, left: 3 },
      },
      blockExits: {},
    }

    expect(dropPoints(definition, tied).map((point) => point.itemId)).toEqual(['q3', 'q1'])
    expect(topDropItem(definition, tied)?.itemId).toBe('q3')
    expect(topDropBlock(definition, tied)?.blockId).toBe('b2')
  })

  it('没有流失时没有提示', () => {
    const calm = { ...stream, nodes: { 'block:b1': node('block', { entered: 3 }) }, items: {}, blockExits: {} }

    expect(topDropBlock(definition, calm)).toBeNull()
    expect(topDropItem(definition, calm)).toBeNull()
    expect(dropPoints(definition, calm)).toEqual([])
  })
})

describe('题组漏斗', () => {
  it('列出每道题的看到、离开和比例', () => {
    const funnel = blockFunnel(definition, stream, 'b2')

    expect(funnel).toMatchObject({ blockId: 'b2', title: '第二页', entered: 12, left: 4, afterLast: 3 })
    // 1 / 12 = 8.33%。
    expect(funnel?.rows).toMatchObject([{ id: 'q3', title: '题三', shown: 12, left: 1 }])
    expect(funnel?.rows[0].ratio).toBeCloseTo(100 / 12)
    expect(blockFunnel(definition, stream, 'nope')).toBeNull()
  })
})

describe('比例', () => {
  it('完成率是完成占开始', () => {
    // 8 / 20 = 40%。
    expect(completionRate(stream)).toBe(40)
    expect(ratio(1, 0)).toBeNull()
  })
})
