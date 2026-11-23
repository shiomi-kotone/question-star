import { describe, expect, it } from 'vitest'
import { fillReminder, importProblems, isEmail, linkTable, mailtoHref, personalLink, remindable, reminderText } from './roster'
import { embedSnippet } from './embed'

describe('名单和催答（DST-12、14）', () => {
  it('个人链接和复制用的表格', () => {
    expect(personalLink('http://localhost:5173', 'abcd2345', 'k3m9p2q7rs')).toBe('http://localhost:5173/f/abcd2345/k3m9p2q7rs')
    expect(linkTable([{ label: '张三', code: 'aaaaaaaaaa' }, { label: '李四', code: 'bbbbbbbbbb' }], 'http://x', 'c')).toBe(
      '张三\thttp://x/f/c/aaaaaaaaaa\n李四\thttp://x/f/c/bbbbbbbbbb',
    )
  })

  it('提醒模板只换认识的字段', () => {
    const text = fillReminder('{名字}：《{问卷}》{截止} {链接} {别的}', { name: '张三', title: '睡眠调查', link: 'http://x/f/c/a', closesAt: null })
    expect(text).toBe('张三：《睡眠调查》 http://x/f/c/a {别的}')
    expect(fillReminder('{截止}', { name: '', title: '', link: '', closesAt: '2026-12-01T04:00:00Z' })).toMatch(/^（.+ 截止）$/)
  })

  it('邮箱才能用邮件程序打开，正文要编码', () => {
    expect(isEmail('a.b@example.com')).toBe(true)
    expect(isEmail('13800000000')).toBe(false)
    expect(isEmail('a@b')).toBe(false)
    expect(isEmail(null)).toBe(false)
    expect(mailtoHref('a@example.com', '提醒', '第一行\n链接 http://x/?a=1&b=2')).toBe(
      'mailto:a@example.com?subject=%E6%8F%90%E9%86%92&body=%E7%AC%AC%E4%B8%80%E8%A1%8C%0A%E9%93%BE%E6%8E%A5%20http%3A%2F%2Fx%2F%3Fa%3D1%26b%3D2',
    )
  })

  it('能不能提醒、提醒记录、导入问题', () => {
    expect(remindable({ status: 'started' })).toBe(true)
    expect(remindable({ status: 'finished' })).toBe(false)
    expect(remindable({ status: 'revoked' })).toBe(false)
    expect(reminderText({ reminders: 0, lastRemindedAt: null })).toBe('没提醒过')
    expect(reminderText({ reminders: 2, lastRemindedAt: '2026-11-20T02:00:00Z' })).toMatch(/^提醒过 2 次，上次 /)
    expect(importProblems([{ line: 3, message: '重复' }, { line: 0, message: '太多' }, { nope: 1 }])).toEqual(['第 3 行：重复', '太多'])
    expect(importProblems(undefined)).toEqual([])
  })
})

describe('网页嵌入（DST-15）', () => {
  it('iframe 的属性要转义，高度限制在合理范围', () => {
    const snippet = embedSnippet({ origin: 'http://localhost:5173', code: 'abcd2345', title: '"我的"<问卷>', height: 99999, autoHeight: false })
    expect(snippet).toBe(
      '<iframe id="wenqu-abcd2345" src="http://localhost:5173/f/abcd2345?embed=1" title="&quot;我的&quot;&lt;问卷&gt;" width="100%" height="4000" style="border:0;max-width:100%" loading="lazy"></iframe>',
    )
  })

  it('自动高度的脚本只认这个站点和这个 iframe', () => {
    const snippet = embedSnippet({ origin: 'http://localhost:5173', code: 'abcd2345', title: '问卷', height: 600, autoHeight: true })
    expect(snippet).toContain('height="600"')
    expect(snippet).toContain('event.origin !== "http://localhost:5173"')
    expect(snippet).toContain('event.data.type !== "wenqu:height"')
    expect(snippet).toContain('event.source === frame.contentWindow')
  })
})
