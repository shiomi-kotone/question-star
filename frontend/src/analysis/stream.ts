/** 水流图（ANA-18、ANA-11）的页面逻辑：流向对到流程图的边、算线宽、找流失最多的地方。 */
import type { StreamTransition, SurveyStream } from '@/api/stream'
import type { FlowGraph, FlowGraphEdge } from '@/editor/flowLayout'
import type { SurveyDefinition } from '@/protocol/survey'

export interface StreamEdge extends FlowGraphEdge {
  count: number
  width: number
}

export interface MatchedEdges {
  edges: StreamEdge[]
  /** 流程图上没有对应边的流向，例如随机顺序分组的组间流转。 */
  unmatched: StreamTransition[]
}

const MIN_WIDTH = 1.5
const EXTRA_WIDTH = 10

/** 线宽 = 1.5 + 10 × √(人数 / 最大人数)。面积感随人数增长，最细的边也看得见。 */
export function edgeWidth(count: number, max: number): number {
  if (max <= 0 || count <= 0) return MIN_WIDTH
  return MIN_WIDTH + EXTRA_WIDTH * Math.sqrt(Math.min(count, max) / max)
}

/** 比例按 0～100 的百分数给出，分母为 0 时没有比例。 */
export function ratio(part: number, whole: number): number | null {
  return whole > 0 ? (part / whole) * 100 : null
}

function edgeKey(source: string, target: string, dashed: boolean): string {
  return `${dashed ? 'jump' : 'flow'}|${source}|${target}`
}

/**
 * 实线边对 via = flow，虚线边对 via = jump，按 source、target 对上。
 * 两道题跳到同一个地方时布局里有两条一样的虚线，只保留第一条，人数不重复画。
 */
export function matchEdges(graph: FlowGraph, transitions: StreamTransition[]): MatchedEdges {
  const counts = new Map<string, number>()
  for (const transition of transitions) {
    const key = edgeKey(transition.from, transition.to, transition.via === 'jump')
    counts.set(key, (counts.get(key) ?? 0) + transition.count)
  }
  const seen = new Set<string>()
  const kept: FlowGraphEdge[] = []
  for (const edge of graph.edges) {
    const key = edgeKey(edge.source, edge.target, Boolean(edge.dashed))
    if (seen.has(key)) continue
    seen.add(key)
    kept.push(edge)
  }
  const matchedCount = (edge: FlowGraphEdge) => counts.get(edgeKey(edge.source, edge.target, Boolean(edge.dashed))) ?? 0
  const max = kept.reduce((largest, edge) => Math.max(largest, matchedCount(edge)), 0)
  const edges = kept.map((edge) => {
    const count = matchedCount(edge)
    return { ...edge, count, width: edgeWidth(count, max) }
  })
  const unmatched = transitions.filter((transition) => !seen.has(edgeKey(transition.from, transition.to, transition.via === 'jump')))
  return { edges, unmatched }
}

export interface DropPoint {
  kind: 'item' | 'afterLast'
  blockId: string
  blockTitle: string
  /** kind = item 时是题目 id。 */
  itemId: string | null
  title: string
  left: number
  /** 分母：题目是看到的人数，“答完没提交”是进入题组的人数。 */
  base: number
  /** 百分数。 */
  ratio: number | null
}

function blockTitle(definition: SurveyDefinition, blockId: string): string {
  return definition.blocks.find((block) => block.id === blockId)?.title || blockId
}

/** 所有流失点，人数多的在前，人数相同按问卷顺序。 */
export function dropPoints(definition: SurveyDefinition, stream: SurveyStream): DropPoint[] {
  const points: DropPoint[] = []
  for (const block of definition.blocks) {
    const title = blockTitle(definition, block.id)
    for (const item of block.items) {
      const stat = stream.items[item.id]
      if (stat && stat.left > 0) {
        points.push({ kind: 'item', blockId: block.id, blockTitle: title, itemId: item.id, title: item.title, left: stat.left, base: stat.shown, ratio: ratio(stat.left, stat.shown) })
      }
    }
    const afterLast = stream.blockExits[block.id] ?? 0
    if (afterLast > 0) {
      const entered = stream.nodes[`block:${block.id}`]?.entered ?? 0
      points.push({ kind: 'afterLast', blockId: block.id, blockTitle: title, itemId: null, title: '答完这一页没提交', left: afterLast, base: entered, ratio: ratio(afterLast, entered) })
    }
  }
  // 人数多的在前；人数相同时比例高的在前，更能说明问题；再相同时保持问卷顺序（sort 是稳定的）。
  return points.sort((a, b) => b.left - a.left || (b.ratio ?? 0) - (a.ratio ?? 0))
}

export interface BlockDrop {
  blockId: string
  title: string
  left: number
  entered: number
  ratio: number | null
}

/** 流失人数最多的题组，比例是占进入人数。没有流失时为 null。 */
export function topDropBlock(definition: SurveyDefinition, stream: SurveyStream): BlockDrop | null {
  let best: BlockDrop | null = null
  for (const block of definition.blocks) {
    const stat = stream.nodes[`block:${block.id}`]
    if (!stat || stat.left <= 0) continue
    const share = ratio(stat.left, stat.entered)
    // 人数相同时取比例高的。
    if (!best || stat.left > best.left || (stat.left === best.left && (share ?? 0) > (best.ratio ?? 0))) {
      best = { blockId: block.id, title: blockTitle(definition, block.id), left: stat.left, entered: stat.entered, ratio: share }
    }
  }
  return best
}

/** 流失人数最多的题，比例是占看到人数。 */
export function topDropItem(definition: SurveyDefinition, stream: SurveyStream): DropPoint | null {
  return dropPoints(definition, stream).find((point) => point.kind === 'item') ?? null
}

export interface FunnelRow {
  id: string
  title: string
  shown: number
  left: number
  ratio: number | null
}

export interface BlockFunnel {
  blockId: string
  title: string
  entered: number
  skipped: number
  left: number
  active: number
  rows: FunnelRow[]
  afterLast: number
}

/** 题组抽屉里的漏斗：每道题看到多少人、多少人停在这里离开。 */
export function blockFunnel(definition: SurveyDefinition, stream: SurveyStream, blockId: string): BlockFunnel | null {
  const block = definition.blocks.find((candidate) => candidate.id === blockId)
  if (!block) return null
  const node = stream.nodes[`block:${blockId}`]
  return {
    blockId,
    title: blockTitle(definition, blockId),
    entered: node?.entered ?? 0,
    skipped: node?.skipped ?? 0,
    left: node?.left ?? 0,
    active: node?.active ?? 0,
    rows: block.items.map((item) => {
      const stat = stream.items[item.id] ?? { shown: 0, left: 0 }
      return { id: item.id, title: item.title, shown: stat.shown, left: stat.left, ratio: ratio(stat.left, stat.shown) }
    }),
    afterLast: stream.blockExits[blockId] ?? 0,
  }
}

/** 完成率 = 完成 / 开始，百分数。 */
export function completionRate(stream: SurveyStream): number | null {
  return ratio(stream.totals.completed, stream.totals.started)
}
