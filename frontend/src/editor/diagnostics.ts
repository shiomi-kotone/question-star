import type { Diagnostic, SurveyDefinition } from '@/protocol/survey'
import { allItems } from './operations'

/**
 * 编译问题说的是哪道题、哪个题组。消息本身常写“这道题”，列表里不写出是哪道就看不出来。
 * 题目用变量名（研究者在表达式和导出里认的名字），没有变量名时用题干；其他位置的消息自己已经说清楚了，返回 null。
 */
export function diagnosticSubject(definition: SurveyDefinition | null, diagnostic: Diagnostic): string | null {
  if (!definition) return null
  const { kind, id } = diagnostic.location
  if (kind === 'item') {
    const item = allItems(definition).find((candidate) => candidate.id === id)
    return item ? item.code || item.title || null : null
  }
  if (kind === 'block') return definition.blocks.find((block) => block.id === id)?.title || null
  return null
}
