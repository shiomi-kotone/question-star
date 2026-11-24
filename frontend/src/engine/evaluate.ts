// 对应功能：LOG-01 表达式语言
// 语法树解释器，和后端 com.wenqu.core.expr.Evaluator 逐函数对应（CHK-09）。
// 规格见 docs/问卷协议.md 第五节，两边都跑 protocol/conformance/ 的用例，改动语义时要一起改。
import type { Expr, Scope, Value, ValueMap, VarExpr } from './types'

const EPSILON = 1e-9

/** 只读对象自身的键。变量名可以是 constructor 这样的词，不能读到原型链上。 */
export function own<T>(map: Record<string, T>, key: string): T | null {
  return Object.hasOwn(map, key) ? (map[key] ?? null) : null
}

export function isMap(value: Value | undefined): value is ValueMap {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

export function evaluate(tree: Expr, scope: Scope): Value {
  if ('lit' in tree) {
    return tree.lit
  }
  if ('var' in tree) {
    return variable(tree, scope)
  }
  if ('list' in tree) {
    return tree.list.map((item) => evaluate(item, scope))
  }
  return operation(tree.op, tree.args, scope)
}

export function isTrue(value: Value): boolean {
  return value === true
}

function variable(node: VarExpr, scope: Scope): Value {
  const value = own(scope, node.var)
  if (node.path == null) {
    return value
  }
  return isMap(value) ? own(value, node.path) : null
}

function operation(op: string, args: Expr[], scope: Scope): Value {
  if (op === 'if') {
    return evaluate(args[isTrue(evaluate(args[0], scope)) ? 1 : 2], scope)
  }
  return apply(
    op,
    args.map((argument) => evaluate(argument, scope)),
  )
}

function apply(op: string, v: Value[]): Value {
  switch (op) {
    case 'and':
      return isTrue(v[0]) && isTrue(v[1])
    case 'or':
      return isTrue(v[0]) || isTrue(v[1])
    case 'not':
      return !isTrue(v[0])
    case '=':
      return same(v[0], v[1])
    case '!=':
      return v[0] !== null && v[1] !== null && !same(v[0], v[1])
    case '>':
    case '>=':
    case '<':
    case '<=':
      return order(op, v[0], v[1])
    case 'in': {
      const list = v[1]
      return v[0] !== null && Array.isArray(list) && includes(list, v[0])
    }
    case '+':
    case '-':
    case '*':
    case '/':
    case '%':
      return arithmetic(op, v[0], v[1])
    case 'neg':
      return typeof v[0] === 'number' ? -v[0] : null
    case 'count':
      return flatten(v).length
    case 'sum':
    case 'avg':
    case 'min':
    case 'max':
      return aggregate(op, numbers(v))
    case 'round':
      return round(v)
    case 'len':
      return length(v[0])
    case 'contains':
      return contains(v[0], v[1])
    case 'isEmpty':
      return isEmpty(v[0])
    default:
      throw new Error(`未知运算：${op}`)
  }
}

function same(left: Value, right: Value): boolean {
  if (typeof left === 'number' && typeof right === 'number') {
    return Math.abs(left - right) < EPSILON
  }
  const comparable = (typeof left === 'string' && typeof right === 'string') || (typeof left === 'boolean' && typeof right === 'boolean')
  return comparable && left === right
}

function compare<T extends number | string>(left: T, right: T): number {
  return left < right ? -1 : left > right ? 1 : 0
}

function order(op: string, left: Value, right: Value): boolean {
  let sign: number
  if (typeof left === 'number' && typeof right === 'number') {
    sign = compare(left, right)
  } else if (typeof left === 'string' && typeof right === 'string') {
    sign = compare(left, right)
  } else {
    return false
  }
  switch (op) {
    case '>':
      return sign > 0
    case '>=':
      return sign >= 0
    case '<':
      return sign < 0
    default:
      return sign <= 0
  }
}

function includes(list: Value[], value: Value): boolean {
  return list.some((item) => same(item, value))
}

function arithmetic(op: string, left: Value, right: Value): Value {
  if (typeof left !== 'number' || typeof right !== 'number') {
    return null
  }
  if ((op === '/' || op === '%') && right === 0) {
    return null
  }
  let result: number
  switch (op) {
    case '+':
      result = left + right
      break
    case '-':
      result = left - right
      break
    case '*':
      result = left * right
      break
    case '/':
      result = left / right
      break
    default:
      result = left % right
  }
  return Number.isFinite(result) ? result : null
}

function flatten(values: Value[]): Value[] {
  const flat: Value[] = []
  values.forEach((value) => collect(value, flat))
  return flat
}

function collect(value: Value, into: Value[]): void {
  if (Array.isArray(value)) {
    value.forEach((item) => collect(item, into))
  } else if (isMap(value)) {
    Object.values(value).forEach((item) => collect(item, into))
  } else if (value !== null) {
    into.push(value)
  }
}

function numbers(values: Value[]): number[] {
  return flatten(values).filter((value): value is number => typeof value === 'number')
}

function aggregate(op: string, values: number[]): Value {
  if (values.length === 0) {
    return null
  }
  let total = 0
  let smallest = Number.POSITIVE_INFINITY
  let largest = Number.NEGATIVE_INFINITY
  for (const value of values) {
    total += value
    smallest = Math.min(smallest, value)
    largest = Math.max(largest, value)
  }
  switch (op) {
    case 'sum':
      return total
    case 'avg':
      return total / values.length
    case 'min':
      return smallest
    default:
      return largest
  }
}

function round(values: Value[]): Value {
  const value = values[0]
  if (typeof value !== 'number') {
    return null
  }
  const given = values[1]
  const digits = values.length > 1 && typeof given === 'number' ? given : 0
  const scale = Math.pow(10, digits)
  return Math.floor(value * scale + 0.5) / scale
}

function length(value: Value): number {
  if (typeof value === 'string' || Array.isArray(value)) {
    return value.length
  }
  return isMap(value) ? Object.keys(value).length : 0
}

function contains(haystack: Value, needle: Value): boolean {
  if (needle === null) {
    return false
  }
  if (Array.isArray(haystack)) {
    return includes(haystack, needle)
  }
  return typeof haystack === 'string' && typeof needle === 'string' && haystack.includes(needle)
}

function isEmpty(value: Value): boolean {
  return value === null || value === '' || (Array.isArray(value) && value.length === 0) || (isMap(value) && Object.keys(value).length === 0)
}
