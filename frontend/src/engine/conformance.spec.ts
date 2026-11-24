// 覆盖功能：NFR-02 一致性、LOG-01 表达式语言、LOG-03 显示逻辑、LOG-04 跳转逻辑、LOG-05 条件结束、LOG-07 计算变量、LOG-12 动态必填和禁用
// 跑 protocol/conformance 的共享用例（CHK-09），后端的 ConformanceTest 跑同一批。
import { readFileSync } from 'node:fs'
import { basename, resolve } from 'node:path'
import { describe, expect, it } from 'vitest'
import { evaluate } from './evaluate'
import { walk } from './walk'
import type { Compiled, Expr, Scope, Value, ValueMap, WalkResult } from './types'

interface ExpressionCase {
  name: string
  source: string
  scope: Scope
  expected: Value
}

interface WalkExpected {
  path: string[]
  items: string[]
  ending: string | null
  /** 停在哪个还没分配的随机分组前（走到时才分配，LOG-15），没停下时为 null 或省略。 */
  pending?: string | null
  computed?: Scope
  required?: string[]
  disabled?: string[]
}

interface WalkCase {
  survey: string
  name: string
  answers?: Record<string, Value>
  hidden?: Record<string, Value>
  assignments?: Record<string, Value>
  stopAtUnassigned?: boolean
  expected: WalkExpected
}

const EPSILON = 1e-9
const root = resolve(process.cwd(), '../protocol/conformance')

function readJson<T>(path: string): T {
  return JSON.parse(readFileSync(resolve(root, path), 'utf8')) as T
}

function isMap(value: Value): value is ValueMap {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

/** 数字按 1e-9 容差比较，列表和矩阵深比较，和后端 sameValue 一致。 */
function sameValue(expected: Value, actual: Value): boolean {
  if (typeof expected === 'number' && typeof actual === 'number') {
    return Math.abs(expected - actual) < EPSILON
  }
  if (Array.isArray(expected) && Array.isArray(actual)) {
    return expected.length === actual.length && expected.every((item, index) => sameValue(item, actual[index]))
  }
  if (isMap(expected) && isMap(actual)) {
    const keys = Object.keys(expected)
    return (
      keys.length === Object.keys(actual).length &&
      keys.every((key) => Object.hasOwn(actual, key) && sameValue(expected[key], actual[key]))
    )
  }
  return expected === actual
}

function assertSame(field: string, expected: Value, actual: Value): void {
  expect(sameValue(expected, actual), `${field} 期望 ${JSON.stringify(expected)}，实际 ${JSON.stringify(actual)}`).toBe(true)
}

function checkWalk(expected: WalkExpected, result: WalkResult): void {
  expect(result.path).toEqual(expected.path)
  expect(result.items.map((item) => item.id)).toEqual(expected.items)
  expect(result.ending).toBe(expected.ending)
  expect(result.pending).toBe(expected.pending ?? null)
  if (expected.required) {
    expect(result.items.filter((item) => item.required).map((item) => item.id)).toEqual(expected.required)
  }
  if (expected.disabled) {
    expect(result.items.filter((item) => !item.enabled).map((item) => item.id)).toEqual(expected.disabled)
  }
  for (const [key, value] of Object.entries(expected.computed ?? {})) {
    assertSame(`computed.${key}`, value, result.computed[key] ?? null)
  }
}

describe('表达式一致性', () => {
  const cases = readJson<ExpressionCase[]>('expressions.json')
  const trees = readJson<Record<string, Expr>>('generated/expressions.json')

  it.each(cases.map((testCase) => [testCase.name, testCase] as const))('%s', (name, testCase) => {
    assertSame(name, testCase.expected, evaluate(trees[name], testCase.scope))
  })
})

describe('走查一致性', () => {
  const cases = readJson<WalkCase[]>('walks.json')

  it.each(cases.map((testCase) => [testCase.name, testCase] as const))('%s', (_name, testCase) => {
    const compiled = readJson<Compiled>(`generated/${basename(testCase.survey)}`)
    const result = walk(compiled, {
      answers: testCase.answers ?? {},
      hidden: testCase.hidden ?? {},
      assignments: testCase.assignments ?? {},
    }, { stopAtUnassigned: testCase.stopAtUnassigned === true })
    checkWalk(testCase.expected, result)
  })
})
