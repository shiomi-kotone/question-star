<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, useId } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import type { ApiError } from '@/api/http'
import { createQuota, deleteQuota, listQuotas, updateQuota, type Quota } from '@/api/quotas'
import UiDialog from '@/components/ui/UiDialog.vue'
import type { SurveyDefinition } from '@/protocol/survey'
import { buildCondition, quotaCount, quotaPercent, quotaStatusLabels, quotaVariables } from './quota'

/**
 * 配额（DST-10）：按条件控制各类人的数量，所有投放链接共用。
 * 填写者答到配额题时检查一次，已满就礼貌地结束；已经放行的人后来满额也能交完。
 */
const props = defineProps<{ surveyId: string; definition: SurveyDefinition | null }>()

const id = useId()
const loading = ref(true)
const failure = ref('')
const quotas = shallowRef<Quota[]>([])
const actionError = ref('')
const busyId = ref<number | null>(null)
const confirmingDelete = ref<number | null>(null)

const editing = ref(false)
const editingId = ref<number | null>(null)
const name = ref('')
const limit = ref('')
const mode = ref<'pick' | 'expression'>('pick')
const variableCode = ref('')
const picked = ref<string[]>([])
const expression = ref('')
const formError = ref('')
const saving = ref(false)

const variables = computed(() => quotaVariables(props.definition))
const variable = computed(() => variables.value.find((candidate) => candidate.code === variableCode.value) ?? null)
const condition = computed(() => (mode.value === 'expression' ? expression.value.trim() : variable.value ? (buildCondition(variable.value, picked.value) ?? '') : ''))

async function load() {
  loading.value = true
  failure.value = ''
  try {
    quotas.value = await listQuotas(props.surveyId)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  name.value = ''
  limit.value = ''
  mode.value = variables.value.length > 0 ? 'pick' : 'expression'
  variableCode.value = variables.value[0]?.code ?? ''
  picked.value = []
  expression.value = ''
  formError.value = ''
  editing.value = true
}

function openEdit(quota: Quota) {
  editingId.value = quota.id
  name.value = quota.name
  limit.value = String(quota.limit)
  mode.value = 'expression'
  expression.value = quota.condition
  formError.value = ''
  editing.value = true
}

function chooseVariable(code: string) {
  variableCode.value = code
  picked.value = []
}

async function save() {
  if (saving.value) return
  const count = Number(limit.value)
  if (!name.value.trim()) {
    formError.value = '请填写配额名称。'
    return
  }
  if (!condition.value) {
    formError.value = mode.value === 'pick' ? '请至少选一个选项。' : '请填写条件。'
    return
  }
  if (!Number.isInteger(count) || count < 1) {
    formError.value = '数量要是正整数。'
    return
  }
  saving.value = true
  formError.value = ''
  try {
    const body = { name: name.value.trim(), condition: condition.value, limit: count }
    const saved = editingId.value === null ? await createQuota(props.surveyId, body) : await updateQuota(editingId.value, body)
    quotas.value = editingId.value === null ? [...quotas.value, saved] : quotas.value.map((quota) => (quota.id === saved.id ? saved : quota))
    editing.value = false
  } catch (cause) {
    formError.value = (cause as ApiError).message
  } finally {
    saving.value = false
  }
}

async function toggle(quota: Quota) {
  busyId.value = quota.id
  actionError.value = ''
  try {
    const saved = await updateQuota(quota.id, { active: !quota.active })
    quotas.value = quotas.value.map((candidate) => (candidate.id === saved.id ? saved : candidate))
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyId.value = null
  }
}

async function remove(quota: Quota) {
  if (confirmingDelete.value !== quota.id) {
    confirmingDelete.value = quota.id
    return
  }
  busyId.value = quota.id
  actionError.value = ''
  try {
    await deleteQuota(quota.id)
    quotas.value = quotas.value.filter((candidate) => candidate.id !== quota.id)
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyId.value = null
    confirmingDelete.value = null
  }
}

onMounted(() => void load())
</script>

<template>
  <section class="section panel" :aria-labelledby="`${id}-title`">
    <header class="panel-head">
      <div>
        <h2 :id="`${id}-title`">配额</h2>
        <p class="lead sans">按条件控制各类人的数量，所有链接共用。填写者答到配额题时检查一次，名额满了就礼貌地结束，答案不保留。</p>
      </div>
      <button v-if="!loading && !failure" type="button" class="button button--ghost sans" @click="openCreate">新建配额</button>
    </header>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading" kind="loading" />
    <p v-else-if="quotas.length === 0" class="empty sans">还没有配额。比如想要男女各 100 人，就建两个配额，条件分别是性别为男、性别为女。</p>
    <template v-else>
      <p v-if="actionError" class="action-error sans" role="alert">{{ actionError }}</p>
      <ul class="quotas">
        <li v-for="quota in quotas" :key="quota.id" class="raised quota">
          <div class="quota-head">
            <h3>{{ quota.name }}</h3>
            <span class="pill sans" :data-tone="quota.status">{{ quotaStatusLabels[quota.status] }}</span>
          </div>
          <code class="condition mono">{{ quota.condition }}</code>
          <div class="bar" role="img" :aria-label="`已收 ${quota.filled} 份，上限 ${quota.limit} 份`">
            <span :style="{ width: `${quotaPercent(quota)}%` }" />
          </div>
          <p class="counts sans">
            <span class="mono">{{ quotaCount(quota) }}</span>
            <span v-if="quota.screened > 0">因名额已满结束 {{ quota.screened }} 人</span>
          </p>
          <div class="actions sans">
            <button type="button" class="button button--ghost" :disabled="busyId === quota.id" @click="openEdit(quota)">修改</button>
            <button type="button" class="button button--ghost" :disabled="busyId === quota.id" @click="toggle(quota)">
              {{ quota.active ? '停用' : '启用' }}
            </button>
            <button type="button" class="button button--ghost danger" :disabled="busyId === quota.id" @click="remove(quota)">
              {{ confirmingDelete === quota.id ? '再点一次删除' : '删除' }}
            </button>
          </div>
        </li>
      </ul>
    </template>

    <UiDialog v-model="editing" :title="editingId === null ? '新建配额' : '修改配额'" width="32rem" :close-on-scrim="false">
      <form :id="`${id}-form`" class="form sans" @submit.prevent="save">
        <label class="field">
          <span>名称</span>
          <input v-model="name" type="text" maxlength="100" placeholder="例如：女生" data-autofocus />
        </label>

        <fieldset class="field">
          <legend>条件</legend>
          <div class="modes" role="radiogroup" aria-label="条件的写法">
            <label><input v-model="mode" type="radio" value="pick" :disabled="variables.length === 0" />选题目和选项</label>
            <label><input v-model="mode" type="radio" value="expression" />直接写表达式</label>
          </div>
          <template v-if="mode === 'pick'">
            <select :value="variableCode" aria-label="题目" @change="chooseVariable(($event.target as HTMLSelectElement).value)">
              <option v-for="candidate in variables" :key="candidate.code" :value="candidate.code">{{ candidate.title }}（{{ candidate.code }}）</option>
            </select>
            <div v-if="variable" class="choices">
              <label v-for="choice in variable.choices" :key="choice.value" class="choice">
                <input v-model="picked" type="checkbox" :value="choice.value" />{{ choice.label }}
              </label>
            </div>
            <small v-if="variable?.multiple">多选题：选了其中任何一项就算落进这个配额。</small>
          </template>
          <textarea v-else v-model="expression" class="mono" rows="3" maxlength="1000" placeholder='{性别} = "女" and {年级} in ["1", "2"]' />
          <p v-if="condition" class="preview">条件：<code class="mono">{{ condition }}</code></p>
          <small>按当前发布的版本检查变量名。条件能判断之前（题还没答）不会拦人；只用隐藏字段（比如来源）的条件在开始作答时判断。</small>
        </fieldset>

        <label class="field">
          <span>数量</span>
          <input v-model="limit" type="number" min="1" step="1" inputmode="numeric" placeholder="例如 100" />
          <small>和回收上限同一口径：已提交和可疑的答卷，不含测试答卷。已经在填的人满额后仍能提交，最终可能略多。</small>
        </label>
        <p class="form-error" role="alert">{{ formError }}</p>
      </form>
      <template #footer>
        <button type="button" class="button button--ghost" @click="editing = false">取消</button>
        <button type="submit" :form="`${id}-form`" class="button button--ink" :disabled="saving">{{ saving ? '保存中' : '保存' }}</button>
      </template>
    </UiDialog>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding: var(--space-5);
}

.panel-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

h2 {
  font-size: var(--text-h3);
}

.lead,
.empty {
  max-width: 42rem;
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.action-error {
  font-size: var(--text-sm);
  color: var(--danger);
}

.quotas {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(16rem, 1fr));
  gap: var(--space-3);
  padding: 0;
  margin: 0;
  list-style: none;
}

.quota {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding: var(--space-4);
}

.quota-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-2);
}

h3 {
  min-width: 0;
  font-size: var(--text-body);
  overflow-wrap: anywhere;
}

.pill {
  flex: none;
  padding: 2px 9px;
  border-radius: var(--radius-pill);
  background: var(--success-tint);
  color: var(--success);
  font-size: var(--text-xs);
  font-weight: 500;
}

.pill[data-tone='full'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.pill[data-tone='inactive'] {
  background: var(--secondary);
  color: var(--ink-muted);
}

.condition {
  font-size: var(--text-xs);
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

.bar {
  height: 6px;
  overflow: hidden;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
}

.bar span {
  display: block;
  height: 100%;
  background: var(--primary);
  transition: width var(--dur-slow) var(--ease-out);
}

.counts {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-1) var(--space-3);
  font-size: var(--text-sm);
}

.counts span + span {
  color: var(--ink-muted);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
  padding-top: var(--space-2);
  border-top: 1px solid var(--line);
}

.danger {
  color: var(--danger);
}

.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  font-size: var(--text-sm);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding: 0;
  margin: 0;
  border: 0;
  font-weight: 500;
}

legend {
  margin-bottom: var(--space-1);
  font-weight: 600;
}

.field input[type='text'],
.field input[type='number'],
select,
textarea {
  min-width: 0;
  min-height: 40px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font: inherit;
  font-weight: 400;
}

textarea {
  resize: vertical;
}

.modes,
.choices {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2) var(--space-4);
  font-weight: 400;
}

.modes label,
.choice {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.preview {
  font-weight: 400;
  overflow-wrap: anywhere;
}

small {
  font-size: var(--text-xs);
  font-weight: 400;
  color: var(--ink-muted);
}

.form-error {
  min-height: 1.4em;
  color: var(--danger);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }
}
</style>
