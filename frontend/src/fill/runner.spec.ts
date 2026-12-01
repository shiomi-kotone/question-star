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

describe('配额检查点（DST-10）', () => {
  function quotaRunner(run: (answers: Record<string, Value>) => Promise<boolean>, codes = ['年级'], everyPage = false) {
    return createRunner(definition, compiled, {
      assignments: { f_group: 'A' },
      hidden: {},
      seed: 's',
      initialAnswers: answered,
      checkpoint: { codes, everyPage, run },
    })
  }

  it('页上有配额题时先问，放行后才翻页', async () => {
    const run = vi.fn(async () => true)
    const runner = quotaRunner(run)
    // 第一页是知情同意，没有配额题，直接翻页
    expect(await runner.next()).toBe(true)
    expect(run).not.toHaveBeenCalled()
    expect(await runner.next()).toBe(true)
    expect(run).toHaveBeenCalledWith(answered)
    expect(runner.index.value).toBe(2)
  })

  it('名额已满时不翻页；出错时提示并留在原页', async () => {
    const screened = quotaRunner(async () => false, [], true)
    expect(await screened.next()).toBe(false)
    expect(screened.index.value).toBe(0)
    const failing = quotaRunner(async () => {
      throw { message: '网络断了' }
    }, [], true)
    expect(await failing.next()).toBe(false)
    expect(failing.assignError.value).toBe('网络断了')
    expect(failing.assigning.value).toBe(false)
  })
})

describe('服务端拒绝提交时定位到题目（FIL-04）', () => {
  function assignedRunner() {
    return createRunner(definition, compiled, { assignments: { f_group: 'B' }, hidden: {}, seed: 's', initialAnswers: answered })
  }

  it('把 details 里的题标上服务端的原话，并翻到第一道所在的页', () => {
    const runner = assignedRunner()
    runner.index.value = runner.pages.value.length - 1
    const located = runner.showServerProblems([
      { itemId: 'i_rely', message: '数值超出允许的范围' },
      { itemId: 'i_nps', message: '这道题必须回答' },
    ])
    expect(located).toBe(2)
    expect(runner.page.value?.block.id).toBe('b_usage')
    expect(runner.problems.value).toEqual([
      { itemId: 'i_rely', message: '数值超出允许的范围' },
      { itemId: 'i_nps', message: '这道题必须回答' },
    ])
  })

  it('不在当前路径上的题、格式不对的条目不标；一道都标不上时不改页码和已有提示', () => {
    const runner = assignedRunner()
    runner.index.value = 1
    const located = runner.showServerProblems([{ itemId: 'i_scene_a', message: '分到 A 组才有' }, { message: '没有题号' }, 'x', null])
    expect(located).toBe(0)
    expect(runner.index.value).toBe(1)
    expect(runner.problems.value).toEqual([])
  })

  it('改了出错的题后，这道题的提示消失', () => {
    const runner = assignedRunner()
    runner.showServerProblems([{ itemId: 'i_grade', message: '不是有效的选项' }])
    runner.setAnswer('年级', '2')
    expect(runner.problems.value).toEqual([])
  })
})
