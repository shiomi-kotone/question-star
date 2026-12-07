/**
 * 答辩幻灯片的翻页规则，不依赖界面，便于测试。
 *
 * 幻灯片分两段：正文和备用页。正文按顺序讲，翻到最后一页（致谢）就停住，不会误翻进备用页；
 * 备用页留给提问时用，从总览直接跳过去，在备用页之间可以继续翻。
 * 有的页面分几步展开（例如对象图先显示 v1，再“发布第二版”），翻页键先走完本页的步骤。
 */

export interface Position {
  slide: number
  step: number
}

export interface DeckShape {
  /** 每一页有几步，至少为 1。 */
  steps: number[]
  /** 正文的页数，后面都是备用页。 */
  mainCount: number
}

function region(shape: DeckShape, slide: number): [number, number] {
  return slide < shape.mainCount ? [0, shape.mainCount - 1] : [shape.mainCount, shape.steps.length - 1]
}

function lastStep(shape: DeckShape, slide: number): number {
  return Math.max(1, shape.steps[slide] ?? 1) - 1
}

export function next(shape: DeckShape, at: Position): Position {
  if (at.step < lastStep(shape, at.slide)) return { slide: at.slide, step: at.step + 1 }
  const [, end] = region(shape, at.slide)
  return at.slide < end ? { slide: at.slide + 1, step: 0 } : at
}

/** 往回翻到上一页时，上一页停在讲完的样子，和刚才离开时一致。 */
export function prev(shape: DeckShape, at: Position): Position {
  if (at.step > 0) return { slide: at.slide, step: at.step - 1 }
  const [start] = region(shape, at.slide)
  return at.slide > start ? { slide: at.slide - 1, step: lastStep(shape, at.slide - 1) } : at
}

/** 把任意位置收进合法范围，用于读地址栏和其他窗口发来的位置。 */
export function clamp(shape: DeckShape, at: Position): Position {
  const slide = Math.min(Math.max(0, Math.trunc(at.slide) || 0), shape.steps.length - 1)
  const step = Math.min(Math.max(0, Math.trunc(at.step) || 0), lastStep(shape, slide))
  return { slide, step }
}

/** 地址栏写成 #页码 或 #页码.步骤，页码和步骤都从 1 开始，刷新后回到同一处。 */
export function toHash(at: Position): string {
  return at.step > 0 ? `#${at.slide + 1}.${at.step + 1}` : `#${at.slide + 1}`
}

export function fromHash(shape: DeckShape, hash: string): Position {
  const match = /^#?(\d+)(?:\.(\d+))?$/.exec(hash.trim())
  if (!match) return { slide: 0, step: 0 }
  return clamp(shape, { slide: Number(match[1]) - 1, step: match[2] ? Number(match[2]) - 1 : 0 })
}

/** 计时显示成 分:秒，超时显示负号。 */
export function formatClock(seconds: number): string {
  const sign = seconds < 0 ? '-' : ''
  const total = Math.abs(Math.trunc(seconds))
  return `${sign}${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`
}
