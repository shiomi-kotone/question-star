import { NODE_WIDTH } from './flowLayout'

/**
 * 流程图（逻辑页）和水流图的初始视口。两页用同一套规则，字号一致。
 *
 * 不用“适配视图”把整张图缩到塞进画布：图大时缩到 0.6 左右，节点文字只剩八九像素。
 * 固定按 0.85 显示，画布和图一样高，在页面或面板里上下滚动。
 * 图比画布窄时水平居中；宽时让第一个节点（流程起点，主干所在的那一列）居中，
 * 但不让图的左右边缘离开画布边缘，宽出去的部分拖动查看。
 */

export const FLOW_ZOOM = 0.85
/** 图上下各留的空白。题目跳转的虚线会绕到第一个节点上方，要留出位置。左右各留一半。 */
export const FLOW_MARGIN = 32
const MIN_BOARD = 320

export interface Viewport {
  x: number
  y: number
  zoom: number
}

export function initialViewport(graph: { width: number; nodes: Array<{ x: number }> }, containerWidth: number): Viewport {
  const content = graph.width * FLOW_ZOOM
  const side = FLOW_MARGIN / 2
  if (content + FLOW_MARGIN <= containerWidth) {
    return { x: (containerWidth - content) / 2, y: FLOW_MARGIN, zoom: FLOW_ZOOM }
  }
  const start = graph.nodes[0]
  const centered = start ? containerWidth / 2 - (start.x + NODE_WIDTH / 2) * FLOW_ZOOM : side
  const x = Math.min(side, Math.max(containerWidth - content - side, centered))
  return { x, y: FLOW_MARGIN, zoom: FLOW_ZOOM }
}

/** 画布高度：图按 0.85 缩放后的高度加上下空白。 */
export function boardHeight(graph: { height: number }): number {
  return Math.max(MIN_BOARD, Math.ceil(graph.height * FLOW_ZOOM) + FLOW_MARGIN * 2)
}
