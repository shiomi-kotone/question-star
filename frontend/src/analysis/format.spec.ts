import { describe, expect, it } from 'vitest'
import { formatCount, formatDateTime, formatDecimal, formatDuration, formatPercent, formatPValue, formatSigned, MISSING } from './format'

describe('数字格式', () => {
  it('百分比保留一位小数，缺失时不显示 0', () => {
    expect(formatPercent(33.333)).toBe('33.3%')
    expect(formatPercent(0)).toBe('0.0%')
    expect(formatPercent(null)).toBe(MISSING)
    expect(formatPercent(Number.NaN)).toBe(MISSING)
  })

  it('小数和千分位', () => {
    expect(formatDecimal(3.456)).toBe('3.46')
    expect(formatDecimal(undefined)).toBe(MISSING)
    expect(formatCount(1267)).toBe('1,267')
  })

  it('NPS 净值带符号', () => {
    expect(formatSigned(32)).toBe('+32')
    expect(formatSigned(-5.25)).toBe('-5.3')
    expect(formatSigned(0)).toBe('0')
    expect(formatSigned(null)).toBe(MISSING)
  })

  it('p 值太小时写成不等式', () => {
    expect(formatPValue(0.0004)).toBe('< 0.001')
    expect(formatPValue(0.0234)).toBe('0.023')
    expect(formatPValue(null)).toBe(MISSING)
  })
})

describe('时间格式', () => {
  it('用时按量级换单位', () => {
    expect(formatDuration(45_000)).toBe('45 秒')
    expect(formatDuration(185_000)).toBe('3 分 05 秒')
    expect(formatDuration(3_720_000)).toBe('1 时 02 分')
    expect(formatDuration(null)).toBe(MISSING)
    expect(formatDuration(-1)).toBe(MISSING)
  })

  it('时间按本地时区显示', () => {
    expect(formatDateTime(new Date(2026, 10, 9, 8, 5).toISOString())).toBe('2026-11-09 08:05')
    expect(formatDateTime(null)).toBe(MISSING)
    expect(formatDateTime('不是时间')).toBe(MISSING)
  })
})
