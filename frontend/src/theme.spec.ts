import { describe, expect, it } from 'vitest'
import { nextChoice, readChoice, resolveTheme } from './theme'

describe('主题', () => {
  it('跟随系统时按系统深浅决定，手动选择时不看系统', () => {
    expect(resolveTheme('system', true)).toBe('dark')
    expect(resolveTheme('system', false)).toBe('light')
    expect(resolveTheme('light', true)).toBe('light')
    expect(resolveTheme('dark', false)).toBe('dark')
  })

  it('按跟随系统、浅色、深色的顺序循环', () => {
    expect(nextChoice('system')).toBe('light')
    expect(nextChoice('light')).toBe('dark')
    expect(nextChoice('dark')).toBe('system')
  })

  it('本地存储没有、写了别的值或读不了时都按跟随系统', () => {
    expect(readChoice({ getItem: () => 'dark' })).toBe('dark')
    expect(readChoice({ getItem: () => null })).toBe('system')
    expect(readChoice({ getItem: () => 'purple' })).toBe('system')
    expect(readChoice(null)).toBe('system')
    expect(
      readChoice({
        getItem: () => {
          throw new Error('SecurityError')
        },
      }),
    ).toBe('system')
  })
})
