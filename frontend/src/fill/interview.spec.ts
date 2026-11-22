import { describe, expect, it } from 'vitest'
import { defineComponent, h, provide } from 'vue'
import { formatAnswer } from '@/analysis/answers'
import { renderHtml } from '@/components/ui/testing'
import type { Item } from '@/protocol/survey'
import { findQuestionType } from '@/questions/registry'
import InterviewWidget from '@/questions/widgets/InterviewWidget.vue'
import {
  applyReply,
  finished,
  hasInterviewText,
  interviewContextKey,
  interviewStage,
  maxFollowUps,
  parseInterview,
  requestBody,
  shouldAskAgain,
  withReply,
  withText,
  withTurn,
  type InterviewContext,
  type InterviewValue,
} from './interview'

const item: Item = { id: 'i1', code: '担忧', type: 'ai.interview', title: '你最担心什么？', props: { maxFollowUps: 2 } }
const issued = { question: '能具体说说吗？', model: 'm', promptVersion: 'interview-1', sig: 's1' }

describe('访谈题答案（AI-11）', () => {
  it('旧数据的纯字符串按只有正文处理，认不出的格式当空答案', () => {
    expect(parseInterview('担心依赖')).toEqual({ text: '担心依赖', turns: [] })
    expect(parseInterview(undefined)).toEqual({ text: '', turns: [] })
    expect(parseInterview(['x'])).toEqual({ text: '', turns: [] })
    expect(parseInterview({ text: 'a', turns: [{ question: 'q？' }], done: true })).toEqual({ text: 'a', turns: [], done: true })
  })

  it('有正文才算答了', () => {
    expect(hasInterviewText({ text: '  ', turns: [] })).toBe(false)
    expect(hasInterviewText({ text: '有', turns: [] })).toBe(true)
    expect(hasInterviewText('旧答案')).toBe(true)
    expect(findQuestionType('ai.interview')?.isAnswered({ text: '有', turns: [] }, item)).toBe(true)
    expect(findQuestionType('ai.interview')?.widget).toBe(InterviewWidget)
  })

  it('追问次数缺省 2，限制在 0～3', () => {
    expect(maxFollowUps({ ...item, props: {} })).toBe(2)
    expect(maxFollowUps({ ...item, props: { maxFollowUps: 9 } })).toBe(3)
    expect(maxFollowUps({ ...item, props: { maxFollowUps: -2 } })).toBe(0)
  })
})

describe('对话状态流转', () => {
  const start: InterviewValue = { text: '怕不思考', turns: [] }

  it('写回答 → 等待 → 回复 → 再等 → 轮数用完结束', () => {
    expect(interviewStage(withText(start, '怕不思考'), 2, false)).toBe('compose')
    expect(interviewStage(start, 2, true)).toBe('waiting')

    const first = applyReply(start, { followUp: '能具体说说吗？', done: false, turn: issued })
    expect(first.turns).toEqual([{ question: '能具体说说吗？', answer: '', model: 'm', promptVersion: 'interview-1', sig: 's1' }])
    expect(interviewStage(first, 2, false)).toBe('reply')

    const replied = withReply(first, '写作业时')
    expect(shouldAskAgain(replied, 2)).toBe(true)
    const second = applyReply(replied, { followUp: '为什么？', done: false, turn: { ...issued, question: '为什么？', sig: 's2' } })
    expect(interviewStage(second, 2, false)).toBe('reply')

    const last = withReply(second, '懒')
    expect(shouldAskAgain(last, 2)).toBe(false)
    expect(interviewStage(finished(last), 2, false)).toBe('finished')
    // 刷新时请求没回来也按结束处理，不会又出现发送按钮。
    expect(interviewStage(last, 2, false)).toBe('finished')
  })

  it('服务端说不追问时结束', () => {
    const done = applyReply(start, { followUp: null, done: true })
    expect(done).toEqual({ text: '怕不思考', turns: [], done: true })
    expect(interviewStage(done, 2, false)).toBe('finished')
    expect(applyReply(start, { followUp: '问？', done: false, turn: null }).done).toBe(true)
  })

  it('跳过就是空回复加结束', () => {
    const skipped = finished(withReply(withTurn(start, issued), ''))
    expect(skipped.turns[0]?.answer).toBe('')
    expect(interviewStage(skipped, 2, false)).toBe('finished')
    expect(shouldAskAgain(withReply(withTurn(start, issued), ''), 2)).toBe(false)
  })

  it('maxFollowUps 为 0 时直接结束', () => {
    expect(interviewStage(start, 0, false)).toBe('finished')
  })

  it('请求体带签名，不带本机的 done', () => {
    const value = finished(withTurn(start, issued))
    expect(requestBody('i1', value)).toEqual({
      itemId: 'i1',
      text: '怕不思考',
      turns: [{ question: '能具体说说吗？', answer: '', model: 'm', promptVersion: 'interview-1', sig: 's1' }],
    })
  })
})

function withContext(context: InterviewContext | null, props: Record<string, unknown>) {
  return defineComponent({
    setup() {
      if (context) provide(interviewContextKey, context)
      return () => h(InterviewWidget, { item, ...props })
    },
  })
}

const enabled: InterviewContext = { enabled: () => true, ask: async () => ({ followUp: null, done: true }) }

describe('InterviewWidget', () => {
  it('没有上下文（编辑画布）时是普通多行文本框，没有发送按钮', async () => {
    const { html } = await renderHtml(withContext(null, { modelValue: '旧答案' }))
    expect(html).toContain('<textarea')
    expect(html).toContain('旧答案')
    expect(html).not.toContain('发送')
  })

  it('追问不可用或只读时也是普通文本框', async () => {
    const off = await renderHtml(withContext({ ...enabled, enabled: () => false }, { modelValue: { text: 'a', turns: [] } }))
    expect(off.html).not.toContain('发送')
    const readonly = await renderHtml(withContext(enabled, { modelValue: { text: 'a', turns: [] }, readonly: true }))
    expect(readonly.html).not.toContain('发送')
    expect(readonly.html).toContain('disabled')
  })

  it('可用时有发送按钮，空回答时禁用', async () => {
    const empty = await renderHtml(withContext(enabled, { modelValue: undefined }))
    expect(empty.html).toMatch(/<button[^>]*disabled[^>]*>发送<\/button>/)
    const written = await renderHtml(withContext(enabled, { modelValue: { text: '怕不思考', turns: [] } }))
    expect(written.html).toMatch(/<button[^>]*>发送<\/button>/)
    expect(written.html).not.toMatch(/<button[^>]*disabled[^>]*>发送<\/button>/)
  })

  it('有追问时显示对话、回复框和跳过；结束后显示谢谢', async () => {
    const pending = { text: '怕不思考', turns: [{ ...issued, answer: '' }] }
    const reply = await renderHtml(withContext(enabled, { modelValue: pending }))
    expect(reply.html).toContain('AI 追问')
    expect(reply.html).toContain('能具体说说吗？')
    expect(reply.html).toContain('回复')
    expect(reply.html).toContain('跳过')
    expect(reply.html).not.toContain('发送')

    const done = await renderHtml(withContext(enabled, { modelValue: { ...pending, done: true } }))
    expect(done.html).toContain('（跳过）')
    expect(done.html).toContain('谢谢，可以继续下一题')
    expect(done.html).not.toContain('<textarea')
  })
})

describe('答卷详情里的访谈题（AI-13）', () => {
  it('有追问时显示对话和模型，旧字符串照常显示', () => {
    expect(formatAnswer(item, '旧答案')).toEqual({ kind: 'text', text: '旧答案' })
    expect(formatAnswer(item, { text: '只有正文', turns: [] })).toEqual({ kind: 'text', text: '只有正文' })
    expect(
      formatAnswer(item, {
        text: '怕不思考',
        turns: [
          { question: '能具体说说吗？', answer: '写作业时', model: 'm', promptVersion: 'interview-1' },
          { question: '为什么？', answer: '', model: 'm2', promptVersion: 'interview-1' },
        ],
      }),
    ).toEqual({
      kind: 'interview',
      text: '怕不思考',
      turns: [
        { question: '能具体说说吗？', answer: '写作业时', model: 'm' },
        { question: '为什么？', answer: null, model: 'm2' },
      ],
    })
  })
})
