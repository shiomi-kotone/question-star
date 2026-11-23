/** 导出答卷（RPT-01）的参数和文件名，不依赖组件，便于单独测试。 */

/** spss（RPT-02）下载一个 zip：原始值的 CSV 和读取它的 SPSS 语法。 */
export type ExportFormat = 'csv' | 'xlsx' | 'spss'

export interface ExportOptions {
  format: ExportFormat
  /** true 导出选项文字，false 导出选项值和数字。 */
  labels: boolean
  /** 是否连无效答卷一起导出。 */
  includeInvalid: boolean
  versionId?: number
}

export interface ExportParams {
  format: ExportFormat
  labels: 'true' | 'false'
  states: string
  versionId?: number
}

/** 缺省导出已完成和可疑的答卷，测试答卷后端一律不导出。 */
export function exportParams(options: ExportOptions): ExportParams {
  const states = ['submitted', 'flagged', ...(options.includeInvalid ? ['invalid'] : [])]
  const params: ExportParams = { format: options.format, labels: options.labels ? 'true' : 'false', states: states.join(',') }
  if (options.versionId !== undefined) params.versionId = options.versionId
  return params
}

/**
 * 从 Content-Disposition 取文件名：优先 RFC 5987 的 filename*=UTF-8''…（中文文件名在这里），
 * 其次 filename="…"，都没有时用 fallback。
 */
export function filenameFromDisposition(header: string | null | undefined, fallback: string): string {
  if (!header) return fallback
  const extended = /filename\*\s*=\s*([^']*)'[^']*'([^;]+)/i.exec(header)
  if (extended) {
    try {
      return decodeURIComponent(extended[2].trim().replace(/^"|"$/g, ''))
    } catch {
      // 编码坏了就退回普通的 filename。
    }
  }
  const plain = /filename\s*=\s*("([^"]*)"|[^;]+)/i.exec(header)
  if (plain) return (plain[2] ?? plain[1]).trim() || fallback
  return fallback
}
