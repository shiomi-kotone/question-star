import type { SurveyDefinition } from '@/protocol/survey'

/**
 * 填写端外观（THM-02、THM-04）。
 * 配色写在 styles/fill-themes.css，用 data-fill-theme 属性切换；id 列表和后端
 * com.wenqu.core.compiler.AppearanceRule.THEME_IDS 一致，theme.spec.ts 会核对。
 */
export interface FillTheme {
  id: string
  label: string
  description: string
}

export const DEFAULT_FILL_THEME = 'wenqu'

export const FILL_THEMES: readonly FillTheme[] = [
  { id: 'wenqu', label: '问渠', description: '陶土橙，默认配色' },
  { id: 'lake', label: '湖水', description: '沉静的湖蓝' },
  { id: 'moss', label: '青苔', description: '低饱和的苔绿' },
  { id: 'dusk', label: '暮山', description: '偏灰的暮紫' },
]

/** 问卷设置里的主题 id；没有设置或不认识时用默认主题。 */
export function fillThemeId(definition: Pick<SurveyDefinition, 'settings'> | null | undefined): string {
  const id = definition?.settings?.themeId
  return FILL_THEMES.some((theme) => theme.id === id) ? (id as string) : DEFAULT_FILL_THEME
}

/**
 * 跳转前的检查：只有 http、https 的绝对地址返回规范化后的字符串，其余返回 null。
 * javascript:、data: 这类地址是合法 URI，但会在填写者浏览器里执行，编译器（CHK-22）已经拦发布，这里再挡一次。
 * 判断和后端 AppearanceRule.problem 一致：去掉首尾空白后必须以 http:// 或 https:// 开头，并且有主机名。
 */
export function safeRedirectUrl(url: string | null | undefined): string | null {
  if (typeof url !== 'string') return null
  const text = url.trim()
  if (!/^https?:\/\//i.test(text)) return null
  let parsed: URL
  try {
    parsed = new URL(text)
  } catch {
    return null
  }
  if ((parsed.protocol !== 'http:' && parsed.protocol !== 'https:') || !parsed.hostname) return null
  return parsed.href
}
