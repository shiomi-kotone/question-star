import type { SurveyEvent } from '@/api/events'
import type { LifecycleAction } from '@/api/surveys'
import { stateLabels } from '@/stores/survey'
import { actionLabels } from './labels'

/** 概览页“动态”里的一行。同一天里连续的同类答卷事件合成一行。 */
export interface FeedEntry {
  key: string
  type: string
  text: string
  /** 合并了几件事，单独一件为 1。 */
  count: number
  /** 最早和最晚一件的时间；只有一件时相同。 */
  from: string
  to: string
  /** notice：需要留意的事，比如投放收满。 */
  tone: 'plain' | 'notice'
}

/** 这几类会成批出现，逐条列出会把别的动态挤出去。 */
const MERGED = new Set(['response.submitted', 'response.declined', 'response.withdrawn'])

const distributionVerbs: Record<string, string> = { open: '恢复了', paused: '暂停了', closed: '关闭了' }

function localDay(iso: string): string {
  const date = new Date(iso)
  return `${date.getFullYear()}-${date.getMonth()}-${date.getDate()}`
}

function text(value: unknown): string {
  return typeof value === 'string' ? value : ''
}

function number(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null
}

function who(event: SurveyEvent): string {
  return event.actor?.displayName ?? '系统'
}

/** events 按接口的顺序给（最新的在前），返回的行也是最新的在前。 */
export function groupEvents(events: readonly SurveyEvent[]): FeedEntry[] {
  const groups: SurveyEvent[][] = []
  for (const event of events) {
    const last = groups[groups.length - 1]
    if (last && MERGED.has(event.type) && last[0].type === event.type && localDay(last[0].at) === localDay(event.at)) last.push(event)
    else groups.push([event])
  }
  return groups.map((group) => ({
    key: String(group[0].id),
    type: group[0].type,
    text: describe(group),
    count: group.length,
    from: group[group.length - 1].at,
    to: group[0].at,
    tone: group[0].type === 'distribution.full' ? 'notice' : 'plain',
  }))
}

/** 从 JSON 文件导入（MGT-15）：写明来自哪份问卷的哪个版本，文件导出后被改过也要说。 */
function importedText(imported: Record<string, unknown>): string {
  const from = typeof imported.title === 'string' ? `，来自“${imported.title}”${typeof imported.version === 'string' ? imported.version : ''}` : ''
  const modified = imported.integrity === 'modified' ? '（文件导出后被改过）' : ''
  return `从 JSON 文件导入了问卷${from}${modified}`
}

/** 一组同类事件的说明。不认识的类型（以后的场景包、插件发的）原样显示类型名。 */
export function describe(group: readonly SurveyEvent[]): string {
  const event = group[0]
  const data = event.data ?? {}
  const count = group.length
  switch (event.type) {
    case 'survey.created':
      if (typeof data.template === 'string') return `${who(event)} 用模板“${data.template}”创建了问卷`
      if (data.imported && typeof data.imported === 'object') return `${who(event)} ${importedText(data.imported as Record<string, unknown>)}`
      return data.copiedFrom != null ? `${who(event)} 复制已有问卷，创建了这份问卷` : `${who(event)} 创建了问卷`
    case 'survey.published': {
      const version = number(data.version)
      const warnings = number(data.warnings) ?? 0
      const parts = [`${who(event)} 发布了${version !== null ? ` v${version}` : '新版本'}`]
      // 再次发布时记了相对上一版的改动（MGT-10）。
      const changes = data.changes && typeof data.changes === 'object' ? (data.changes as Record<string, unknown>) : null
      if (changes) {
        const total = (number(changes.safe) ?? 0) + (number(changes.attention) ?? 0) + (number(changes.breaking) ?? 0)
        const breaking = number(changes.breaking) ?? 0
        parts.push(total === 0 ? '内容和上一版相同' : `改了 ${total} 处${breaking > 0 ? `，其中 ${breaking} 处破坏性` : ''}`)
      }
      if (warnings > 0) parts.push(`确认了 ${warnings} 条提醒`)
      return parts.join('，')
    }
    case 'survey.rolled_back': {
      const version = number(data.version)
      return `${who(event)} 把草稿恢复成了${version !== null ? ` v${version} ` : '历史版本'}的内容`
    }
    case 'survey.state': {
      const action = text(data.action) as LifecycleAction
      if (actionLabels[action]) return `${who(event)} ${actionLabels[action]}`
      const state = stateLabels[text(data.state)]
      return state ? `${who(event)} 把问卷改为${state}` : `${who(event)} 改变了问卷状态`
    }
    case 'survey.trashed':
      return `${who(event)} 把问卷移入回收站`
    case 'survey.restored':
      return `${who(event)} 从回收站恢复了问卷`
    case 'response.submitted': {
      const flagged = group.filter((entry) => entry.data?.state === 'flagged').length
      return `收到 ${count} 份答卷${flagged > 0 ? `，其中 ${flagged} 份可疑` : ''}`
    }
    case 'response.declined':
      return `${count} 人没有同意知情同意书，直接结束`
    case 'response.withdrawn':
      return `填写者凭回执码撤回了 ${count} 份答卷`
    case 'response.invalidated':
      return `${who(event)} 把一份答卷标记为无效`
    case 'response.restored':
      return `${who(event)} 恢复了一份无效答卷`
    case 'distribution.created':
      return `${who(event)} 新建了投放“${text(data.name)}”`
    case 'distribution.state': {
      const verb = distributionVerbs[text(data.state)] ?? '修改了'
      return `${who(event)} ${verb}投放“${text(data.name)}”`
    }
    case 'distribution.full': {
      const max = number(data.maxResponses)
      return `投放“${text(data.name)}”收满了${max !== null ? ` ${max} 份` : ''}，不再接受新答卷`
    }
    default:
      return event.actor ? `${who(event)} · ${event.type}` : event.type
  }
}
