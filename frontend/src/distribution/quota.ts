import type { Quota } from '@/api/quotas'
import type { SurveyDefinition } from '@/protocol/survey'

/**
 * 配额（DST-10）的条件生成：选一道选择题和几个选项，拼出表达式。复杂的条件直接写表达式，
 * 规则见 docs/问卷协议.md 第五节，以后端按当前发布版本的检查为准。
 */
export interface QuotaVariable {
  code: string
  title: string
  /** 多选题：落进的意思是“选了其中一项”。 */
  multiple: boolean
  choices: Array<{ value: string; label: string }>
}

const SINGLE = new Set(['single_choice', 'dropdown'])

export function quotaVariables(definition: SurveyDefinition | null | undefined): QuotaVariable[] {
  if (!definition) return []
  const variables: QuotaVariable[] = []
  for (const block of definition.blocks) {
    for (const item of block.items) {
      if (!item.code) continue
      const choices = (item.props?.choices ?? []) as Array<{ value: string; label?: string }>
      if ((SINGLE.has(item.type) || item.type === 'multiple_choice') && choices.length > 0) {
        variables.push({
          code: item.code,
          title: item.title || item.code,
          multiple: item.type === 'multiple_choice',
          choices: choices.map((choice) => ({ value: String(choice.value), label: choice.label || String(choice.value) })),
        })
      } else if (item.type === 'yes_no') {
        variables.push({
          code: item.code,
          title: item.title || item.code,
          multiple: false,
          choices: [
            { value: 'true', label: '是' },
            { value: 'false', label: '否' },
          ],
        })
      }
    }
  }
  return variables
}

function literal(value: string, yesNo: boolean): string | null {
  if (yesNo) return value === 'true' || value === 'false' ? value : null
  // 表达式的字符串里不能有双引号和换行，这种选项请直接写表达式。
  return /["\\\n]/.test(value) ? null : `"${value}"`
}

/** 选的选项为空、或者选项值写不进表达式时返回 null。 */
export function buildCondition(variable: QuotaVariable, values: string[]): string | null {
  if (values.length === 0) return null
  const yesNo = variable.choices.length === 2 && variable.choices[0]!.value === 'true' && variable.choices[1]!.value === 'false'
  const literals = values.map((value) => literal(value, yesNo))
  if (literals.some((item) => item === null)) return null
  const name = `{${variable.code}}`
  if (variable.multiple) return literals.map((item) => `contains(${name}, ${item})`).join(' or ')
  return literals.length === 1 ? `${name} = ${literals[0]}` : `${name} in [${literals.join(', ')}]`
}

export const quotaStatusLabels: Record<Quota['status'], string> = {
  open: '还在收',
  full: '已满',
  inactive: '已停用',
}

/** 进度条的宽度，超过上限时按满格画（最终数量可能略超上限）。 */
export function quotaPercent(quota: Pick<Quota, 'filled' | 'limit'>): number {
  if (quota.limit <= 0) return 0
  return Math.min(100, Math.round((quota.filled / quota.limit) * 100))
}

/** “12 / 50”，超过时说明原因。 */
export function quotaCount(quota: Pick<Quota, 'filled' | 'limit'>): string {
  const base = `${quota.filled} / ${quota.limit}`
  return quota.filled > quota.limit ? `${base}（满额前已经在填的人仍能提交）` : base
}
