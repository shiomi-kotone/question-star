import { createSSRApp, h, type Component } from 'vue'
import { renderToString } from 'vue/server-renderer'

/**
 * 测试辅助。项目的测试跑在 node 环境里，没有 jsdom，
 * 所以组件的结构用服务端渲染来检查，浮层的行为用下面的假文档来驱动。
 */

type Slots = Record<string, () => unknown>

/** 渲染成 HTML。Teleport 到 body 的内容单独返回。 */
export async function renderHtml(component: Component, props: Record<string, unknown> = {}, slots: Slots = {}) {
  const context: { teleports?: Record<string, string> } = {}
  const html = await renderToString(createSSRApp({ render: () => h(component, props, slots) }), context)
  return { html, body: context.teleports?.body ?? '' }
}

export class FakeElement {
  readonly children: FakeElement[] = []
  parent: FakeElement | null = null
  isConnected = true

  constructor(
    private readonly doc: FakeDocument,
    readonly name: string,
    private readonly traits: { focusable?: boolean; autofocus?: boolean } = {},
  ) {}

  append(...children: FakeElement[]) {
    for (const child of children) {
      child.parent = this
      this.children.push(child)
    }
    return this
  }

  private descendants(): FakeElement[] {
    return this.children.flatMap((child) => [child, ...child.descendants()])
  }

  focus() {
    this.doc.activeElement = this
  }

  contains(other: FakeElement | null) {
    for (let node = other; node; node = node.parent) if (node === this) return true
    return false
  }

  /** 只认两种查询：可聚焦元素的选择器，和 [data-autofocus]。 */
  querySelectorAll() {
    return this.descendants().filter((node) => node.traits.focusable)
  }

  querySelector(selector: string) {
    if (selector !== '[data-autofocus]') throw new Error(`假元素不支持选择器 ${selector}`)
    return this.descendants().find((node) => node.traits.autofocus) ?? null
  }
}

type Listener = (event: never) => void

export class FakeDocument {
  activeElement: FakeElement | null = null
  readonly documentElement = { style: { overflow: '' }, clientWidth: 1000 }
  readonly body = { style: { paddingRight: '' } }
  /** 比 clientWidth 宽 17px，相当于有一条滚动条。 */
  readonly defaultView = { innerWidth: 1017 }
  private readonly listeners = new Map<string, Set<Listener>>()

  element(name: string, traits: { focusable?: boolean; autofocus?: boolean } = {}) {
    return new FakeElement(this, name, traits)
  }

  addEventListener(type: string, listener: Listener) {
    if (!this.listeners.has(type)) this.listeners.set(type, new Set())
    this.listeners.get(type)?.add(listener)
  }

  removeEventListener(type: string, listener: Listener) {
    this.listeners.get(type)?.delete(listener)
  }

  listenerCount(type: string) {
    return this.listeners.get(type)?.size ?? 0
  }

  /** 按键。返回事件对象，可以检查有没有被 preventDefault。 */
  press(key: string, shiftKey = false) {
    const event = { key, shiftKey, defaultPrevented: false, preventDefault: () => void (event.defaultPrevented = true), stopPropagation: () => {} }
    for (const listener of [...(this.listeners.get('keydown') ?? [])]) listener(event as never)
    return event
  }

  /** 焦点被带到某个元素上（例如鼠标点击）。 */
  moveFocus(target: FakeElement) {
    this.activeElement = target
    for (const listener of [...(this.listeners.get('focusin') ?? [])]) listener({ target } as never)
  }

  asDocument() {
    return this as unknown as Document
  }
}
