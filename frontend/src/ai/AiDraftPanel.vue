<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { useRouter } from 'vue-router'
import { generateDraft, type GeneratedDraft } from '@/api/ai'
import type { ApiError } from '@/api/http'
import { createSurvey } from '@/api/surveys'
import RippleMark from '@/components/ui/RippleMark.vue'
import { blocksInFlowOrder } from '@/editor/operations'
import { findQuestionType } from '@/questions/registry'
import AiMark from './AiMark.vue'
import { useAiStatus } from './useAiStatus'

/** 用 AI 起草（AI-04、AI-05）：草稿先给人看，点“创建”才落库。 */
const MAX_GOAL = 2000

const emit = defineEmits<{ cancel: [] }>()
const router = useRouter()
const { reason, ready } = useAiStatus()

const goal = ref('')
const kind = ref('survey')
const draft = shallowRef<GeneratedDraft | null>(null)
const generating = ref(false)
const creating = ref(false)
const failure = ref('')

const blocks = computed(() => (draft.value ? blocksInFlowOrder(draft.value.definition) : []))
const errorCount = computed(() => draft.value?.report.diagnostics.filter((entry) => entry.severity === 'error').length ?? 0)
const warningCount = computed(() => draft.value?.report.diagnostics.filter((entry) => entry.severity === 'warning').length ?? 0)

async function generate() {
  const text = goal.value.trim()
  if (!text) {
    failure.value = '请填写研究目标'
    return
  }
  generating.value = true
  failure.value = ''
  try {
    draft.value = await generateDraft(text, kind.value)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    generating.value = false
  }
}

async function create() {
  const current = draft.value
  if (!current) return
  creating.value = true
  failure.value = ''
  try {
    const { meta } = current.definition
    const created = await createSurvey({ title: meta.title, kind: meta.kind, definition: current.definition })
    void router.push({ name: 'survey-edit', params: { surveyId: created.id } })
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    creating.value = false
  }
}

function discard() {
  draft.value = null
  failure.value = ''
}
</script>

<template>
  <form v-if="!draft" class="form" @submit.prevent="generate">
    <label class="field">
      <span>研究目标</span>
      <textarea v-model="goal" rows="5" :maxlength="MAX_GOAL" required placeholder="想了解什么、问谁、结果用来做什么" />
      <small class="mono">{{ goal.length }} / {{ MAX_GOAL }}</small>
    </label>
    <label class="field">
      <span>问卷类型</span>
      <select v-model="kind">
        <option value="survey">普通调查</option>
        <option value="research">研究问卷</option>
      </select>
    </label>
    <p v-if="!ready" class="muted">{{ reason }}</p>
    <p v-if="generating" class="waiting" role="status"><RippleMark :size="20" />正在生成，可能需要一两分钟。</p>
    <p v-if="failure" class="danger" role="alert">{{ failure }}</p>
    <div class="actions">
      <button type="button" class="button button--ghost" @click="emit('cancel')">取消</button>
      <button type="submit" class="button button--ink" :disabled="!ready || generating">{{ generating ? '生成中' : '生成草稿' }}</button>
    </div>
  </form>

  <div v-else class="form">
    <p class="note"><AiMark>这份草稿由 AI 生成，题目需要你检查修改</AiMark></p>
    <h3>{{ draft.definition.meta.title }}</h3>
    <dl>
      <div><dt>错误</dt><dd class="mono" :data-bad="errorCount > 0">{{ errorCount }}</dd></div>
      <div><dt>警告</dt><dd class="mono">{{ warningCount }}</dd></div>
      <div><dt>自动修复</dt><dd class="mono">{{ draft.attempts - 1 }} 轮</dd></div>
    </dl>
    <p v-if="errorCount > 0" class="danger">编译还有错误，创建后要在编辑器里修复才能发布。</p>
    <section v-for="block in blocks" :key="block.id" class="raised block">
      <h4>{{ block.title || '未命名题组' }}</h4>
      <p v-if="block.items.length === 0" class="muted">这一页没有题目。</p>
      <ol v-else>
        <li v-for="item in block.items" :key="item.id">
          {{ item.title }}
          <span class="muted">{{ findQuestionType(item.type)?.label ?? item.type }}</span>
        </li>
      </ol>
    </section>
    <p class="mono muted">{{ draft.model }}</p>
    <p v-if="failure" class="danger" role="alert">{{ failure }}</p>
    <div class="actions">
      <button type="button" class="button button--ghost" :disabled="creating" @click="discard">放弃</button>
      <button type="button" class="button button--ink" :disabled="creating" @click="create">{{ creating ? '创建中' : '用这份草稿创建' }}</button>
    </div>
  </div>
</template>

<style scoped>
.form,
.field {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.form {
  gap: var(--space-4);
}

.field {
  gap: var(--space-1);
  font-weight: 500;
}

textarea,
select {
  width: 100%;
  min-height: 40px;
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-size: var(--text-sm);
  resize: vertical;
}

small {
  align-self: flex-end;
  font-size: var(--text-xs);
  font-weight: 400;
  color: var(--ink-muted);
}

.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.danger {
  color: var(--danger);
}

.waiting {
  display: flex;
  align-items: center;
  gap: var(--space-2);
}

.block {
  padding: var(--space-3) var(--space-4);
}

.note {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--info-tint);
}

h3 {
  font-family: var(--font-serif);
  font-size: var(--text-body);
  overflow-wrap: anywhere;
}

h4 {
  margin: 0;
  font-size: var(--text-sm);
  font-weight: 600;
}

dl {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--space-3);
  margin: 0;
}

dt {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

dd {
  margin: 0;
  font-size: var(--text-h3);
  font-weight: 700;
}

dd[data-bad='true'] {
  color: var(--danger);
}

ol {
  padding-left: var(--space-5);
  margin: var(--space-1) 0 0;
}

li {
  overflow-wrap: anywhere;
}

.actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
}
</style>
