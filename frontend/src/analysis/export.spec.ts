import { describe, expect, it } from 'vitest'
import { exportParams, filenameFromDisposition } from './export'

describe('exportParams', () => {
  it('缺省导出已提交和可疑的答卷', () => {
    expect(exportParams({ format: 'csv', labels: false, includeInvalid: false })).toEqual({ format: 'csv', labels: 'false', states: 'submitted,flagged' })
  })

  it('勾选后加上无效答卷，带上版本', () => {
    expect(exportParams({ format: 'xlsx', labels: true, includeInvalid: true, versionId: 3 })).toEqual({
      format: 'xlsx',
      labels: 'true',
      states: 'submitted,flagged,invalid',
      versionId: 3,
    })
  })
})

describe('filenameFromDisposition', () => {
  it('优先取 RFC 5987 编码的中文文件名', () => {
    const header = "attachment; filename=\"=?UTF-8?Q?x?=\"; filename*=UTF-8''%E9%A3%9F%E5%A0%82-%E7%AD%94%E5%8D%B7-20261117.csv"
    expect(filenameFromDisposition(header, 'x.csv')).toBe('食堂-答卷-20261117.csv')
  })

  it('没有 filename* 时取 filename', () => {
    expect(filenameFromDisposition('attachment; filename="report.xlsx"', 'x.xlsx')).toBe('report.xlsx')
    expect(filenameFromDisposition('attachment; filename=report.csv', 'x.csv')).toBe('report.csv')
  })

  it('没有响应头或编码坏了时用备用名', () => {
    expect(filenameFromDisposition(undefined, '答卷.csv')).toBe('答卷.csv')
    expect(filenameFromDisposition("attachment; filename*=UTF-8''%E9%A3", '答卷.csv')).toBe('答卷.csv')
  })
})
