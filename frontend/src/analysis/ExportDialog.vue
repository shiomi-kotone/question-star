<script setup lang="ts">
import { ref, watch } from 'vue'
import type { ApiError } from '@/api/http'
import { downloadExport } from '@/api/exports'
import UiDialog from '@/components/ui/UiDialog.vue'
import type { ExportFormat } from './export'

/** 导出答卷（RPT-01）：选格式、值的形式、是否含无效答卷。范围和分析页相同：当前发布版本，加上和它之间没有破坏性改动的旧版本（MGT-10）。 */
const props = defineProps<{ surveyId: string }>()
const open = defineModel<boolean>({ default: false })

const format = ref<ExportFormat>('xlsx')
const labels = ref(false)
const includeInvalid = ref(false)
const busy = ref(false)
const error = ref('')
const done = ref('')

watch(open, (value) => {
  if (value) {
    error.value = ''
    done.value = ''
  }
})

async function run() {
  busy.value = true
  error.value = ''
  done.value = ''
  try {
    const name = await downloadExport(props.surveyId, { format: format.value, labels: labels.value, includeInvalid: includeInvalid.value })
    done.value = `已开始下载 ${name}`
  } catch (cause) {
    error.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <UiDialog v-model="open" title="导出答卷">
    <form id="export-responses" class="form" @submit.prevent="run">
      <fieldset>
        <legend>格式</legend>
        <label class="option">
          <input v-model="format" type="radio" value="xlsx" data-autofocus />
          <span><strong>Excel（.xlsx）</strong>第一行冻结，另附一张“变量说明”列出题干和取值。</span>
        </label>
        <label class="option">
          <input v-model="format" type="radio" value="csv" />
          <span><strong>CSV</strong>UTF-8 编码，Excel、SPSS、R、Python 都能直接读。</span>
        </label>
        <label class="option">
          <input v-model="format" type="radio" value="spss" />
          <span><strong>SPSS（.sps + .csv）</strong>压缩包里是原始值的数据和一份 SPSS 语法，运行语法就读入数据，变量标签、取值标签都设好了；PSPP 也能用。</span>
        </label>
      </fieldset>
      <fieldset v-if="format !== 'spss'">
        <legend>值</legend>
        <label class="option">
          <input v-model="labels" type="radio" :value="false" />
          <span><strong>原始值</strong>选项值和数字，适合拿去做统计。</span>
        </label>
        <label class="option">
          <input v-model="labels" type="radio" :value="true" />
          <span><strong>显示文字</strong>选项文字和“是 / 否”，适合直接阅读。</span>
        </label>
      </fieldset>
      <label class="option check">
        <input v-model="includeInvalid" type="checkbox" />
        <span>同时导出已标记为无效的答卷</span>
      </label>
      <p class="hint">导出当前发布版本的已提交和可疑答卷，和它之间没有破坏性改动的旧版本一起导出，并多一列“版本”。不含测试答卷。列名是变量名，多选题的多个值用分号连接。</p>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <p v-else-if="done" class="hint" role="status">{{ done }}</p>
    </form>
    <template #footer>
      <button type="button" class="button button--ghost" @click="open = false">关闭</button>
      <button type="submit" form="export-responses" class="button button--ink" :disabled="busy">{{ busy ? '正在生成' : '导出' }}</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

fieldset {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  border: 0;
}

legend {
  padding: 0;
  margin-bottom: var(--space-2);
  font-weight: 500;
}

.option {
  display: flex;
  gap: var(--space-2);
  align-items: flex-start;
  color: var(--ink-muted);
  font-size: var(--text-label);
  cursor: pointer;
}

.option input {
  margin-top: 4px;
}

.option strong {
  display: block;
  color: var(--ink);
  font-size: var(--text-sm);
  font-weight: 500;
}

.check {
  color: var(--ink);
  font-size: var(--text-sm);
}

.check input {
  margin-top: 5px;
}

.hint {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.error {
  font-size: var(--text-label);
  color: var(--danger);
}

.button:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}
</style>
