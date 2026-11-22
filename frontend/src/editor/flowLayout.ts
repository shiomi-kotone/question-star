import type { FlowNode, SurveyDefinition } from '@/protocol/survey'
import { describeCondition } from './conditions'
import { flowNodeId } from './flowOperations'

export const NODE_WIDTH = 200
export const NODE_HEIGHT = 64
const GAP_X = 40
const GAP_Y = 44

export type FlowNodeKind = 'block' | 'branch' | 'randomizer' | 'set' | 'end'

export interface FlowGraphNode {
  id: string
  kind: FlowNodeKind
  caption: string
  title: string
  x: number
  y: number
}

export interface FlowGraphEdge {
  id: string
  source: string
  target: string
  label?: string
  /** 题目上的跳转用虚线，和流程本身区分开。 */
  dashed?: boolean
}

export interface FlowGraph {
  nodes: FlowGraphNode[]
  edges: FlowGraphEdge[]
  width: number
  height: number
}

interface Exit {
  from: string
  label?: string
}

interface Placed {
  entry: string | null
  exits: Exit[]
  bottom: number
}

const balanceLabels: Record<string, string> = { even: '均衡分配', weighted: '按权重', random: '完全随机' }

/** 把流程树排成自上而下的布局，分支和分组的各路并排。 */
export function layoutFlow(definition: SurveyDefinition): FlowGraph {
  const nodes: FlowGraphNode[] = []
  const edges: FlowGraphEdge[] = []
  const placedEndings = new Set<string>()

  function widthOfList(list: FlowNode[]): number {
    return list.reduce((largest, node) => Math.max(largest, widthOf(node)), NODE_WIDTH)
  }

  function widthOf(node: FlowNode): number {
    if (node.type === 'branch') {
      return widthOfList(node.then) + GAP_X + (node.else ? widthOfList(node.else) : NODE_WIDTH)
    }
    if (node.type === 'randomizer') {
      return node.arms.reduce((total, arm) => total + widthOfList(arm.flow), GAP_X * (node.arms.length - 1))
    }
    return NODE_WIDTH
  }

  function connect(exits: Exit[], target: string) {
    for (const exit of exits) {
      edges.push({ id: `${exit.from}->${target}:${edges.length}`, source: exit.from, target, label: exit.label })
    }
  }

  function add(node: FlowGraphNode) {
    nodes.push(node)
  }

  function placeList(list: FlowNode[], left: number, width: number, top: number): Placed {
    let entry: string | null = null
    let exits: Exit[] = []
    let y = top
    let first = true
    for (const node of list) {
      const placed = place(node, left, width, y)
      if (first) {
        entry = placed.entry
        first = false
      }
      if (placed.entry) connect(exits, placed.entry)
      exits = placed.exits
      y = placed.bottom + GAP_Y
    }
    return { entry, exits, bottom: Math.max(top, y - GAP_Y) }
  }

  function place(node: FlowNode, left: number, width: number, top: number): Placed {
    const x = left + (width - NODE_WIDTH) / 2
    const id = flowNodeId(node)
    switch (node.type) {
      case 'block': {
        const block = definition.blocks.find((candidate) => candidate.id === node.block)
        add({ id, kind: 'block', caption: `题组 · ${block?.items.length ?? 0} 题`, title: block?.title || node.block, x, y: top })
        return { entry: id, exits: [{ from: id }], bottom: top + NODE_HEIGHT }
      }
      case 'set':
        add({ id, kind: 'set', caption: '赋值', title: node.name, x, y: top })
        return { entry: id, exits: [{ from: id }], bottom: top + NODE_HEIGHT }
      case 'end': {
        if (!placedEndings.has(node.ending)) {
          placedEndings.add(node.ending)
          const ending = definition.endings.find((candidate) => candidate.id === node.ending)
          add({ id, kind: 'end', caption: '结束页', title: ending?.title ?? node.ending, x, y: top })
        }
        return { entry: id, exits: [], bottom: top + NODE_HEIGHT }
      }
      case 'branch':
        return placeBranch(node, id, x, left, top)
      case 'randomizer':
        return placeRandomizer(node, id, x, left, top)
    }
  }

  function placeBranch(node: Extract<FlowNode, { type: 'branch' }>, id: string, x: number, left: number, top: number): Placed {
    add({ id, kind: 'branch', caption: '分支', title: describeCondition(node.when, definition), x, y: top })
    const childTop = top + NODE_HEIGHT + GAP_Y
    const thenWidth = widthOfList(node.then)
    const then = placeList(node.then, left, thenWidth, childTop)
    if (then.entry) connect([{ from: id, label: '是' }], then.entry)
    const exits = [...then.exits]
    let bottom = then.bottom
    if (node.else) {
      const otherwise = placeList(node.else, left + thenWidth + GAP_X, widthOfList(node.else), childTop)
      if (otherwise.entry) connect([{ from: id, label: '否' }], otherwise.entry)
      exits.push(...otherwise.exits)
      bottom = Math.max(bottom, otherwise.bottom)
    } else {
      exits.push({ from: id, label: '否' })
    }
    return { entry: id, exits, bottom }
  }

  function placeRandomizer(node: Extract<FlowNode, { type: 'randomizer' }>, id: string, x: number, left: number, top: number): Placed {
    const mode = node.mode === 'assign' ? `随机分组 · ${balanceLabels[node.balance ?? 'even']}` : '随机顺序'
    add({ id, kind: 'randomizer', caption: mode, title: node.saveAs ?? node.id, x, y: top })
    const childTop = top + NODE_HEIGHT + GAP_Y
    let cursor = left
    let bottom = childTop
    const exits: Exit[] = []
    for (const arm of node.arms) {
      const armWidth = widthOfList(arm.flow)
      const placed = placeList(arm.flow, cursor, armWidth, childTop)
      if (placed.entry) connect([{ from: id, label: arm.label }], placed.entry)
      exits.push(...placed.exits)
      bottom = Math.max(bottom, placed.bottom)
      cursor += armWidth + GAP_X
    }
    return { entry: id, exits, bottom }
  }

  const totalWidth = widthOfList(definition.flow)
  const main = placeList(definition.flow, 0, totalWidth, 0)

  placeJumps(definition, nodes, edges, placedEndings, totalWidth)
  void main

  const height = nodes.reduce((largest, node) => Math.max(largest, node.y + NODE_HEIGHT), 0)
  const width = nodes.reduce((largest, node) => Math.max(largest, node.x + NODE_WIDTH), 0)
  return { nodes, edges, width, height }
}

/** 题目上的跳转画成虚线。只被跳转用到的结束页放在流程右侧。 */
function placeJumps(definition: SurveyDefinition, nodes: FlowGraphNode[], edges: FlowGraphEdge[], placedEndings: Set<string>, totalWidth: number) {
  let sideY = 0
  for (const block of definition.blocks) {
    for (const item of block.items) {
      for (const jump of item.jumps ?? []) {
        const source = `block:${block.id}`
        if (!nodes.some((node) => node.id === source)) continue
        let target: string
        if (jump.to.kind === 'item') {
          const owner = definition.blocks.find((candidate) => candidate.items.some((entry) => entry.id === jump.to.id))
          if (!owner || owner.id === block.id) continue
          target = `block:${owner.id}`
        } else {
          target = `${jump.to.kind}:${jump.to.id}`
        }
        if (jump.to.kind === 'ending' && !placedEndings.has(jump.to.id)) {
          placedEndings.add(jump.to.id)
          const ending = definition.endings.find((candidate) => candidate.id === jump.to.id)
          nodes.push({ id: target, kind: 'end', caption: '结束页', title: ending?.title ?? jump.to.id, x: totalWidth + GAP_X * 2, y: sideY })
          sideY += NODE_HEIGHT + GAP_Y
        }
        if (nodes.some((node) => node.id === target)) {
          edges.push({ id: `jump:${item.id}:${target}:${edges.length}`, source, target, label: describeCondition(jump.when, definition), dashed: true })
        }
      }
    }
  }
}
