import { allItems } from '@/editor/operations'
import type { Classification, Item, SurveyDefinition } from '@/protocol/survey'

/** 框架归类（AI-23）的纯函数，页面和测试共用。 */

export const FRAMEWORK_KEY = 'pkg.framework'

export function frameworkSlug(definition: SurveyDefinition | null): string {
  const value = definition?.extensions?.[FRAMEWORK_KEY] as { slug?: unknown } | undefined
  return typeof value?.slug === 'string' ? value.slug : ''
}

export function setFramework(definition: SurveyDefinition, slug: string): void {
  const extensions = { ...(definition.extensions ?? {}) }
  if (slug) extensions[FRAMEWORK_KEY] = { slug }
  else delete extensions[FRAMEWORK_KEY]
  if (Object.keys(extensions).length > 0) definition.extensions = extensions
  else delete definition.extensions
}

/** 要归类的题：作答题，量表原题除外（它们的维度由量表决定）。 */
export function classifiableItems(definition: SurveyDefinition): Item[] {
  return allItems(definition).filter((item) => item.code && item.type !== 'note' && item.origin?.type !== 'scale')
}

/** 只有已确认、且属于当前框架的归类才算数。 */
export function confirmedFor(item: Item, slug: string): Classification | null {
  const classification = item.classification
  return classification?.framework === slug && classification.status === 'confirmed' ? classification : null
}

export interface DimensionCount {
  total: number
  positive: number
  reverse: number
}

export function classificationSummary(items: Item[], slug: string, dimensionIds: string[]): { byDimension: Record<string, DimensionCount>; unclassified: number } {
  const byDimension: Record<string, DimensionCount> = Object.fromEntries(dimensionIds.map((id) => [id, { total: 0, positive: 0, reverse: 0 }]))
  let unclassified = 0
  for (const item of items) {
    const classification = confirmedFor(item, slug)
    const count = classification?.dimension ? byDimension[classification.dimension] : undefined
    if (!count) {
      unclassified++
      continue
    }
    count.total++
    if (classification?.direction === 'reverse') count.reverse++
    else count.positive++
  }
  return { byDimension, unclassified }
}
