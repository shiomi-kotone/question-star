import { describe, expect, it } from 'vitest'
import { fileProblem, parseFile, sortedNotes, sourceLine } from './surveyFile'

describe('问卷文件', () => {
  it('选中文件后先看大小', () => {
    expect(fileProblem({ name: 'a.json', size: 0 })).toBe('“a.json”是空文件')
    expect(fileProblem({ name: 'a.json', size: 2 * 1024 * 1024 + 1 })).toContain('超过 2 MB')
    expect(fileProblem({ name: 'a.json', size: 2 * 1024 * 1024 })).toBeNull()
  })

  it('解析 JSON，去掉记事本加的 BOM', () => {
    expect(parseFile('\uFEFF{"format":"wenqu.survey"}')).toEqual({ ok: true, value: { format: 'wenqu.survey' } })
    expect(parseFile('{"format":')).toEqual({ ok: false, message: '文件不是有效的 JSON，可能不完整或者被改坏了' })
  })

  it('来源说明和提示的顺序', () => {
    expect(sourceLine(null)).toBe('')
    const exportedAt = new Date(2026, 10, 22, 16, 56).toISOString()
    expect(sourceLine({ title: '课程反馈', kind: 'survey', version: '第 2 版', number: 2, exportedAt })).toBe('来自“课程反馈”第 2 版，2026-11-22 16:56 导出')
    expect(sourceLine({ title: null, kind: null, version: null, number: null, exportedAt: null })).toBe('来自一份问卷')
    const notes = sortedNotes([
      { level: 'info', text: '甲' },
      { level: 'warning', text: '乙' },
      { level: 'info', text: '丙' },
      { level: 'warning', text: '丁' },
    ])
    expect(notes.map((note) => note.text)).toEqual(['乙', '丁', '甲', '丙'])
  })
})
