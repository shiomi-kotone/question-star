import type { ResponseQuality } from '@/api/analysis'

/**
 * 答卷质量等级的显示（SEC-07）。等级由后端按“几种独立信号”算出：0 种正常，1 种存疑，2 种及以上高度存疑。
 * 这里只负责文案，不重新判断。
 */
export const qualityLabels: Record<string, string> = {
  ok: '正常',
  doubtful: '存疑',
  poor: '高度存疑',
}

export function qualityLabel(quality: ResponseQuality | null | undefined): string {
  if (!quality) return qualityLabels.ok
  return qualityLabels[quality.level] ?? quality.level
}

/** 抽屉里的一句话说明。 */
export function qualityNote(quality: ResponseQuality | null | undefined): string {
  if (!quality || quality.signals === 0) return '没有发现质量问题。'
  if (quality.signals === 1) return '发现 1 种质量信号，可能是偶然，看一眼原因再决定是否作废。'
  return `同时出现 ${quality.signals} 种独立的质量信号，很可能没有认真作答。是否作废由你决定。`
}
