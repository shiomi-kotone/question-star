import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { clamp, fromHash, next, prev, toHash, type DeckShape, type Position } from './deck'
import { mainCount, slides } from './slides'

/**
 * 当前页、计时和两个窗口之间的同步。
 * 投影窗口和讲稿窗口（按 P 打开）通过 BroadcastChannel 互相告知翻页和计时，任一边翻页另一边都跟着走。
 */

type Message =
  | { type: 'goto'; at: Position }
  | { type: 'timer'; startedAt: number | null }
  | { type: 'hello' }

const shape: DeckShape = { steps: slides.map((slide) => slide.steps ?? 1), mainCount }

function same(a: Position, b: Position) {
  return a.slide === b.slide && a.step === b.step
}

function openChannel(): BroadcastChannel | null {
  try {
    return typeof BroadcastChannel === 'function' ? new BroadcastChannel('wenqu-deck') : null
  } catch {
    return null
  }
}

export function useDeck() {
  const at = ref<Position>(fromHash(shape, window.location.hash))
  /** 开始讲的时刻。离开封面时自动开始，讲稿窗口可以重新计时。 */
  const startedAt = ref<number | null>(null)
  const now = ref(Date.now())
  const channel = openChannel()

  const slide = computed(() => slides[at.value.slide])
  const elapsed = computed(() => (startedAt.value === null ? 0 : Math.max(0, (now.value - startedAt.value) / 1000)))

  function go(target: Position) {
    const fixed = clamp(shape, target)
    if (!same(fixed, at.value)) at.value = fixed
  }

  function goToId(id: string) {
    const index = slides.findIndex((item) => item.id === id)
    if (index >= 0) go({ slide: index, step: 0 })
  }

  function send(message: Message) {
    // 响应式对象不能跨窗口传，先拆成普通对象。
    const plain = message.type === 'goto' ? { type: 'goto', at: { slide: message.at.slide, step: message.at.step } } : message
    try {
      channel?.postMessage(plain)
    } catch {
      // 讲稿窗口只是辅助，发不出去也不影响翻页。
    }
  }

  function setTimer(value: number | null) {
    startedAt.value = value
    send({ type: 'timer', startedAt: value })
  }

  watch(at, (value, old) => {
    window.history.replaceState(null, '', toHash(value))
    send({ type: 'goto', at: value })
    if (startedAt.value === null && old && old.slide === 0 && value.slide > 0) setTimer(Date.now())
  })

  function onMessage(event: MessageEvent<Message>) {
    const message = event.data
    if (message.type === 'goto') {
      const fixed = clamp(shape, message.at)
      if (!same(fixed, at.value)) at.value = fixed
    } else if (message.type === 'timer') {
      startedAt.value = message.startedAt
    } else if (message.type === 'hello') {
      send({ type: 'goto', at: at.value })
      send({ type: 'timer', startedAt: startedAt.value })
    }
  }

  function onHashChange() {
    go(fromHash(shape, window.location.hash))
  }

  let ticker: number | undefined
  onMounted(() => {
    channel?.addEventListener('message', onMessage)
    window.addEventListener('hashchange', onHashChange)
    ticker = window.setInterval(() => (now.value = Date.now()), 500)
    send({ type: 'hello' })
  })
  onBeforeUnmount(() => {
    channel?.removeEventListener('message', onMessage)
    channel?.close()
    window.removeEventListener('hashchange', onHashChange)
    window.clearInterval(ticker)
  })

  return {
    at,
    slide,
    elapsed,
    startedAt,
    go,
    goToId,
    next: () => go(next(shape, at.value)),
    prev: () => go(prev(shape, at.value)),
    first: () => go({ slide: 0, step: 0 }),
    lastMain: () => go({ slide: mainCount - 1, step: 0 }),
    setStep: (step: number) => go({ slide: at.value.slide, step }),
    restartTimer: () => setTimer(Date.now()),
    clearTimer: () => setTimer(null),
  }
}

/** 正在输入文字或在弹窗里时，不拦截按键。 */
export function shouldIgnoreKey(event: KeyboardEvent): boolean {
  if (event.ctrlKey || event.metaKey || event.altKey) return true
  const target = event.target as HTMLElement | null
  if (!target) return false
  if (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return true
  // 焦点在按钮上时，空格和回车是按这个按钮，不是翻页。
  if ((event.key === ' ' || event.key === 'Enter') && target.closest('button, a')) return true
  return Boolean(target.closest('[role="dialog"]'))
}
