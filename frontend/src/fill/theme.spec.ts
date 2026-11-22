import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'
import type { SurveyDefinition } from '@/protocol/survey'
import { DEFAULT_FILL_THEME, FILL_THEMES, fillThemeId, safeRedirectUrl } from './theme'

const read = (relative: string) => readFileSync(fileURLToPath(new URL(relative, import.meta.url)), 'utf8')

function withTheme(themeId: unknown): Pick<SurveyDefinition, 'settings'> {
  return { settings: { themeId } as SurveyDefinition['settings'] }
}

describe('fillThemeId', () => {
  it('预设里的 id 原样返回', () => {
    for (const theme of FILL_THEMES) expect(fillThemeId(withTheme(theme.id))).toBe(theme.id)
  })

  it('没有设置、不认识或类型不对时用默认主题', () => {
    expect(DEFAULT_FILL_THEME).toBe('wenqu')
    expect(fillThemeId(null)).toBe('wenqu')
    expect(fillThemeId(undefined)).toBe('wenqu')
    expect(fillThemeId({})).toBe('wenqu')
    expect(fillThemeId(withTheme(undefined))).toBe('wenqu')
    expect(fillThemeId(withTheme('neon'))).toBe('wenqu')
    expect(fillThemeId(withTheme('LAKE'))).toBe('wenqu')
    expect(fillThemeId(withTheme(3))).toBe('wenqu')
  })
})

describe('safeRedirectUrl', () => {
  it('http 和 https 的绝对地址返回规范化后的字符串', () => {
    expect(safeRedirectUrl('https://example.com/thanks?from=wenqu')).toBe('https://example.com/thanks?from=wenqu')
    expect(safeRedirectUrl('http://example.com')).toBe('http://example.com/')
    expect(safeRedirectUrl('HTTPS://Example.COM/A')).toBe('https://example.com/A')
    expect(safeRedirectUrl('  https://example.com/x  ')).toBe('https://example.com/x')
  })

  it('能执行代码或打开本地内容的协议返回 null', () => {
    for (const url of [
      'javascript:alert(1)',
      'JavaScript:alert(document.cookie)',
      ' javascript:alert(1)',
      'java\tscript:alert(1)',
      'data:text/html,<script>alert(1)</script>',
      'vbscript:msgbox',
      'file:///C:/Windows',
      'mailto:a@example.com',
    ]) {
      expect(safeRedirectUrl(url), url).toBeNull()
    }
  })

  it('相对地址、空串和不完整的地址返回 null', () => {
    for (const url of ['', '   ', 'example.com/thanks', '/thanks', '//example.com/x', 'http:example.com', 'https://', 'https://exa mple.com']) {
      expect(safeRedirectUrl(url), url).toBeNull()
    }
    expect(safeRedirectUrl(null)).toBeNull()
    expect(safeRedirectUrl(undefined)).toBeNull()
  })
})

describe('和后端的预设列表一致', () => {
  it('AppearanceRule.THEME_IDS 和 FILL_THEMES 的 id 相同', () => {
    const java = read('../../../backend/src/main/java/com/wenqu/core/compiler/AppearanceRule.java')
    const match = /THEME_IDS\s*=\s*Set\.of\(([^)]*)\)/.exec(java)
    expect(match).not.toBeNull()
    const backend = [...match![1].matchAll(/"([^"]+)"/g)].map((entry) => entry[1]).sort()
    expect(backend).toEqual(FILL_THEMES.map((theme) => theme.id).sort())
  })
})

/** WCAG 2 相对亮度和对比度，独立于业务代码实现。 */
function luminance(hex: string): number {
  const value = Number.parseInt(hex.slice(1), 16)
  const channels = [(value >> 16) & 255, (value >> 8) & 255, value & 255].map((channel) => {
    const c = channel / 255
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
}

function contrast(a: string, b: string): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (hi + 0.05) / (lo + 0.05)
}

/** 把 CSS 拆成 选择器 → 变量表。 */
function blocks(css: string): Array<{ selector: string; vars: Record<string, string> }> {
  const text = css.replace(/\/\*[\s\S]*?\*\//g, '')
  return [...text.matchAll(/([^{}]+)\{([^}]*)\}/g)].map((entry) => ({
    selector: entry[1].trim().replace(/"/g, "'"),
    vars: Object.fromEntries([...entry[2].matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map((pair) => [pair[1], pair[2].trim()])),
  }))
}

describe('配色主题的对比度', () => {
  const tokens = blocks(read('../styles/tokens.css'))
  const themes = blocks(read('../styles/fill-themes.css'))
  const merge = (list: typeof tokens, test: (selector: string) => boolean) =>
    Object.assign({}, ...list.filter((block) => test(block.selector)).map((block) => block.vars)) as Record<string, string>
  const light = merge(tokens, (selector) => selector === ':root')
  const dark = { ...light, ...merge(tokens, (selector) => selector === "[data-theme='dark']") }

  const cases = FILL_THEMES.flatMap((theme) => [
    {
      name: `${theme.label} 浅色`,
      vars: { ...light, ...merge(themes, (selector) => selector === `[data-fill-theme='${theme.id}']`) },
    },
    {
      name: `${theme.label} 深色`,
      vars: { ...dark, ...merge(themes, (selector) => selector.split(',').map((part) => part.trim()).includes(`[data-theme='dark'] [data-fill-theme='${theme.id}']`)) },
    },
  ])

  it('除默认主题外，每个预设都有浅色和深色两套覆盖', () => {
    for (const theme of FILL_THEMES.filter((entry) => entry.id !== DEFAULT_FILL_THEME)) {
      const selectors = themes.map((block) => block.selector)
      expect(selectors).toContain(`[data-fill-theme='${theme.id}']`)
      expect(selectors.some((selector) => selector.includes(`[data-theme='dark'] [data-fill-theme='${theme.id}']`))).toBe(true)
    }
  })

  it.each(cases)('$name：主按钮文字、悬停、链接、分区上的品牌字都不低于 4.5:1', ({ vars }) => {
    expect(contrast(vars['--primary'], vars['--on-primary'])).toBeGreaterThanOrEqual(4.5)
    expect(contrast(vars['--primary-strong'], vars['--on-primary'])).toBeGreaterThanOrEqual(4.5)
    expect(contrast(vars['--primary'], vars['--bg'])).toBeGreaterThanOrEqual(4.5)
    expect(contrast(vars['--primary-strong'], vars['--surface'])).toBeGreaterThanOrEqual(4.5)
    expect(contrast(vars['--ink'], vars['--surface'])).toBeGreaterThanOrEqual(4.5)
  })

  it('对比度和 fill-themes.css 注释里手算的一致（湖水浅色主按钮 6.27）', () => {
    const lake = cases.find((entry) => entry.name === '湖水 浅色')!
    expect(contrast(lake.vars['--primary'], lake.vars['--on-primary'])).toBeCloseTo(6.27, 1)
  })
})
