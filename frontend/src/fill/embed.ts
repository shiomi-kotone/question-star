/**
 * 网页嵌入（DST-15）：问卷放在别的网站的 iframe 里时，把页面高度告诉外层页面，外层的几行脚本据此调整 iframe 高度。
 * 消息只有类型和高度，不含任何答案，所以发给任意来源（'*'）也不泄露内容。
 *
 * 量的是填写页最外层元素的高度，不是整个文档：文档至少和 iframe 一样高，量它只能变高、不能变矮。
 */
export const HEIGHT_MESSAGE = 'wenqu:height'

export interface HeightTarget {
  parent: { postMessage(message: unknown, targetOrigin: string): void } | null
  ResizeObserver?: typeof ResizeObserver
}

/** 开始报告 element 的高度，返回停止函数。不在 iframe 里时什么也不做。 */
export function reportHeight(win: HeightTarget, element: { scrollHeight: number }): () => void {
  const parent = win.parent
  if (!parent || parent === (win as unknown)) return () => undefined
  let last = 0
  const send = () => {
    const height = Math.ceil(element.scrollHeight)
    if (height === last) return
    last = height
    parent.postMessage({ type: HEIGHT_MESSAGE, height }, '*')
  }
  send()
  if (!win.ResizeObserver) return () => undefined
  const observer = new win.ResizeObserver(send)
  observer.observe(element as unknown as Element)
  return () => observer.disconnect()
}
