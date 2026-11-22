<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import type { ApiError } from '@/api/http'
import { checkImport, importSurvey, type ImportCheck, type SurveyDetail } from '@/api/surveys'
import UiDialog from '@/components/ui/UiDialog.vue'
import { factLine } from '@/templates/facts'
import { fileProblem, INTEGRITY_LABELS, parseFile, sortedNotes, sourceLine } from './surveyFile'

/**
 * 从 JSON 文件导入问卷（MGT-15）。两步：选文件后先让后端检查（协议、类型、校验和、量表、编译摘要），
 * 用户看过检查结果、确认标题再导入。导入时后端会重新检查，这里的结果只用于展示。
 */
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ imported: [survey: SurveyDetail] }>()

const input = ref<HTMLInputElement | null>(null)
const fileName = ref('')
const content = shallowRef<unknown>(null)
const check = shallowRef<ImportCheck | null>(null)
const title = ref('')
const error = ref('')
const details = ref<string[]>([])
const busy = ref(false)
const dragging = ref(false)

watch(open, (value) => {
  if (value) reset()
})

function reset() {
  fileName.value = ''
  content.value = null
  check.value = null
  title.value = ''
  clearError()
  busy.value = false
  if (input.value) input.value.value = ''
}

function clearError() {
  error.value = ''
  details.value = []
}

function fail(cause: unknown) {
  const apiError = cause as ApiError
  error.value = apiError.message
  details.value = (apiError.details ?? []).filter((detail): detail is string => typeof detail === 'string')
}

function onPick(event: Event) {
  const file = (event.target as HTMLInputElement).files?.[0]
  if (file) void read(file)
}

function onDrop(event: DragEvent) {
  dragging.value = false
  const file = event.dataTransfer?.files?.[0]
  if (file) void read(file)
}

async function read(file: File) {
  reset()
  fileName.value = file.name
  const problem = fileProblem(file)
  if (problem) {
    error.value = problem
    return
  }
  busy.value = true
  try {
    const parsed = parseFile(await file.text())
    if (!parsed.ok) {
      error.value = parsed.message
      return
    }
    content.value = parsed.value
    const result = await checkImport(parsed.value)
    check.value = result
    title.value = result.title
  } catch (cause) {
    fail(cause)
  } finally {
    busy.value = false
  }
}

async function confirm() {
  if (!check.value || content.value === null) return
  busy.value = true
  clearError()
  try {
    const created = await importSurvey(content.value, title.value.trim() || check.value.title)
    open.value = false
    emit('imported', created)
  } catch (cause) {
    fail(cause)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <UiDialog v-model="open" title="从 JSON 文件导入" width="36rem" :close-on-scrim="false">
    <form id="import-survey" class="form sans" @submit.prevent="confirm">
      <div
        class="pick"
        :class="{ 'pick--over': dragging }"
        @dragover.prevent="dragging = true"
        @dragleave="dragging = false"
        @drop.prevent="onDrop"
      >
        <label class="button button--ghost">
          <input ref="input" class="file" type="file" accept=".json,application/json" :disabled="busy" data-autofocus @change="onPick" />
          {{ fileName ? '换一个文件' : '选择文件' }}
        </label>
        <span v-if="fileName" class="name mono">{{ fileName }}</span>
        <span v-else class="hint">也可以把文件拖到这里。可以是问渠导出的 .wenqu.json，也可以是一份问卷定义。</span>
      </div>

      <p v-if="busy && !check" class="hint" role="status">正在检查…</p>

      <div v-if="error" class="error" role="alert">
        <p>{{ error }}</p>
        <ul v-if="details.length" class="details mono">
          <li v-for="(detail, index) in details" :key="index">{{ detail }}</li>
        </ul>
      </div>

      <template v-if="check">
        <div class="report" aria-live="polite">
          <p v-if="check.source" class="source">{{ sourceLine(check.source) }}</p>
          <p class="facts">
            <span class="integrity" :class="`integrity--${check.integrity}`">{{ INTEGRITY_LABELS[check.integrity] }}</span>
            <span class="mono">{{ check.kindLabel }} · {{ factLine(check.facts) }}</span>
          </p>
          <p v-if="check.facts.scales.length" class="scales">量表：{{ check.facts.scales.join('、') }}</p>
          <p v-if="check.facts.features.length" class="scales">研究设计：{{ check.facts.features.join('、') }}</p>
          <ul class="notes">
            <li v-for="(note, index) in sortedNotes(check.notes)" :key="index" :class="`note--${note.level}`">{{ note.text }}</li>
          </ul>
        </div>
        <label class="field">
          <span>导入后的标题</span>
          <input v-model="title" type="text" maxlength="200" required />
        </label>
      </template>
    </form>
    <template #footer>
      <button type="button" class="button button--ghost" @click="open = false">取消</button>
      <button type="submit" form="import-survey" class="button button--ink" :disabled="busy || !check">{{ busy && check ? '导入中' : '导入并编辑' }}</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  font-size: var(--text-sm);
}

.pick {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-3);
  padding: var(--space-4);
  border: 1px dashed var(--line);
  border-radius: var(--radius);
  background: var(--surface-sunken);
  transition: border-color var(--dur-fast) var(--ease-out);
}

.pick--over {
  border-color: var(--primary);
}

/* 原生文件框只留给读屏和键盘，外观用按钮。 */
.file {
  position: absolute;
  width: 1px;
  height: 1px;
  opacity: 0;
  overflow: hidden;
}

.pick .button:has(.file:focus-visible) {
  outline: 2px solid var(--ring);
  outline-offset: 2px;
}

.name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.hint {
  flex: 1 1 14rem;
  color: var(--ink-muted);
}

.error {
  color: var(--danger);
}

.error p {
  margin: 0;
}

.details {
  margin: var(--space-2) 0 0;
  padding-left: 1.2em;
  font-size: var(--text-xs);
  overflow-wrap: anywhere;
}

.report {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
}

.report p {
  margin: 0;
}

.facts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
}

.integrity {
  padding: 0 var(--space-2);
  border-radius: var(--radius-pill);
  font-size: var(--text-xs);
  line-height: 1.6;
}

.integrity--verified {
  background: var(--success-tint);
  color: var(--success);
}

.integrity--modified {
  background: var(--warning-tint);
  color: var(--warning);
}

.integrity--none {
  background: var(--secondary);
  color: var(--ink-muted);
}

.source,
.scales {
  color: var(--ink-muted);
}

.notes {
  margin: 0;
  padding-left: 1.2em;
}

.note--warning::marker {
  color: var(--warning);
}

.note--info {
  color: var(--ink-muted);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-weight: 600;
}

.field input {
  padding: var(--space-2) var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
  color: var(--ink);
  font: inherit;
  font-weight: 400;
}
</style>
