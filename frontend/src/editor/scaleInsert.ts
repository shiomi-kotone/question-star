import { localText, type ScaleDefinition, type ScaleItem } from '@/api/scales'
import type { Block, Choice, SurveyDefinition } from '@/protocol/survey'
import { addBlock, addItem, allItems } from './operations'

const MAX_CODE_LENGTH = 64

/** 插入前的检查，全部通过才动问卷，避免留下插了一半的题组（EDT-14、SCL-05）。 */
export function assertInsertable(definition: SurveyDefinition, scale: ScaleDefinition, textHashes: Record<string, string>): void {
  if (scale.kind !== 'instrument' || !scale.items?.length) throw new Error('只有成熟量表才能插入问卷')
  if (scale.license.usage !== 'embed') throw new Error('这份量表的授权不允许内置使用')
  if (allItems(definition).some((item) => item.origin?.type === 'scale' && item.origin.scaleId === scale.id)) {
    throw new Error(`“${localText(scale.name)}”已经插入过这份问卷了`)
  }
  for (const item of scale.items) {
    if (!scale.responseScales?.some((candidate) => candidate.id === item.responseScale)) throw new Error(`题目 ${item.id} 的选项组不存在`)
    if (!textHashes[item.id]) throw new Error(`题目 ${item.id} 缺少原文校验值`)
  }
}

function codePrefix(scale: ScaleDefinition): string {
  const clean = (scale.abbreviation ?? '').replace(/[^\p{L}\p{N}_]/gu, '') || scale.id.replace(/[^\p{L}\p{N}_]/gu, '')
  return /^[\p{L}_]/u.test(clean) ? clean : `S${clean}`
}

function uniqueCode(base: string, taken: Set<string>): string {
  for (let n = 1; ; n++) {
    const suffix = n === 1 ? '' : `_${n}`
    const code = `${base.slice(0, MAX_CODE_LENGTH - suffix.length)}${suffix}`
    if (!taken.has(code)) {
      taken.add(code)
      return code
    }
  }
}

function choicesOf(scale: ScaleDefinition, item: ScaleItem): Choice[] {
  const options = scale.responseScales?.find((candidate) => candidate.id === item.responseScale)?.options ?? []
  return options.map((option) => ({
    value: String(option.value),
    label: localText(option.label),
    ...(option.score !== undefined ? { score: option.score } : {}),
  }))
}

/**
 * 在结束节点之前新增一个题组，题目原样来自量表，origin 用于发布前核对原文。
 * 题组指导语作为说明文字放在它管的第一道题前面，条款要求的署名放在末尾；两者都带 origin.part，
 * 编译器会核对它们没被删改（SCL-05、SCL-07）。
 */
export function insertScale(definition: SurveyDefinition, scale: ScaleDefinition, textHashes: Record<string, string>): Block {
  assertInsertable(definition, scale, textHashes)
  const taken = new Set<string>([
    ...allItems(definition).flatMap((item) => (item.code ? [item.code] : [])),
    ...(definition.variables ?? []).map((variable) => variable.name),
    ...(definition.hiddenFields ?? []).map((field) => field.name),
  ])
  const prefix = codePrefix(scale)
  const block = addBlock(definition, localText(scale.name))
  const origin = { type: 'scale', scaleId: scale.id, scaleVersion: scale.version }
  const placed = new Set<string>()
  for (const item of scale.items ?? []) {
    const prompt = scale.prompts?.find((candidate) => candidate.items.includes(item.id))
    if (prompt && !placed.has(prompt.id)) {
      placed.add(prompt.id)
      addItem(definition, block.id, { type: 'note', title: localText(prompt.text), props: {}, origin: { ...origin, part: 'prompt', promptId: prompt.id } }, undefined, false)
    }
    const created = addItem(definition, block.id, {
      type: 'single_choice',
      title: localText(item.text),
      required: true,
      props: { choices: choicesOf(scale, item) },
      origin: { type: 'scale', scaleId: scale.id, scaleVersion: scale.version, itemId: item.id, textHash: textHashes[item.id] },
    })
    created.code = uniqueCode(`${prefix}_${item.id}`, taken)
  }
  if (scale.license.creditLine) {
    addItem(definition, block.id, { type: 'note', title: scale.license.creditLine, props: {}, origin: { ...origin, part: 'credit' } }, undefined, false)
  }
  return block
}
