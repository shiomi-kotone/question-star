import { ref, watch } from 'vue'

export function parseNumber(text: string): number | null {
  if (text.trim() === '') return null
  const value = Number(text)
  return Number.isFinite(value) ? value : null
}

function formatNumber(value: number | null | undefined): string {
  return value === null || value === undefined ? '' : String(value)
}

/**
 * 数字输入框显示的文本。
 * 输入框不能直接绑定数字：输入 1.05 的途中是 1.0，答案变成 1 后回写会吃掉那个 0。
 * 所以文本单独保存，只有数值真的不同时才用外部的值覆盖。
 */
export function useNumberText(source: () => number | null | undefined) {
  const text = ref(formatNumber(source()))
  watch(source, (value) => {
    if (parseNumber(text.value) !== (value ?? null)) text.value = formatNumber(value)
  })
  function reset() {
    text.value = formatNumber(source())
  }
  return { text, reset }
}
