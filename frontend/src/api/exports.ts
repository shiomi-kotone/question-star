import { exportParams, filenameFromDisposition, type ExportOptions } from '@/analysis/export'
import type { AxiosResponse } from 'axios'
import { http, type ApiError } from './http'

/** 导出比普通接口慢，给足时间。 */
const EXPORT_TIMEOUT = 60000

/**
 * 导出答卷（RPT-01）。后端同步返回文件，这里用 blob 接住再触发下载。
 * 失败时响应体也是 blob，要读出里面的错误 JSON，所以自己判断状态码，不走拦截器的错误分支。
 */
export async function downloadExport(surveyId: number | string, options: ExportOptions): Promise<string> {
  return downloadFile(`/surveys/${surveyId}/exports`, { ...exportParams(options) }, options.format === 'spss' ? '答卷-SPSS.zip' : `答卷.${options.format}`)
}

/** 取一个文件接口的结果并触发下载，返回文件名。导出答卷和空跑的模拟数据（CHK-18）都用它。 */
export async function downloadFile(path: string, params: Record<string, string | number | undefined>, fallbackName: string): Promise<string> {
  const response = await http.get<Blob>(path, {
    params,
    responseType: 'blob',
    timeout: EXPORT_TIMEOUT,
    validateStatus: () => true,
  })
  return save(response, fallbackName)
}

/** 同上，用 POST 带请求体（可复现包 RPT-10 要带上分析页的选择）。 */
export async function postFile(path: string, body: unknown, fallbackName: string): Promise<string> {
  const response = await http.post<Blob>(path, body, { responseType: 'blob', timeout: EXPORT_TIMEOUT, validateStatus: () => true })
  return save(response, fallbackName)
}

async function save(response: AxiosResponse<Blob>, fallbackName: string): Promise<string> {
  if (response.status < 200 || response.status >= 300) throw await readError(response.data, response.status)
  const filename = filenameFromDisposition(response.headers['content-disposition'] as string | undefined, fallbackName)
  const url = URL.createObjectURL(response.data)
  try {
    const link = document.createElement('a')
    link.href = url
    link.download = filename
    document.body.appendChild(link)
    link.click()
    link.remove()
  } finally {
    // 点击后浏览器已经开始保存，稍后释放即可。
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
  return filename
}

async function readError(data: Blob | undefined, status: number): Promise<ApiError> {
  try {
    const parsed = JSON.parse(await (data as Blob).text()) as Partial<ApiError>
    if (parsed.code) return { code: parsed.code, message: parsed.message ?? '导出失败', details: parsed.details ?? [], traceId: parsed.traceId }
  } catch {
    // 不是 JSON，按状态码给一句话。
  }
  return { code: 'EXPORT_FAILED', message: `导出失败（HTTP ${status}），请稍后再试`, details: [] }
}
