import { describe, expect, it, vi } from 'vitest'
import { rosterDisclosure } from './access'
import { HEIGHT_MESSAGE, reportHeight } from './embed'

describe('嵌入时报告高度（DST-15）', () => {
  it('在 iframe 里发出填写页的高度，高度不变时不重复发，变矮也会发', () => {
    const postMessage = vi.fn()
    let observed: (() => void) | null = null
    class FakeObserver {
      constructor(callback: () => void) {
        observed = callback
      }
      observe() {}
      disconnect() {}
    }
    const element = { scrollHeight: 812.4 }
    const stop = reportHeight({ parent: { postMessage }, ResizeObserver: FakeObserver as unknown as typeof ResizeObserver }, element)
    expect(postMessage).toHaveBeenCalledWith({ type: HEIGHT_MESSAGE, height: 813 }, '*')
    observed!()
    expect(postMessage).toHaveBeenCalledTimes(1)
    element.scrollHeight = 420
    observed!()
    expect(postMessage).toHaveBeenLastCalledWith({ type: HEIGHT_MESSAGE, height: 420 }, '*')
    stop()
  })

  it('不在 iframe 里时什么也不做', () => {
    const postMessage = vi.fn()
    const win = { parent: null as unknown, postMessage }
    win.parent = win
    reportHeight(win as never, { scrollHeight: 1 })()
    expect(postMessage).not.toHaveBeenCalled()
  })
})

describe('个人链接的透明声明（DST-12）', () => {
  it('按匿名设置说清楚名单记了什么', () => {
    expect(rosterDisclosure('anonymous')).toContain('看不到哪一份答卷是你的')
    expect(rosterDisclosure('linked')).toContain('对应起来')
    expect(rosterDisclosure(null)).toBe('')
  })
})
