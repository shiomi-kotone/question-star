<script setup lang="ts">
import { computed, ref } from 'vue'
import type { PlanVariable, PlanVariables } from '@/api/analysis'
import type { PlannedAnalysis } from '@/protocol/survey'
import { describePlan, emptyForm, formProblem, MAX_CORRELATION_VARIABLES, PLAN_TYPE_LABELS, toAnalysis, type PlanForm, type PlanType } from './plan'

/**
 * 一个研究问题的计划分析（RES-06）：列出已写下的分析，可以删除、添加。可选变量来自后端（按草稿算），
 * 变量能不能用以编译器的 RES-06 警告为准，显示在列表下方。
 */
const props = defineProps<{ analyses: PlannedAnalysis[]; variables: PlanVariables | null; warnings: string[]; questionLabel: string }>()
const emit = defineEmits<{ change: [analyses: PlannedAnalysis[]] }>()

const adding = ref(false)
const form = ref<PlanForm>(emptyForm())

const labels = computed(() => {
  const map = new Map<string, string>()
  const all: PlanVariable[] = [...(props.variables?.categoricals ?? []), ...(props.variables?.groups ?? []), ...(props.variables?.outcomes ?? [])]
  all.forEach((variable) => {
    if (!map.has(variable.code)) map.set(variable.code, variable.label)
  })
  return map
})
const labelOf = (code: string) => labels.value.get(code) ?? code
const problem = computed(() => formProblem(form.value, props.analyses))

function setType(type: PlanType) {
  form.value = emptyForm(type)
}

function toggleVariable(code: string, checked: boolean) {
  const list = form.value.variables
  if (checked && list.length >= MAX_CORRELATION_VARIABLES) return
  form.value = { ...form.value, variables: checked ? [...list, code] : list.filter((entry) => entry !== code) }
}

function add() {
  if (problem.value) return
  emit('change', [...props.analyses, toAnalysis(form.value)])
  form.value = emptyForm(form.value.type)
  adding.value = false
}

function remove(index: number) {
  emit('change', props.analyses.filter((_, position) => position !== index))
}

function option(variable: PlanVariable): string {
  return variable.label === variable.code ? variable.code : `${variable.code} · ${variable.label}`
}
</script>

<template>
  <div class="plan sans">
    <div class="plan-head">
      <span class="plan-title">预先计划的分析</span>
      <button v-if="!adding" type="button" class="link" :disabled="!variables" @click="adding = true">添加</button>
    </div>
    <p class="hint">发布时写下的分析，报告会自动执行；收到答卷后再加或改的，报告会标为探索性分析。</p>
    <ul v-if="analyses.length" class="entries">
      <li v-for="(analysis, index) in analyses" :key="index">
        <span>{{ describePlan(analysis, labelOf) }}</span>
        <button type="button" class="link" :aria-label="`删除计划分析：${describePlan(analysis, labelOf)}`" @click="remove(index)">删除</button>
      </li>
    </ul>
    <ul v-if="warnings.length" class="warnings" role="note">
      <li v-for="warning in warnings" :key="warning">{{ warning }}</li>
    </ul>

    <form v-if="adding && variables" class="form" :aria-label="`给“${questionLabel}”添加计划分析`" @submit.prevent="add">
      <fieldset class="types">
        <legend>方法</legend>
        <label v-for="(label, type) in PLAN_TYPE_LABELS" :key="type" class="radio">
          <input type="radio" name="plan-type" :checked="form.type === type" @change="setType(type)" />{{ label }}
        </label>
      </fieldset>
      <div v-if="form.type === 'crosstab'" class="row">
        <label>
          <span>行</span>
          <select v-model="form.row">
            <option value="" disabled>请选择</option>
            <option v-for="variable in variables.categoricals" :key="variable.code" :value="variable.code">{{ option(variable) }}</option>
          </select>
        </label>
        <label>
          <span>列</span>
          <select v-model="form.column">
            <option value="" disabled>请选择</option>
            <option v-for="variable in variables.categoricals" :key="variable.code" :value="variable.code">{{ option(variable) }}</option>
          </select>
        </label>
      </div>
      <div v-else-if="form.type === 'compare'" class="row">
        <label>
          <span>分组变量</span>
          <select v-model="form.group">
            <option value="" disabled>请选择</option>
            <option v-for="variable in variables.groups" :key="variable.code" :value="variable.code">{{ option(variable) }}{{ variable.kind === 'random' ? '（随机分组）' : '' }}</option>
          </select>
        </label>
        <label>
          <span>数值结果</span>
          <select v-model="form.outcome">
            <option value="" disabled>请选择</option>
            <option v-for="variable in variables.outcomes" :key="variable.code" :value="variable.code">{{ option(variable) }}</option>
          </select>
        </label>
      </div>
      <template v-else>
        <fieldset class="chips">
          <legend>数值结果（{{ form.variables.length }} / {{ MAX_CORRELATION_VARIABLES }}）</legend>
          <label v-for="variable in variables.outcomes" :key="variable.code" class="chip" :class="{ on: form.variables.includes(variable.code) }">
            <input type="checkbox" :checked="form.variables.includes(variable.code)" @change="toggleVariable(variable.code, ($event.target as HTMLInputElement).checked)" />
            {{ variable.label }}
          </label>
        </fieldset>
        <label class="method">
          <span>方法</span>
          <select v-model="form.method">
            <option value="auto">自动选择</option>
            <option value="spearman">斯皮尔曼（等级）</option>
            <option value="pearson">皮尔逊（线性）</option>
          </select>
        </label>
      </template>
      <div class="actions">
        <span v-if="problem" class="hint">{{ problem }}</span>
        <button type="button" class="button button--ghost" @click="adding = false">取消</button>
        <button type="submit" class="button button--ink" :disabled="!!problem">加入计划</button>
      </div>
    </form>
  </div>
</template>

<style scoped>
.plan {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
  font-size: var(--text-sm);
}

.plan-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
}

.plan-title {
  font-weight: 600;
}

.hint {
  margin: 0;
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.entries,
.warnings {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.entries li {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
  padding: var(--space-1) var(--space-2);
  border-radius: var(--radius);
  overflow-wrap: anywhere;
}

.entries li:hover {
  background: var(--secondary);
}

.warnings li {
  color: var(--warning);
  font-size: var(--text-xs);
  overflow-wrap: anywhere;
}

.link {
  flex: none;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-label);
  cursor: pointer;
}

.link:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-3);
  border-radius: var(--radius);
  background: var(--surface-sunken);
}

fieldset {
  margin: 0;
  padding: 0;
  border: 0;
  min-width: 0;
}

legend {
  margin-bottom: var(--space-1);
  padding: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

.types {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
}

.types legend {
  width: 100%;
}

.radio {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
}

.row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-3);
}

.row label,
.method {
  display: flex;
  flex: 1 1 12rem;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

select {
  min-height: 36px;
  max-width: 100%;
  padding: var(--space-1) 10px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-weight: 400;
}

.chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1) var(--space-2);
}

.chips legend {
  width: 100%;
}

.chip {
  display: inline-flex;
  align-items: center;
  gap: var(--space-1);
  max-width: 100%;
  padding: 2px var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  background: var(--surface-raised);
  font-size: var(--text-label);
  cursor: pointer;
  overflow-wrap: anywhere;
}

.chip.on {
  border-color: var(--ink);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: var(--space-2);
}

.actions .hint {
  margin-right: auto;
}
</style>
