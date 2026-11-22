import { effectScope, nextTick, ref, shallowRef, type EffectScope, type Ref } from 'vue'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { isScrimClick, trapTab, useOverlay } from './overlay'
import { FakeDocument, type FakeElement } from './testing'

/** 浮层的叠放顺序和滚动锁是模块级状态，每个用例结束都要把还开着的浮层收掉。 */
const scopes: EffectScope[] = []
afterEach(() => {
  for (const scope of scopes.splice(0)) scope.stop()
})

function asPanel(element: FakeElement) {
  // 用 shallowRef：真实的 DOM 元素不会被 Vue 包成代理，假元素也不应该。
  return shallowRef(element) as unknown as Ref<HTMLElement | null>
}

/** 页面上有一个触发按钮，面板里有“取消”“确定”两个按钮。 */
function setup(options: { closeOnEsc?: boolean; autofocus?: boolean; empty?: boolean } = {}) {
  const doc = new FakeDocument()
  const trigger = doc.element('trigger', { focusable: true })
  const panel = doc.element('panel')
  const cancel = doc.element('cancel', { focusable: true })
  const confirm = doc.element('confirm', { focusable: true, autofocus: options.autofocus })
  if (!options.empty) panel.append(cancel, confirm)
  trigger.focus()

  const open = ref(false)
  const close = vi.fn(() => {
    open.value = false
  })
  const scope = effectScope()
  scopes.push(scope)
  scope.run(() =>
    useOverlay(open, {
      panel: asPanel(panel),
      closeOnEsc: () => options.closeOnEsc ?? true,
      close,
      doc: doc.asDocument(),
    }),
  )
  return { doc, trigger, panel, cancel, confirm, open, close, scope }
}

async function openIt(context: { open: Ref<boolean> }) {
  context.open.value = true
  await nextTick()
  await nextTick()
}

describe('浮层的焦点', () => {
  it('打开后焦点进入面板，关闭后还给触发元素', async () => {
    const context = setup()
    await openIt(context)
    expect(context.doc.activeElement).toBe(context.panel)

    context.open.value = false
    await nextTick()
    expect(context.doc.activeElement).toBe(context.trigger)
  })

  it('标了 data-autofocus 的元素优先获得焦点', async () => {
    const context = setup({ autofocus: true })
    await openIt(context)
    expect(context.doc.activeElement).toBe(context.confirm)
  })

  it('触发元素已经不在页面上时不再归还焦点', async () => {
    const context = setup()
    await openIt(context)
    context.trigger.isConnected = false
    context.open.value = false
    await nextTick()
    expect(context.doc.activeElement).toBe(context.panel)
  })

  it('Tab 在面板两端绕回，不会跑到面板外', async () => {
    const context = setup()
    await openIt(context)

    context.confirm.focus()
    expect(context.doc.press('Tab').defaultPrevented).toBe(true)
    expect(context.doc.activeElement).toBe(context.cancel)

    expect(context.doc.press('Tab', true).defaultPrevented).toBe(true)
    expect(context.doc.activeElement).toBe(context.confirm)

    // 中间的元素交给浏览器按正常顺序走。
    context.cancel.focus()
    expect(context.doc.press('Tab').defaultPrevented).toBe(false)
  })

  it('焦点在面板本身时，Shift+Tab 到最后一个，Tab 到第一个', async () => {
    const context = setup()
    await openIt(context)
    context.doc.press('Tab', true)
    expect(context.doc.activeElement).toBe(context.confirm)
    context.panel.focus()
    context.doc.press('Tab')
    expect(context.doc.activeElement).toBe(context.cancel)
  })

  it('面板里没有可聚焦元素时，Tab 留在面板上', async () => {
    const context = setup({ empty: true })
    await openIt(context)
    expect(context.doc.press('Tab').defaultPrevented).toBe(true)
    expect(context.doc.activeElement).toBe(context.panel)
  })

  it('焦点被带到面板外时拉回来', async () => {
    const context = setup()
    await openIt(context)
    context.doc.moveFocus(context.trigger)
    expect(context.doc.activeElement).toBe(context.panel)

    context.doc.moveFocus(context.cancel)
    expect(context.doc.activeElement).toBe(context.cancel)
  })
})

describe('浮层的关闭', () => {
  it('Esc 关闭', async () => {
    const context = setup()
    await openIt(context)
    expect(context.doc.press('Escape').defaultPrevented).toBe(true)
    expect(context.close).toHaveBeenCalledTimes(1)
    await nextTick()
    expect(context.doc.activeElement).toBe(context.trigger)
  })

  it('closeOnEsc 为 false 时 Esc 不关闭', async () => {
    const context = setup({ closeOnEsc: false })
    await openIt(context)
    context.doc.press('Escape')
    expect(context.close).not.toHaveBeenCalled()
  })

  it('没有打开时不监听键盘', () => {
    const context = setup()
    expect(context.doc.listenerCount('keydown')).toBe(0)
    context.doc.press('Escape')
    expect(context.close).not.toHaveBeenCalled()
  })

  it('叠在一起时只有最上面的响应 Esc', async () => {
    const doc = new FakeDocument()
    const make = () => {
      const open = ref(false)
      const close = vi.fn(() => {
        open.value = false
      })
      const panel = doc.element('panel')
      const scope = effectScope()
      scopes.push(scope)
      scope.run(() => useOverlay(open, { panel: asPanel(panel), closeOnEsc: () => true, close, doc: doc.asDocument() }))
      return { open, close }
    }
    const lower = make()
    const upper = make()
    await openIt(lower)
    await openIt(upper)

    doc.press('Escape')
    expect(upper.close).toHaveBeenCalledTimes(1)
    expect(lower.close).not.toHaveBeenCalled()
    await nextTick()
    // 上面的关了，下面的还开着，页面滚动仍然锁着。
    expect(doc.documentElement.style.overflow).toBe('hidden')

    doc.press('Escape')
    expect(lower.close).toHaveBeenCalledTimes(1)
    await nextTick()
    expect(doc.documentElement.style.overflow).toBe('')
  })

  it('只有按下和松开都在遮罩上才算点遮罩', () => {
    const scrim = {}
    const panel = {}
    expect(isScrimClick(scrim, scrim, scrim)).toBe(true)
    expect(isScrimClick(scrim, panel, scrim)).toBe(false)
    expect(isScrimClick(scrim, scrim, panel)).toBe(false)
    expect(isScrimClick(null, null, null)).toBe(false)
  })
})

describe('浮层打开时锁住页面滚动', () => {
  it('打开时锁住并补上滚动条的宽度，关闭后恢复', async () => {
    const context = setup()
    await openIt(context)
    expect(context.doc.documentElement.style.overflow).toBe('hidden')
    expect(context.doc.body.style.paddingRight).toBe('17px')

    context.open.value = false
    await nextTick()
    expect(context.doc.documentElement.style.overflow).toBe('')
    expect(context.doc.body.style.paddingRight).toBe('')
  })

  it('组件在打开状态下被卸载也会恢复', async () => {
    const context = setup()
    await openIt(context)
    context.scope.stop()
    expect(context.doc.documentElement.style.overflow).toBe('')
    expect(context.doc.listenerCount('keydown')).toBe(0)
    expect(context.doc.listenerCount('focusin')).toBe(0)
    expect(context.doc.activeElement).toBe(context.trigger)
  })
})

describe('trapTab', () => {
  it('焦点在面板外时按 Tab 进入第一个元素', () => {
    const doc = new FakeDocument()
    const outside = doc.element('outside', { focusable: true })
    const first = doc.element('first', { focusable: true })
    const panel = doc.element('panel').append(first, doc.element('second', { focusable: true }))
    const event = { shiftKey: false, preventDefault: vi.fn() }
    expect(trapTab(event, panel as unknown as HTMLElement, outside as unknown as Element)).toBe(true)
    expect(doc.activeElement).toBe(first as FakeElement)
    expect(event.preventDefault).toHaveBeenCalled()
  })
})
