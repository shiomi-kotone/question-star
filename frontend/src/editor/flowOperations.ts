import type { Arm, Ending, FlowNode, SurveyDefinition } from '@/protocol/survey'
import { addBlock, allItems, blocksInFlowOrder, nextId, removeBlock } from './operations'

/** 对流程树的修改。流程的每个列表至少要有一个节点（协议要求），所以新建分支和分组时都包住已有题组。 */

interface Located {
  list: FlowNode[]
  index: number
  node: FlowNode
}

function children(node: FlowNode): FlowNode[][] {
  if (node.type === 'branch') return node.else ? [node.then, node.else] : [node.then]
  if (node.type === 'randomizer') return node.arms.map((arm) => arm.flow)
  return []
}

export function flowNodeId(node: FlowNode): string {
  switch (node.type) {
    case 'block':
      return `block:${node.block}`
    case 'branch':
      return `branch:${node.id}`
    case 'randomizer':
      return `randomizer:${node.id}`
    case 'set':
      return `set:${node.id}`
    case 'end':
      return `ending:${node.ending}`
  }
}

export function locate(list: FlowNode[], id: string): Located | null {
  for (let index = 0; index < list.length; index++) {
    const node = list[index]
    if (flowNodeId(node) === id) return { list, index, node }
    for (const nested of children(node)) {
      const found = locate(nested, id)
      if (found) return found
    }
  }
  return null
}

function flowIds(list: FlowNode[]): string[] {
  return list.flatMap((node) => [...('id' in node ? [node.id] : []), ...children(node).flatMap(flowIds)])
}

/** 题组之前最近的一道作答题，用来生成默认条件。 */
function previousCode(definition: SurveyDefinition, blockId: string): string | undefined {
  const blocks = blocksInFlowOrder(definition)
  const earlier = blocks.slice(0, blocks.findIndex((block) => block.id === blockId))
  return earlier.flatMap((block) => block.items).filter((item) => item.code).at(-1)?.code
}

export function wrapInBranch(definition: SurveyDefinition, blockNodeId: string): void {
  const found = locate(definition.flow, blockNodeId)
  if (!found || found.node.type !== 'block') return
  const code = previousCode(definition, found.node.block)
  found.list[found.index] = {
    type: 'branch',
    id: nextId('f_', flowIds(definition.flow)),
    when: code ? `not isEmpty({${code}})` : 'true',
    then: [found.node],
  }
}

export function wrapInRandomizer(definition: SurveyDefinition, blockNodeId: string): void {
  const found = locate(definition.flow, blockNodeId)
  if (!found || found.node.type !== 'block') return
  const companion = addBlock(definition, 'B 组', found.node.block)
  removeFromFlow(definition, `block:${companion.id}`)
  const taken = new Set([...allItems(definition).flatMap((item) => (item.code ? [item.code] : [])), ...(definition.variables ?? []).map((variable) => variable.name)])
  let saveAs = '实验分组'
  for (let n = 2; taken.has(saveAs); n++) saveAs = `实验分组${n}`
  const location = locate(definition.flow, blockNodeId) as Located
  location.list[location.index] = {
    type: 'randomizer',
    id: nextId('f_', flowIds(definition.flow)),
    mode: 'assign',
    balance: 'even',
    saveAs,
    arms: [
      { value: 'A', label: 'A 组', flow: [found.node] },
      { value: 'B', label: 'B 组', flow: [{ type: 'block', block: companion.id }] },
    ],
  }
}

function removeFromFlow(definition: SurveyDefinition, id: string): void {
  const found = locate(definition.flow, id)
  if (found) found.list.splice(found.index, 1)
}

/** 解除分支或分组，里面的内容按原顺序放回原来的位置。 */
export function unwrap(definition: SurveyDefinition, id: string): void {
  const found = locate(definition.flow, id)
  if (!found || (found.node.type !== 'branch' && found.node.type !== 'randomizer')) return
  found.list.splice(found.index, 1, ...children(found.node).flat())
}

export function moveInFlow(definition: SurveyDefinition, id: string, delta: number): void {
  const found = locate(definition.flow, id)
  if (!found) return
  const target = found.index + delta
  if (target < 0 || target >= found.list.length) return
  found.list.splice(found.index, 1)
  found.list.splice(target, 0, found.node)
}

export function canMove(definition: SurveyDefinition, id: string, delta: number): boolean {
  const found = locate(definition.flow, id)
  if (!found) return false
  const target = found.index + delta
  return target >= 0 && target < found.list.length
}

export function addElseBranch(definition: SurveyDefinition, id: string): void {
  const found = locate(definition.flow, id)
  if (!found || found.node.type !== 'branch' || found.node.else) return
  const block = addBlock(definition, '否则')
  removeFromFlow(definition, `block:${block.id}`)
  found.node.else = [{ type: 'block', block: block.id }]
}

export function addArm(definition: SurveyDefinition, id: string): void {
  const found = locate(definition.flow, id)
  if (!found || found.node.type !== 'randomizer') return
  const used = new Set(found.node.arms.map((arm) => arm.value))
  let code = 65
  while (used.has(String.fromCharCode(code))) code++
  const letter = String.fromCharCode(code)
  const block = addBlock(definition, `${letter} 组`)
  removeFromFlow(definition, `block:${block.id}`)
  const arm: Arm = { value: letter, label: `${letter} 组`, flow: [{ type: 'block', block: block.id }] }
  found.node.arms.push(arm)
}

/** 分组至少保留两个。被删分组里的空题组一起删除，有题的题组留下，由 CHK-05 提示重新放进流程。 */
export function removeArm(definition: SurveyDefinition, id: string, value: string): void {
  const found = locate(definition.flow, id)
  if (!found || found.node.type !== 'randomizer' || found.node.arms.length <= 2) return
  const arm = found.node.arms.find((candidate) => candidate.value === value)
  if (!arm) return
  found.node.arms = found.node.arms.filter((candidate) => candidate !== arm)
  for (const node of arm.flow) {
    if (node.type !== 'block') continue
    const block = definition.blocks.find((candidate) => candidate.id === node.block)
    if (block && block.items.length === 0) removeBlock(definition, block.id)
  }
}

export function addEnding(definition: SurveyDefinition): Ending {
  const ending: Ending = { id: nextId('end_', definition.endings.map((existing) => existing.id)), title: '新的结束页', body: '' }
  definition.endings.push(ending)
  return ending
}

/** 还被引用的结束页不能删除，否则流程会断。 */
export function isEndingUsed(definition: SurveyDefinition, id: string): boolean {
  const jumped = allItems(definition).some((item) => item.jumps?.some((jump) => jump.to.kind === 'ending' && jump.to.id === id))
  return jumped || locate(definition.flow, `ending:${id}`) !== null
}

export function removeEnding(definition: SurveyDefinition, id: string): void {
  if (!isEndingUsed(definition, id)) definition.endings = definition.endings.filter((ending) => ending.id !== id)
}
