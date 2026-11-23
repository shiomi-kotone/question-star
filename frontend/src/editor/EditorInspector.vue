<script setup lang="ts">
import { computed, ref } from 'vue'
import { findQuestionType } from '@/questions/registry'
import { useEditorStore } from '@/stores/editor'
import { usePackStore } from '@/stores/packs'
import type { Item, Jump, Target, Validation } from '@/protocol/survey'
import ConditionBuilder from './ConditionBuilder.vue'
import { allItems, blocksInFlowOrder, renameCode } from './operations'

type Tab = 'question' | 'logic' | 'validation'

const store = useEditorStore()
const packs = usePackStore()
void packs.ensure()
const tab = ref<Tab>('question')
const codeError = ref('')
/** 解除锁定只是界面状态，真正的判定在发布前由编译器比对原文（SCL-05）。 */
const unlocked = ref<ReadonlySet<string>>(new Set())

const item = computed(() => store.selectedItem)
const isScaleItem = computed(() => item.value?.origin?.type === 'scale')
const locked = computed(() => isScaleItem.value && !unlocked.value.has(item.value?.id ?? ''))
const definition = computed(() => store.definition)
const typeDefinition = computed(() => (item.value ? findQuestionType(item.value.type) : undefined))

/** 显示条件只能引用排在前面的题。 */
const previousItems = computed<Item[]>(() => {
  if (!definition.value || !item.value) return []
  const ordered = blocksInFlowOrder(definition.value).flatMap((block) => block.items)
  const index = ordered.findIndex((candidate) => candidate.id === item.value?.id)
  return ordered.slice(0, Math.max(index, 0)).filter((candidate) => candidate.code)
})

/** 跳转和校验在作答之后才计算，可以引用本题。 */
const previousAndSelf = computed<Item[]>(() => (item.value?.code ? [...previousItems.value, item.value] : previousItems.value))

const jumpTargets = computed(() => {
  if (!definition.value || !item.value) return []
  const ordered = blocksInFlowOrder(definition.value)
  const options: Array<{ value: string; label: string }> = []
  const allOrdered = ordered.flatMap((block) => block.items)
  const position = allOrdered.findIndex((candidate) => candidate.id === item.value?.id)
  ordered.forEach((block) => {
    const first = block.items[0]
    if (first && allOrdered.indexOf(first) > position) options.push({ value: `block:${block.id}`, label: `题组：${block.title ?? block.id}` })
    block.items.forEach((candidate) => {
      if (allOrdered.indexOf(candidate) > position) options.push({ value: `item:${candidate.id}`, label: `题目：${candidate.code ?? candidate.title}` })
    })
  })
  definition.value.endings.forEach((ending) => options.push({ value: `ending:${ending.id}`, label: `结束页：${ending.title}` }))
  return options
})

function updateItem(recipe: (target: Item) => void, coalesceKey: string | null = null) {
  const id = item.value?.id
  if (!id) return
  store.mutate((draft) => {
    const target = allItems(draft).find((candidate) => candidate.id === id)
    if (target) recipe(target)
  }, coalesceKey)
}

function unlock() {
  if (item.value) unlocked.value = new Set([...unlocked.value, item.value.id])
}

function setOptional(field: 'description' | 'whyAsked', value: string) {
  updateItem((target) => {
    if (value) target[field] = value
    else delete target[field]
  }, `${field}:${item.value?.id}`)
}

function setCondition(field: 'visibleIf' | 'enableIf' | 'requiredIf', value: string | undefined) {
  updateItem((target) => {
    if (value) target[field] = value
    else delete target[field]
  })
}

function changeCode(value: string) {
  const current = item.value
  if (!current?.code || !definition.value) return
  const next = value.trim()
  if (next === current.code) return
  if (!/^[\p{L}_][\p{L}\p{N}_]{0,63}$/u.test(next)) {
    codeError.value = '只能包含文字、数字和下划线，不能以数字开头'
    return
  }
  if (allItems(definition.value).some((candidate) => candidate.code === next)) {
    codeError.value = '这个变量名已经被使用了'
    return
  }
  codeError.value = ''
  const old = current.code
  store.mutate((draft) => renameCode(draft, old, next))
}

function toggleResearchQuestion(id: string, checked: boolean) {
  updateItem((target) => {
    const list = new Set(target.rq ?? [])
    if (checked) list.add(id)
    else list.delete(id)
    if (list.size > 0) target.rq = [...list]
    else delete target.rq
  })
}

function toggleTag(tag: string, checked: boolean) {
  updateItem((target) => {
    const tags = new Set(target.tags ?? [])
    if (checked) tags.add(tag)
    else tags.delete(tag)
    if (tags.size > 0) target.tags = [...tags]
    else delete target.tags
  })
}

/** 前后测配对码（PKG-05）：勾选时如果还没写说明，填上一种常用的编码方法，研究者可以改。 */
const PAIR_CODE_HINT = '请写一个只有你知道的代码，两次填写要写得一样：母亲姓氏拼音的首字母 + 你生日的日期（两位数）+ 小学名称第一个字拼音的首字母，例如 L08Y。'

function togglePairCode(checked: boolean) {
  updateItem((target) => {
    const tags = new Set(target.tags ?? [])
    if (checked) {
      tags.add('pair-code')
      if (!target.description) target.description = PAIR_CODE_HINT
    } else {
      tags.delete('pair-code')
    }
    if (tags.size > 0) target.tags = [...tags]
    else delete target.tags
  })
}

function setExpected(value: string) {
  updateItem((target) => {
    target.props = { ...(target.props ?? {}), expected: value }
  })
}

const expectedChoices = computed(() => (item.value?.props?.choices as Array<{ value: string; label: string }> | undefined) ?? [])

function targetValue(target: Target) {
  return `${target.kind}:${target.id}`
}

function parseTarget(value: string): Target {
  const separator = value.indexOf(':')
  return { kind: value.slice(0, separator) as Target['kind'], id: value.slice(separator + 1) }
}

function addJump() {
  const first = jumpTargets.value[0]
  if (!first || !item.value?.code) return
  const code = item.value.code
  const jump: Jump = { when: `not isEmpty({${code}})`, to: parseTarget(first.value) }
  updateItem((target) => {
    target.jumps = [...(target.jumps ?? []), jump]
  })
}

function updateJump(index: number, patch: Partial<Jump>) {
  updateItem((target) => {
    target.jumps = (target.jumps ?? []).map((jump, position) => (position === index ? { ...jump, ...patch } : jump))
  })
}

function removeJump(index: number) {
  updateItem((target) => {
    const jumps = (target.jumps ?? []).filter((_, position) => position !== index)
    if (jumps.length > 0) target.jumps = jumps
    else delete target.jumps
  })
}

function addValidation() {
  if (!item.value?.code) return
  const validation: Validation = { expr: `not isEmpty({${item.value.code}})`, message: '请检查这道题的答案' }
  updateItem((target) => {
    target.validations = [...(target.validations ?? []), validation]
  })
}

function updateValidation(index: number, patch: Partial<Validation>) {
  updateItem((target) => {
    target.validations = (target.validations ?? []).map((validation, position) => (position === index ? { ...validation, ...patch } : validation))
  })
}

function removeValidation(index: number) {
  updateItem((target) => {
    const validations = (target.validations ?? []).filter((_, position) => position !== index)
    if (validations.length > 0) target.validations = validations
    else delete target.validations
  })
}

function updateMeta(field: 'title' | 'description', value: string) {
  store.mutate((draft) => {
    if (field === 'description' && !value) delete draft.meta.description
    else draft.meta[field] = value
  }, `meta:${field}`)
}

function updateKind(value: string) {
  store.mutate((draft) => {
    draft.meta.kind = value
  })
}

/** 回执码设置（FIL-14、FIL-15）。取消勾选时整体去掉，和“没有配置”一致。 */
type ReceiptSetting = { enabled?: boolean; allowWithdraw?: boolean; withdrawDays?: number }

const receiptEnabled = computed(() => {
  const receipt = definition.value?.settings?.receipt
  return !!receipt && receipt.enabled !== false
})

function updateReceipt(patch: ReceiptSetting | null) {
  store.mutate((draft) => {
    const settings = { ...(draft.settings ?? {}) }
    if (patch === null) delete settings.receipt
    else settings.receipt = { ...(settings.receipt ?? {}), enabled: true, ...patch }
    draft.settings = settings
  })
}

/** 超出 1～90 时按边界保存，输入框同步显示保存的值。 */
function updateWithdrawDays(field: HTMLInputElement) {
  const typed = Math.round(Number(field.value))
  const days = Number.isFinite(typed) && field.value.trim() !== '' ? Math.min(90, Math.max(1, typed)) : 7
  field.value = String(days)
  updateReceipt({ withdrawDays: days })
}

/** 结果页（PKG-06）：只有打开了结果反馈能力的场景包（测评）才显示这组设置。 */
const showsResult = computed(() => !!definition.value && !!packs.find(definition.value.meta.kind)?.features.includes('result-feedback'))
const numericVariables = computed(() => (definition.value?.variables ?? []).filter((variable) => variable.type === 'number'))
const resultVariables = computed(() => definition.value?.settings?.result?.variables ?? [])

/** 编译器从表达式推出的范围，比如“3～15”。 */
function rangeOf(name: string): string {
  const range = store.report?.ranges?.find((entry) => entry.name === name)
  return range ? `${Number(range.min.toFixed(2))}～${Number(range.max.toFixed(2))}` : ''
}

function updateResult(patch: { variables?: string[]; scales?: boolean }) {
  store.mutate((draft) => {
    const settings = { ...(draft.settings ?? {}) }
    settings.result = { ...(settings.result ?? {}), ...patch }
    draft.settings = settings
  })
}

/** 勾选的顺序跟计算变量的顺序走，结果页也按这个顺序显示。 */
function toggleResultVariable(name: string, checked: boolean) {
  const chosen = new Set(resultVariables.value)
  if (checked) chosen.add(name)
  else chosen.delete(name)
  updateResult({ variables: numericVariables.value.map((variable) => variable.name).filter((candidate) => chosen.has(candidate)) })
}

/** 回声（FIL-16）：只汇总选择题和量表题，注意力检查题不能放进去（编译器也会拦）。 */
const ECHO_TYPES = new Set(['single_choice', 'dropdown', 'multiple_choice', 'yes_no', 'likert', 'rating', 'nps'])
const echoSettings = computed(() => definition.value?.settings?.echo)
const echoCandidates = computed(() => (definition.value ? allItems(definition.value) : [])
  .filter((candidate) => candidate.code && ECHO_TYPES.has(candidate.type) && !candidate.tags?.includes('attention-check')))
const isResearch = computed(() => !!definition.value && !!packs.find(definition.value.meta.kind)?.features.includes('research-questions'))

function updateEcho(patch: { enabled?: boolean; minResponses?: number; items?: string[] }) {
  store.mutate((draft) => {
    const settings = { ...(draft.settings ?? {}) }
    const current = settings.echo ?? { enabled: false }
    settings.echo = { minResponses: 30, items: [], ...current, ...patch }
    draft.settings = settings
  })
}

function toggleEchoItem(code: string, checked: boolean) {
  const chosen = new Set(echoSettings.value?.items ?? [])
  if (checked) chosen.add(code)
  else chosen.delete(code)
  updateEcho({ items: echoCandidates.value.map((candidate) => candidate.code as string).filter((candidate) => chosen.has(candidate)) })
}

/** 门槛 10～1000 份，超出时按边界保存。 */
function updateEchoThreshold(field: HTMLInputElement) {
  const typed = Math.round(Number(field.value))
  const value = Number.isFinite(typed) && field.value.trim() !== '' ? Math.min(1000, Math.max(10, typed)) : 30
  field.value = String(value)
  updateEcho({ minResponses: value })
}

function updateSetting<K extends keyof NonNullable<NonNullable<typeof definition.value>['settings']>>(key: K, value: NonNullable<NonNullable<typeof definition.value>['settings']>[K]) {
  store.mutate((draft) => {
    draft.settings = { ...(draft.settings ?? {}), [key]: value }
  })
}
</script>

<template>
  <aside class="inspector sans" aria-label="属性设置">
    <template v-if="item">
      <div class="tabs" role="tablist" aria-label="设置分类">
        <button v-for="entry in ([['question', '题目'], ['logic', '逻辑'], ['validation', '校验']] as const)" :key="entry[0]" type="button" role="tab" :aria-selected="tab === entry[0]" @click="tab = entry[0]">{{ entry[1] }}</button>
      </div>

      <div v-if="tab === 'question'" class="panel">
        <div v-if="locked" class="lock" role="note">
          <p>这道题来自成熟量表，原题已锁定</p>
          <button type="button" class="lock-action" @click="unlock">解除锁定</button>
        </div>
        <p v-else-if="isScaleItem" class="lock lock--open" role="alert">修改后这组题会降级为参照框架，报告里不能再说使用了原量表</p>
        <label class="field">
          <span>题干</span>
          <textarea rows="3" :value="item.title" :readonly="locked" @input="updateItem((target) => (target.title = ($event.target as HTMLTextAreaElement).value), `title:${item?.id}`)" />
          <small v-if="!locked">可以用 {变量名} 引用前面题目的答案，比如“你选了{{ '{' }}年级{{ '}' }}”；矩阵题写 {变量名.行}。</small>
        </label>
        <label class="field">
          <span>说明</span>
          <input :value="item.description ?? ''" @input="setOptional('description', ($event.target as HTMLInputElement).value)" />
        </label>
        <label v-if="typeDefinition?.answerable" class="check">
          <input type="checkbox" :checked="item.required === true" @change="updateItem((target) => (target.required = ($event.target as HTMLInputElement).checked))" />
          必答
        </label>
        <label v-if="item.code" class="field">
          <span>变量名</span>
          <input class="mono" :value="item.code" @change="changeCode(($event.target as HTMLInputElement).value)" />
          <small v-if="codeError" class="error">{{ codeError }}</small>
          <small v-else>用于表达式和导出。改名时会同步修改引用它的表达式。</small>
        </label>

        <fieldset v-if="typeDefinition?.settings" class="settings-group" :disabled="locked">
          <component :is="typeDefinition.settings" :item="item" @update:props="(props: Record<string, unknown>) => updateItem((target) => (target.props = props), `props:${item?.id}`)" />
        </fieldset>

        <template v-if="typeDefinition?.answerable">
          <label class="field">
            <span>为什么问这道题</span>
            <input :value="item.whyAsked ?? ''" placeholder="向填写者说明，可以不填" @input="setOptional('whyAsked', ($event.target as HTMLInputElement).value)" />
          </label>
          <fieldset v-if="definition?.researchQuestions?.length" class="field">
            <legend>对应的研究问题</legend>
            <label v-for="question in definition.researchQuestions" :key="question.id" class="check">
              <input type="checkbox" :checked="item.rq?.includes(question.id)" @change="toggleResearchQuestion(question.id, ($event.target as HTMLInputElement).checked)" />
              {{ question.text }}
            </label>
          </fieldset>
          <label v-if="item.type !== 'consent'" class="check">
            <input type="checkbox" :checked="item.tags?.includes('background')" @change="toggleTag('background', ($event.target as HTMLInputElement).checked)" />
            这是背景题
          </label>
          <small v-if="item.tags?.includes('background')">年级、专业这类描述样本构成的题。不需要对应研究问题；结论体检里单独列在“样本构成”。</small>
          <template v-if="item.type === 'short_text'">
            <label class="check">
              <input type="checkbox" :checked="item.tags?.includes('pair-code')" @change="togglePairCode(($event.target as HTMLInputElement).checked)" />
              这是前后测配对码
            </label>
            <small v-if="item.tags?.includes('pair-code')">两次测量的问卷各放一道，填写者两次写同一个码，分析页“前后测对比”按码对上同一个人。码只用来配对，不进统计，也不发给 AI；建议设为必答。</small>
          </template>
          <template v-if="item.type === 'single_choice'">
            <label class="check">
              <input type="checkbox" :checked="item.tags?.includes('attention-check')" @change="toggleTag('attention-check', ($event.target as HTMLInputElement).checked)" />
              这是注意力题
            </label>
            <label v-if="item.tags?.includes('attention-check')" class="field">
              <span>正确答案</span>
              <select :value="String(item.props?.expected ?? '')" @change="setExpected(($event.target as HTMLSelectElement).value)">
                <option value="" disabled>请选择</option>
                <option v-for="choice in expectedChoices" :key="choice.value" :value="choice.value">{{ choice.label }}</option>
              </select>
            </label>
          </template>
        </template>
      </div>

      <div v-else-if="tab === 'logic'" class="panel">
        <section class="field">
          <span class="heading">显示条件</span>
          <small>不设置时总是显示。</small>
          <ConditionBuilder v-if="definition" :definition="definition" :model-value="item.visibleIf" :candidates="previousItems" label="显示条件" @update:model-value="setCondition('visibleIf', $event)" />
        </section>
        <section v-if="typeDefinition?.answerable" class="field">
          <span class="heading">跳转</span>
          <small>作答后按顺序判断，第一个满足的生效。</small>
          <div v-for="(jump, index) in item.jumps ?? []" :key="index" class="entry">
            <ConditionBuilder v-if="definition" :definition="definition" :model-value="jump.when" :candidates="previousAndSelf" label="跳转条件" @update:model-value="updateJump(index, { when: $event ?? 'true' })" />
            <label class="field">
              <span>跳到</span>
              <select :value="targetValue(jump.to)" @change="updateJump(index, { to: parseTarget(($event.target as HTMLSelectElement).value) })">
                <option v-if="!jumpTargets.some((option) => option.value === targetValue(jump.to))" :value="targetValue(jump.to)">{{ jump.to.id }}</option>
                <option v-for="option in jumpTargets" :key="option.value" :value="option.value">{{ option.label }}</option>
              </select>
            </label>
            <button type="button" class="link" @click="removeJump(index)">删除这条跳转</button>
          </div>
          <button type="button" class="add" :disabled="jumpTargets.length === 0" @click="addJump">添加跳转</button>
        </section>
        <section v-if="typeDefinition?.answerable" class="field">
          <span class="heading">条件必答</span>
          <small>满足条件时必须回答。</small>
          <ConditionBuilder v-if="definition" :definition="definition" :model-value="item.requiredIf" :candidates="previousItems" label="条件必答" @update:model-value="setCondition('requiredIf', $event)" />
        </section>
        <section v-if="typeDefinition?.answerable" class="field">
          <span class="heading">条件禁用</span>
          <small>只有满足条件时才能作答。</small>
          <ConditionBuilder v-if="definition" :definition="definition" :model-value="item.enableIf" :candidates="previousItems" label="允许作答的条件" @update:model-value="setCondition('enableIf', $event)" />
        </section>
      </div>

      <div v-else class="panel">
        <section class="field">
          <span class="heading">跨题校验</span>
          <small>表达式结果为假时提示填写者。</small>
          <div v-for="(validation, index) in item.validations ?? []" :key="index" class="entry">
            <ConditionBuilder v-if="definition" :definition="definition" :model-value="validation.expr" :candidates="previousAndSelf" label="校验条件" @update:model-value="updateValidation(index, { expr: $event ?? 'true' })" />
            <label class="field">
              <span>提示文字</span>
              <input :value="validation.message" @input="updateValidation(index, { message: ($event.target as HTMLInputElement).value })" />
            </label>
            <button type="button" class="link" @click="removeValidation(index)">删除这条校验</button>
          </div>
          <button type="button" class="add" :disabled="!item.code" @click="addValidation">添加校验</button>
        </section>
      </div>
    </template>

    <div v-else-if="definition" class="panel settings">
      <h2>问卷设置</h2>
      <label class="field">
        <span>标题</span>
        <input :value="definition.meta.title" @input="updateMeta('title', ($event.target as HTMLInputElement).value)" />
      </label>
      <label class="field">
        <span>说明</span>
        <textarea rows="3" :value="definition.meta.description ?? ''" @input="updateMeta('description', ($event.target as HTMLTextAreaElement).value)" />
      </label>
      <label class="field">
        <span>类型</span>
        <select :value="definition.meta.kind" @change="updateKind(($event.target as HTMLSelectElement).value)">
          <option v-for="pack in packs.packs ?? []" :key="pack.kind" :value="pack.kind">{{ pack.label }}</option>
          <!-- 类型不在已注册的包里（或包列表还没取到）时保留原值，不让下拉框悄悄改成第一项。 -->
          <option v-if="!packs.find(definition.meta.kind)" :value="definition.meta.kind">{{ definition.meta.kind }}</option>
        </select>
        <small>{{ packs.find(definition.meta.kind)?.summary ?? '没有注册的类型按普通调查检查。' }}改类型只换检查规则和专用页面，不改已有的题。</small>
      </label>
      <fieldset v-if="showsResult" class="field settings-group result-settings">
        <legend>结果页</legend>
        <small class="tip">提交后给填写者看分数，每个分数都附“怎么算的”。分数条的范围由表达式推出。</small>
        <label v-for="variable in numericVariables" :key="variable.name" class="check">
          <input type="checkbox" :checked="resultVariables.includes(variable.name)" @change="toggleResultVariable(variable.name, ($event.target as HTMLInputElement).checked)" />
          <span class="result-name">{{ variable.label || variable.name }}</span>
          <span v-if="rangeOf(variable.name)" class="result-range mono">{{ rangeOf(variable.name) }}</span>
        </label>
        <p v-if="!numericVariables.length" class="tip">还没有数值计算变量，先到“逻辑”页添加，比如总分。</p>
        <label class="check">
          <input type="checkbox" :checked="definition.settings?.result?.scales !== false" @change="updateResult({ scales: ($event.target as HTMLInputElement).checked })" />
          展示量表得分（临床量表和改动过的量表不展示）
        </label>
      </fieldset>
      <label class="field">
        <span>对填写者的承诺</span>
        <select :value="definition.settings?.anonymity ?? 'confidential'" @change="updateSetting('anonymity', ($event.target as HTMLSelectElement).value as 'anonymous' | 'confidential' | 'identified')">
          <option value="anonymous">匿名</option>
          <option value="confidential">保密</option>
          <option value="identified">实名</option>
        </select>
      </label>
      <label class="field">
        <span>呈现方式</span>
        <select :value="definition.settings?.displayMode ?? 'page'" @change="updateSetting('displayMode', ($event.target as HTMLSelectElement).value as 'page' | 'single')">
          <option value="page">按题组分页</option>
          <option value="single">一页一题</option>
        </select>
      </label>
      <label class="check"><input type="checkbox" :checked="definition.settings?.showProgress !== false" @change="updateSetting('showProgress', ($event.target as HTMLInputElement).checked)" /> 显示进度</label>
      <label class="check"><input type="checkbox" :checked="definition.settings?.allowBack !== false" @change="updateSetting('allowBack', ($event.target as HTMLInputElement).checked)" /> 允许返回上一页</label>
      <label class="check"><input type="checkbox" :checked="definition.settings?.humanCheck === true" @change="updateSetting('humanCheck', ($event.target as HTMLInputElement).checked)" /> 提交前人机验证</label>
      <small v-if="definition.settings?.humanCheck === true">填写页在作答时于后台做一道计算题（工作量证明），填写者看不到验证码；批量刷答卷的程序每一份都要付出计算成本。不依赖外部服务，断网也能用。</small>
      <label class="check"><input type="checkbox" :checked="receiptEnabled" @change="updateReceipt(($event.target as HTMLInputElement).checked ? { allowWithdraw: true, withdrawDays: 7 } : null)" /> 提交后发放回执码</label>
      <template v-if="receiptEnabled">
        <label class="check"><input type="checkbox" :checked="definition.settings?.receipt?.allowWithdraw !== false" @change="updateReceipt({ allowWithdraw: ($event.target as HTMLInputElement).checked })" /> 允许凭回执码撤回</label>
        <label v-if="definition.settings?.receipt?.allowWithdraw !== false" class="field">
          <span>撤回期限（天）</span>
          <input type="number" min="1" max="90" step="1" :value="definition.settings?.receipt?.withdrawDays ?? 7" @change="updateWithdrawDays($event.target as HTMLInputElement)" />
          <small>1～90 天，从提交时算起。</small>
        </label>
      </template>
      <fieldset class="field settings-group echo-settings">
        <legend>回声</legend>
        <label class="check"><input type="checkbox" :checked="echoSettings?.enabled === true" @change="updateEcho({ enabled: ($event.target as HTMLInputElement).checked })" /> 提交后给填写者看大家的汇总</label>
        <template v-if="echoSettings?.enabled">
          <small class="tip">答卷满门槛才显示；人数少于 5 的选项不显示人数。<template v-if="isResearch">研究问卷要谨慎：后来的人看到前面的汇总，可能改变回答。</template></small>
          <label class="field">
            <span>至少多少份才显示</span>
            <input type="number" min="10" max="1000" step="1" :value="echoSettings.minResponses ?? 30" @change="updateEchoThreshold($event.target as HTMLInputElement)" />
          </label>
          <span class="heading">展示哪些题</span>
          <label v-for="candidate in echoCandidates" :key="candidate.id" class="check">
            <input type="checkbox" :checked="echoSettings.items?.includes(candidate.code as string) ?? false" @change="toggleEchoItem(candidate.code as string, ($event.target as HTMLInputElement).checked)" />
            <span class="result-name">{{ candidate.title || candidate.code }}</span>
          </label>
          <p v-if="!echoCandidates.length" class="tip">还没有可以汇总的选择题或量表题。</p>
        </template>
      </fieldset>
      <p class="tip">选中一道题后，这里显示它的设置。</p>
    </div>
  </aside>
</template>

<style scoped>
/* 面板比画布高一层：定位加 z-index，让阴影压在画布上。 */
.inspector {
  position: relative;
  z-index: var(--z-panel);
  padding: 0 var(--space-5) var(--space-5);
  overflow-y: auto;
  background: var(--surface);
  box-shadow: var(--elev-side-left);
  font-size: var(--text-label);
}

.tabs {
  display: flex;
  gap: 2px;
  height: 44px;
  margin: 0 calc(var(--space-2) * -1) var(--space-4);
  border-bottom: 1px solid var(--line);
}

.tabs button {
  padding: 0 10px;
  border: 0;
  border-bottom: 2px solid transparent;
  background: transparent;
  color: var(--ink-muted);
  font-weight: 500;
  cursor: pointer;
  transition:
    border-color var(--dur) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.tabs button:hover {
  color: var(--ink);
}

.tabs button[aria-selected='true'] {
  color: var(--ink);
  border-bottom-color: var(--clay);
}

.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.settings {
  padding-top: var(--space-4);
}

h2 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 0;
  margin: 0;
  border: 0;
}

.field > span,
legend,
.heading {
  font-weight: 500;
}

.settings-group {
  min-width: 0;
  padding: 0;
  margin: 0;
  border: 0;
}

.settings-group:disabled {
  opacity: 0.65;
}

textarea:read-only {
  background: var(--surface-sunken);
  color: var(--ink-muted);
}

.lock {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--info-tint);
  color: var(--info);
}

.lock--open {
  background: var(--warning-tint);
  color: var(--warning);
}

.lock-action {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-weight: 500;
  cursor: pointer;
}

small {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

small.error {
  color: var(--danger);
}

.check {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

input:not([type='checkbox']),
textarea,
select {
  width: 100%;
  min-height: 36px;
  padding: var(--space-1) 10px;
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out);
}

input:not([type='checkbox'], :read-only):hover,
textarea:not(:read-only):hover,
select:hover {
  border-color: var(--ink-muted);
}

textarea {
  resize: vertical;
}

.entry {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-2);
}

.link {
  align-self: flex-start;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--danger);
  font-size: var(--text-xs);
  cursor: pointer;
}

.link:hover {
  text-decoration: underline;
}

.add {
  height: 34px;
  border: 1px dashed var(--ink-muted);
  border-radius: var(--radius);
  background: transparent;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.add:hover:not(:disabled) {
  background: var(--surface-raised);
  border-color: var(--clay);
}

.add:active:not(:disabled) {
  transform: translateY(1px);
}

.add:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.tip {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.result-settings {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.result-settings legend,
.echo-settings legend {
  padding: 0;
}

.echo-settings {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.result-name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.result-range {
  margin-left: auto;
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

/* 窄屏时三栏竖排，侧向阴影不再贴合布局，改成一条分隔线。 */
@media (max-width: 960px) {
  .inspector {
    box-shadow: 0 -1px 0 var(--line);
  }
}
</style>
