import { readFileSync } from 'node:fs'
import { describe, expect, it, vi } from 'vitest'
import type { Compiled, Value } from '@/engine/types'
import type { SurveyDefinition } from '@/protocol/survey'
import { createRunner } from './runner'

// 共享样例问卷：b_consent → b_profile → 用过 AI 时进随机分组 f_group（A → b_frame_a，B → b_frame_b）→ b_usage → b_end。
const definition = JSON.parse(readFileSync('../protocol/samples/survey-ai-study.json', 'utf8')) as SurveyDefinition
const compiled = JSON.parse(readFileSync('../protocol/conformance/generated/survey-ai-study.json', 'utf8')) as Compiled
const answered: Record<string, Value> = { 知情同意: true, 年级: '1', 用过AI: true }

function lazyRunner(resolveAssignment: (answers: Record<string, Value>) => Promise<Record<string, Value>>, initialAnswers = answered) {
  return createRunner(definition, compiled, { assignments: {}, hidden: {}, seed: 's', initialAnswers, resolveAssignment })
}

describe('随机分组走到时才分配（LOG-15）', () => {
  it('没分配时页面停在随机分组前，最后一页不是提交页', () => {
    const runner = lazyRunner(vi.fn())
    expect(runner.pages.value.map((page) => page.block.id)).toEqual(['b_consent', 'b_profile'])
    expect(runner.pending.value).toBe('f_group')
    runner.index.value = 1
    expect(runner.isLast.value).toBe(false)
    expect(runner.ending.value).toBeNull()
  })

  it('翻过随机分组前的最后一页时请服务端分配，再进入分到的组', async () => {
    const resolve = vi.fn(async () => ({ f_group: 'B' }))
    const runner = lazyRunner(resolve)
    runner.index.value = 1

    const moved = await runner.next()

    expect(moved).toBe(true)
    expect(resolve).toHaveBeenCalledWith(answered)
    expect(runner.pending.value).toBeNull()
    expect(runner.page.value?.block.id).toBe('b_frame_b')
    expect(runner.pages.value.map((page) => page.block.id)).not.toContain('b_frame_a')
  })

  it('没走到随机分组的人不请求分配', async () => {
    const resolve = vi.fn(async () => ({ f_group: 'A' }))
    const runner = lazyRunner(resolve, { 知情同意: true, 年级: '1', 用过AI: false })
    expect(runner.pending.value).toBeNull()
    runner.index.value = 1
    await runner.next()
    expect(resolve).not.toHaveBeenCalled()
    expect(runner.page.value?.block.id).toBe('b_reason')
  })

  it('本页没答完时先报必答，不请求分配', async () => {
    const resolve = vi.fn(async () => ({ f_group: 'A' }))
    const runner = lazyRunner(resolve, { 知情同意: true, 用过AI: true })
    runner.index.value = 1
    expect(await runner.next()).toBe(false)
    expect(resolve).not.toHaveBeenCalled()
    expect(runner.problems.value.map((problem) => problem.message)).toContain('这道题必须回答')
  })

  it('分配失败时留在本页并给出原因', async () => {
    const runner = lazyRunner(async () => {
      throw { message: '网络不太好' }
    })
    runner.index.value = 1
    expect(await runner.next()).toBe(false)
    expect(runner.assignError.value).toBe('网络不太好')
    expect(runner.page.value?.block.id).toBe('b_profile')
    expect(runner.assigning.value).toBe(false)
  })

  it('作者预览不给分配函数，随机分组按选好的组走，不会停下', () => {
    const runner = createRunner(definition, compiled, { assignments: { f_group: 'A' }, hidden: {}, seed: 's', initialAnswers: answered })
    expect(runner.pending.value).toBeNull()
    expect(runner.pages.value.map((page) => page.block.id)).toContain('b_frame_a')
  })
})
