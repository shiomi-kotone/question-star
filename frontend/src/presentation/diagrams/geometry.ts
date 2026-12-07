/**
 * 画 UML 图用的几何小工具：箭头、折线、小人。全部返回 SVG 的 path 或 points 字符串，
 * 颜色和线型交给 uml.css 的类名，图里不写颜色。
 */

export type Point = [number, number]

/** 折线，经过各点。 */
export function poly(points: Point[]): string {
  return points.map(([x, y], index) => `${index === 0 ? 'M' : 'L'}${x} ${y}`).join(' ')
}

function unit(from: Point, to: Point): Point {
  const dx = to[0] - from[0]
  const dy = to[1] - from[1]
  const length = Math.hypot(dx, dy) || 1
  return [dx / length, dy / length]
}

/** 开口箭头（依赖、包含、扩展、返回消息、状态转换），画在 to 这一端。 */
export function openHead(from: Point, to: Point, size = 13): string {
  const [ux, uy] = unit(from, to)
  const back: Point = [to[0] - ux * size, to[1] - uy * size]
  const side: Point = [-uy * size * 0.5, ux * size * 0.5]
  return `M${back[0] + side[0]} ${back[1] + side[1]} L${to[0]} ${to[1]} L${back[0] - side[0]} ${back[1] - side[1]}`
}

/** 实心箭头（同步消息），画在 to 这一端。 */
export function solidHead(from: Point, to: Point, size = 13): string {
  const [ux, uy] = unit(from, to)
  const back: Point = [to[0] - ux * size, to[1] - uy * size]
  const side: Point = [-uy * size * 0.45, ux * size * 0.45]
  return `${back[0] + side[0]},${back[1] + side[1]} ${to[0]},${to[1]} ${back[0] - side[0]},${back[1] - side[1]}`
}

/** 折线最后一段的方向，用来给折线加箭头。 */
export function lastSegment(points: Point[]): [Point, Point] {
  return [points[points.length - 2], points[points.length - 1]]
}

/** 参与者小人，(x, y) 是头顶中心，身高约 76。 */
export function actor(x: number, y: number): string {
  const r = 11
  return [
    `M${x - r} ${y + r} a${r} ${r} 0 1 0 ${r * 2} 0 a${r} ${r} 0 1 0 ${-r * 2} 0`,
    `M${x} ${y + r * 2} L${x} ${y + 50}`,
    `M${x - 22} ${y + 32} L${x + 22} ${y + 32}`,
    `M${x} ${y + 50} L${x - 18} ${y + 76}`,
    `M${x} ${y + 50} L${x + 18} ${y + 76}`,
  ].join(' ')
}
