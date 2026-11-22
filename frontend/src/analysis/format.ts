/** 页面上数字和时间的统一写法。缺失的值一律显示破折号，不显示 0。 */

export const MISSING = '—'

function isNumber(value: number | null | undefined): value is number {
  return typeof value === 'number' && Number.isFinite(value)
}

/** value 已经是百分数，比如 33.3 表示 33.3%。 */
export function formatPercent(value: number | null | undefined, digits = 1): string {
  return isNumber(value) ? `${value.toFixed(digits)}%` : MISSING
}

export function formatDecimal(value: number | null | undefined, digits = 2): string {
  return isNumber(value) ? value.toFixed(digits) : MISSING
}

export function formatCount(value: number | null | undefined): string {
  return isNumber(value) ? value.toLocaleString('en-US') : MISSING
}

/** NPS 净值带正负号。 */
export function formatSigned(value: number | null | undefined): string {
  if (!isNumber(value)) return MISSING
  const rounded = Number(value.toFixed(1))
  return rounded > 0 ? `+${rounded}` : String(rounded)
}

export function formatDuration(ms: number | null | undefined): string {
  if (!isNumber(ms) || ms < 0) return MISSING
  const seconds = Math.round(ms / 1000)
  if (seconds < 60) return `${seconds} 秒`
  const minutes = Math.floor(seconds / 60)
  if (minutes < 60) return `${minutes} 分 ${String(seconds % 60).padStart(2, '0')} 秒`
  return `${Math.floor(minutes / 60)} 时 ${String(minutes % 60).padStart(2, '0')} 分`
}

/** 接口给的是 UTC 时间，页面按本地时区显示。 */
export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return MISSING
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return MISSING
  const pad = (part: number) => String(part).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

export function formatPValue(value: number | null | undefined): string {
  if (!isNumber(value)) return MISSING
  return value < 0.001 ? '< 0.001' : value.toFixed(3)
}
