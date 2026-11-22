import { nextTick, onScopeDispose, watch, type Ref } from 'vue'

/**
 * 弹窗和抽屉共用的浮层行为：焦点进入和归还、Tab 不出面板、Esc 关闭、锁住页面滚动。
 * 多个浮层叠在一起时，只有最上面的一个响应键盘。
 * 文档对象可以从外面传入，测试时用假的。
 */

const FOCUSABLE = [
  'a[href]',
  'button:not([disabled])',
  'input:not([disabled]):not([type="hidden"])',
  'select:not([disabled])',
  'textarea:not([disabled])',
  '[tabindex]:not([tabindex="-1"])',
].join(',')

export function focusableWithin(panel: HTMLElement): HTMLElement[] {
  return Array.from(panel.querySelectorAll<HTMLElement>(FOCUSABLE))
}

/** 打开时焦点的落点：标了 data-autofocus 的元素优先，否则落在面板本身。 */
export function initialFocusTarget(panel: HTMLElement): HTMLElement {
  return panel.querySelector<HTMLElement>('[data-autofocus]') ?? panel
}

/** 处理 Tab：焦点到了两端就绕回去，面板里没有可聚焦元素时留在面板上。返回是否接管了这次按键。 */
export function trapTab(event: Pick<KeyboardEvent, 'shiftKey' | 'preventDefault'>, panel: HTMLElement, active: Element | null): boolean {
  const items = focusableWithin(panel)
  const first = items[0]
  const last = items[items.length - 1]
  if (!first || !last) {
    event.preventDefault()
    panel.focus()
    return true
  }
  const inside = active !== null && active !== panel && panel.contains(active)
  if (event.shiftKey && (!inside || active === first)) {
    event.preventDefault()
    last.focus()
    return true
  }
  if (!event.shiftKey && (!inside || active === last)) {
    event.preventDefault()
    first.focus()
    return true
  }
  return false
}

/** 按下和松开都落在遮罩本身才算点了遮罩，在面板里拖选文字拖到外面不算。 */
export function isScrimClick(scrim: unknown, pressTarget: unknown, clickTarget: unknown): boolean {
  return scrim !== null && scrim !== undefined && pressTarget === scrim && clickTarget === scrim
}

const stack: symbol[] = []
let locks = 0
let savedOverflow = ''
let savedPadding = ''

function lockScroll(doc: Document) {
  if (locks++ > 0) return
  const root = doc.documentElement
  const body = doc.body
  savedOverflow = root.style.overflow
  savedPadding = body.style.paddingRight
  // 滚动条消失后页面会变宽，用内边距补上，内容不横跳。
  const gap = (doc.defaultView?.innerWidth ?? root.clientWidth) - root.clientWidth
  root.style.overflow = 'hidden'
  if (gap > 0) body.style.paddingRight = `${gap}px`
}

function unlockScroll(doc: Document) {
  if (locks === 0 || --locks > 0) return
  doc.documentElement.style.overflow = savedOverflow
  doc.body.style.paddingRight = savedPadding
}

export interface OverlayOptions {
  /** 面板元素，焦点锁在它里面。 */
  panel: Ref<HTMLElement | null>
  closeOnEsc: () => boolean
  close: () => void
  /** 默认用全局 document。 */
  doc?: Document
}

/** 必须在 setup 或 effectScope 里调用。open 变化时接管或释放焦点、键盘和滚动。 */
export function useOverlay(open: Ref<boolean>, options: OverlayOptions) {
  const id = Symbol('overlay')
  let returnTo: Element | null = null
  let active = false

  const doc = () => options.doc ?? document
  const isTop = () => stack[stack.length - 1] === id

  function onKeydown(event: KeyboardEvent) {
    if (!isTop()) return
    const panel = options.panel.value
    if (event.key === 'Escape') {
      if (!options.closeOnEsc()) return
      event.preventDefault()
      event.stopPropagation()
      options.close()
    } else if (event.key === 'Tab' && panel) {
      trapTab(event, panel, doc().activeElement)
    }
  }

  /** 焦点被鼠标或脚本带到面板外面时拉回来。 */
  function onFocusIn(event: FocusEvent) {
    const panel = options.panel.value
    if (!isTop() || !panel) return
    const target = event.target as Node | null
    if (target && target !== panel && !panel.contains(target)) initialFocusTarget(panel).focus()
  }

  function activate() {
    if (active) return
    active = true
    returnTo = doc().activeElement
    stack.push(id)
    lockScroll(doc())
    doc().addEventListener('keydown', onKeydown, true)
    doc().addEventListener('focusin', onFocusIn, true)
    void nextTick(() => {
      const panel = options.panel.value
      if (active && panel) initialFocusTarget(panel).focus()
    })
  }

  function deactivate() {
    if (!active) return
    active = false
    const index = stack.indexOf(id)
    if (index >= 0) stack.splice(index, 1)
    unlockScroll(doc())
    doc().removeEventListener('keydown', onKeydown, true)
    doc().removeEventListener('focusin', onFocusIn, true)
    const target = returnTo as (Element & { focus?: () => void }) | null
    returnTo = null
    // 触发元素可能已经不在页面上（例如关闭后跳转了页面）。
    if (target && target.isConnected !== false && typeof target.focus === 'function') target.focus()
  }

  // 服务端渲染时没有 document，也不需要接管焦点。
  if (options.doc || typeof document !== 'undefined') {
    watch(open, (value) => (value ? activate() : deactivate()), { immediate: true })
    onScopeDispose(deactivate)
  }
}
