<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import type { ApiError } from '@/api/http'
import { downloadImportTemplate, importFromExcel, importFromText, type ImportResult } from '@/api/questionImport'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { findQuestionType } from '@/questions/registry'
import { useEditorStore } from '@/stores/editor'
import { blocksInFlowOrder, insertSuggested } from './operations'

/**
 * 批量建题（EDT-12 粘贴文本、EDT-13 Excel 导入）：后端解析出建议的题目，这里预览，确认后加到选中的题组末尾，可以撤销。
 * 导入的题是自编题；成熟量表要从量表库插入，才能核对原文。
 */
const open = defineModel<boolean>({ required: true })
const emit = defineEmits<{ inserted: [itemId: string] }>()
const store = useEditorStore()

const SAMPLE = `1. 你目前的年级是？
A. 大一
B. 大二
C. 大三
2. 你主要在哪些场景使用 AI？（多选）
A. 写作  B. 编程  C. 复习  D. 其他（请注明）
3. 你对课程还有什么建议？（简答）（选答）`

const mode = ref<'text' | 'excel'>('text')
const text = ref('')
const file = shallowRef<File | null>(null)
const result = shallowRef<ImportResult | null>(null)
const busy = ref(false)
const failure = ref('')
const blockId = ref('')

const blocks = computed(() => (store.definition ? blocksInFlowOrder(store.definition) : []))

watch(open, (value) => {
  if (!value) return
  result.value = null
  failure.value = ''
  const selected = blocks.value.find((block) => block.items.some((item) => item.id === store.selectedItemId))
  blockId.value = selected?.id ?? blocks.value.at(-1)?.id ?? ''
})

function typeLabel(type: string): string {
  return findQuestionType(type)?.label ?? type
}

function choicesOf(item: ImportResult['items'][number]): string[] {
  const choices = (item.props?.choices as Array<{ label: string }> | undefined) ?? []
  return choices.map((choice) => choice.label)
}

function pickFile(event: Event) {
  file.value = (event.target as HTMLInputElement).files?.[0] ?? null
  result.value = null
}

async function parse() {
  if (!store.surveyId) return
  busy.value = true
  failure.value = ''
  try {
    result.value = mode.value === 'text' ? await importFromText(store.surveyId, text.value) : file.value ? await importFromExcel(store.surveyId, file.value) : null
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}

async function template() {
  if (!store.surveyId) return
  try {
    await downloadImportTemplate(store.surveyId)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

function add() {
  const items = result.value?.items
  if (!items?.length || !blockId.value) return
  let first = ''
  store.mutate((draft) => {
    first = insertSuggested(draft, blockId.value, items)[0]?.id ?? ''
  })
  open.value = false
  if (first) emit('inserted', first)
}
</script>

<template>
  <UiDrawer v-model="open" width="34rem">
    <template #title>批量添加题目</template>
    <div class="body sans">
      <div class="tabs" role="tablist" aria-label="导入方式">
        <button type="button" role="tab" :aria-selected="mode === 'text'" @click="mode = 'text'; result = null">粘贴文本</button>
        <button type="button" role="tab" :aria-selected="mode === 'excel'" @click="mode = 'excel'; result = null">Excel 导入</button>
      </div>

      <template v-if="mode === 'text'">
        <p class="hint">题目以编号开头，选项以 A. B. 开头；题目后面可以标（多选）（简答）（数字）（量表）（选答）。没标题型时，有选项算单选，没选项算填空。</p>
        <label class="field">
          <span>题目文字</span>
          <textarea v-model="text" rows="12" :placeholder="SAMPLE" />
        </label>
        <button type="button" class="link" @click="text = SAMPLE">填入示例</button>
      </template>
      <template v-else>
        <p class="hint">第一行是表头，要有“题目”列，可选“题型”“选项”“必答”“变量名”“说明”；多个选项用竖线 | 或换行隔开。</p>
        <button type="button" class="link" @click="template">下载模板</button>
        <label class="field">
          <span>Excel 文件（.xlsx、.xls，不超过 1 MB）</span>
          <input type="file" accept=".xlsx,.xls" @change="pickFile" />
        </label>
      </template>

      <div class="actions">
        <button type="button" class="button button--ink" :disabled="busy || (mode === 'text' ? !text.trim() : !file)" @click="parse">{{ busy ? '解析中' : '解析' }}</button>
      </div>
      <p v-if="failure" class="danger" role="alert">{{ failure }}</p>

      <section v-if="result" class="preview" aria-label="解析结果">
        <h3>解析出 {{ result.items.length }} 道题</h3>
        <ul v-if="result.warnings.length" class="warnings">
          <li v-for="warning in result.warnings" :key="warning">{{ warning }}</li>
        </ul>
        <ol class="items">
          <li v-for="(item, index) in result.items" :key="index">
            <span class="type">{{ typeLabel(item.type) }}</span>
            <span class="title">{{ item.title }}</span>
            <span v-if="item.required === false" class="muted">选答</span>
            <span v-if="choicesOf(item).length" class="muted options">{{ choicesOf(item).join(' / ') }}</span>
          </li>
        </ol>
        <p class="hint">导入的题都是自编题。成熟量表请用“插入成熟量表”，这样才能核对原文。</p>
      </section>
    </div>
    <template v-if="result?.items.length" #footer>
      <div class="footer sans">
        <label>
          <span>加到</span>
          <select v-model="blockId">
            <option v-for="(block, index) in blocks" :key="block.id" :value="block.id">第 {{ index + 1 }} 页 · {{ block.title || '未命名题组' }}</option>
          </select>
        </label>
        <button type="button" class="button button--ink" @click="add">添加 {{ result.items.length }} 道题</button>
      </div>
    </template>
  </UiDrawer>
</template>

<style scoped>
.body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.tabs {
  display: flex;
  gap: var(--space-1);
}

.tabs button {
  height: 32px;
  padding: 0 var(--space-3);
  border: 0;
  border-radius: var(--radius);
  background: var(--secondary);
  font-size: var(--text-label);
  cursor: pointer;
}

.tabs button[aria-selected='true'] {
  background: var(--ink);
  color: var(--on-primary);
}

.hint,
.muted {
  margin: 0;
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-size: var(--text-label);
  font-weight: 500;
}

textarea {
  padding: var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-family: inherit;
  font-weight: 400;
  resize: vertical;
}

.link {
  align-self: flex-start;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-size: var(--text-label);
  cursor: pointer;
}

.actions {
  display: flex;
  justify-content: flex-end;
}

.danger {
  margin: 0;
  color: var(--danger);
}

.preview {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding-top: var(--space-3);
  border-top: 1px solid var(--line);
}

h3 {
  margin: 0;
  font-size: var(--text-sm);
  font-weight: 600;
}

.warnings {
  margin: 0;
  padding-left: 1.2em;
  color: var(--warning);
  font-size: var(--text-xs);
}

.items {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding-left: 1.6em;
}

.items li {
  overflow-wrap: anywhere;
}

.type {
  margin-right: var(--space-2);
  padding: 0 var(--space-2);
  border-radius: var(--radius-pill);
  background: var(--secondary);
  font-size: var(--text-xs);
}

.title {
  margin-right: var(--space-2);
}

.options {
  display: block;
}

.footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: var(--space-3);
  width: 100%;
}

.footer label {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-label);
}

select {
  min-height: 34px;
  max-width: 16rem;
  padding: var(--space-1) var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
}
</style>
