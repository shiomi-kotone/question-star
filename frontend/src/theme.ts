import { ref } from 'vue'

/**
 * 界面主题。深色变量写在 tokens.css 的 [data-theme="dark"] 下，这里决定 <html> 上的 data-theme。
 * 默认跟随系统，用户在顶栏选了浅色或深色后记在本地。填写端也跟随系统，但不显示切换按钮。
 */
export type ThemeChoice = 'system' | 'light' | 'dark'
export type Theme = 'light' | 'dark'

const STORAGE_KEY = 'wenqu.theme'
const CHOICES: ThemeChoice[] = ['system', 'light', 'dark']

export const themeLabels: Record<ThemeChoice, string> = { system: '跟随系统', light: '浅色', dark: '深色' }

/** 当前选择，顶栏的按钮用它显示文字。 */
export const themeChoice = ref<ThemeChoice>('system')

export function resolveTheme(choice: ThemeChoice, systemDark: boolean): Theme {
  if (choice === 'system') return systemDark ? 'dark' : 'light'
  return choice
}

/** 按“跟随系统 → 浅色 → 深色”的顺序切换。 */
export function nextChoice(choice: ThemeChoice): ThemeChoice {
  return CHOICES[(CHOICES.indexOf(choice) + 1) % CHOICES.length]
}

export function readChoice(storage: Pick<Storage, 'getItem'> | null): ThemeChoice {
  try {
    const value = storage?.getItem(STORAGE_KEY)
    return value === 'light' || value === 'dark' ? value : 'system'
  } catch {
    // 无痕模式或禁用了存储时按跟随系统处理。
    return 'system'
  }
}

function safeStorage(): Storage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

function darkQuery(): MediaQueryList | null {
  return typeof window.matchMedia === 'function' ? window.matchMedia('(prefers-color-scheme: dark)') : null
}

function apply() {
  const theme = resolveTheme(themeChoice.value, darkQuery()?.matches ?? false)
  document.documentElement.setAttribute('data-theme', theme)
}

export function setTheme(choice: ThemeChoice) {
  themeChoice.value = choice
  try {
    if (choice === 'system') safeStorage()?.removeItem(STORAGE_KEY)
    else safeStorage()?.setItem(STORAGE_KEY, choice)
  } catch {
    // 记不住也照样切换，只是刷新后回到跟随系统。
  }
  apply()
}

/** 在挂载应用之前调用，避免先闪一下浅色。系统切换深浅色时，跟随系统的页面同步变化。 */
export function initTheme() {
  themeChoice.value = readChoice(safeStorage())
  apply()
  darkQuery()?.addEventListener('change', () => {
    if (themeChoice.value === 'system') apply()
  })
}
