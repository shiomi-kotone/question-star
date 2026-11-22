<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import type { ApiError } from '@/api/http'
import { getPurgePreview, purgeSurvey, type PurgePreview, type PurgeRecord } from '@/api/surveys'
import UiDialog from '@/components/ui/UiDialog.vue'
import { confirmMatches } from './purge'

/**
 * 彻底删除（MGT-16）的确认弹窗。打开时先取预览：会删掉什么、会留下什么、删除前要知道的事；
 * 输入问卷标题后才能删。清单由后端 PurgePolicy 写好，这里只负责展示。
 */
const props = defineProps<{ survey: { id: number; title: string } | null }>()
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ purged: [record: PurgeRecord] }>()

const preview = shallowRef<PurgePreview | null>(null)
const typed = ref('')
const error = ref('')
const busy = ref(false)

const canPurge = computed(() => preview.value !== null && confirmMatches(preview.value.title, typed.value) && !busy.value)

watch(open, (value) => {
  if (value) void load()
})

async function load() {
  preview.value = null
  typed.value = ''
  error.value = ''
  if (!props.survey) return
  try {
    preview.value = await getPurgePreview(props.survey.id)
  } catch (cause) {
    error.value = (cause as ApiError).message
  }
}

async function confirm() {
  if (!props.survey || !canPurge.value) return
  busy.value = true
  error.value = ''
  try {
    const record = await purgeSurvey(props.survey.id, typed.value)
    open.value = false
    emit('purged', record)
  } catch (cause) {
    error.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <UiDialog v-model="open" title="彻底删除" width="36rem" :close-on-scrim="false">
    <form id="purge-survey" class="form sans" @submit.prevent="confirm">
      <p class="lead">“{{ survey?.title }}”会被永久删除，删除后无法恢复。</p>
      <p v-if="!preview && !error" class="note" role="status">正在统计…</p>
      <template v-if="preview">
        <div class="group">
          <h3>会删掉</h3>
          <ul>
            <li v-for="line in preview.deleted" :key="line">{{ line }}</li>
          </ul>
        </div>
        <div class="group">
          <h3>会留下</h3>
          <ul>
            <li v-for="line in preview.kept" :key="line">{{ line }}</li>
          </ul>
        </div>
        <div class="group group--notes">
          <h3>删除前要知道</h3>
          <ul>
            <li v-for="line in preview.notes" :key="line">{{ line }}</li>
          </ul>
        </div>
        <label class="field">
          <span>输入问卷标题确认</span>
          <input v-model="typed" type="text" :placeholder="preview.title" autocomplete="off" spellcheck="false" data-autofocus />
        </label>
      </template>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
    </form>
    <template #footer>
      <button type="button" class="button button--ghost" @click="open = false">取消</button>
      <button type="submit" form="purge-survey" class="button button--ink" :disabled="!canPurge">{{ busy ? '删除中' : '彻底删除' }}</button>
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

.lead,
.group h3 {
  margin: 0;
}

.lead {
  font-weight: 600;
}

.group {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.group h3 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.group ul {
  margin: 0;
  padding-left: 1.2em;
}

.group--notes li::marker {
  color: var(--warning);
}

.note {
  color: var(--ink-muted);
}

.error {
  color: var(--danger);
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
