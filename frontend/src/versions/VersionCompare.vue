<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import type { ApiError } from '@/api/http'
import { getVersionDiff, type VersionDiffView, type VersionKey, type VersionSummary } from '@/api/surveys'
import VersionDiffList from './VersionDiffList.vue'
import { diffHeadline } from './diff'

/** 任选两个版本对比（MGT-10），草稿也可以选。放在概览页的抽屉里。 */
const props = defineProps<{ surveyId: string; versions: VersionSummary[]; from: VersionKey; to: VersionKey }>()

const from = ref<VersionKey>(props.from)
const to = ref<VersionKey>(props.to)
const view = shallowRef<VersionDiffView | null>(null)
const loading = ref(false)
const failure = ref('')
let latest = 0

async function load() {
  const ticket = ++latest
  loading.value = true
  failure.value = ''
  try {
    const result = await getVersionDiff(props.surveyId, from.value, to.value)
    if (ticket === latest) view.value = result
  } catch (cause) {
    if (ticket === latest) failure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) loading.value = false
  }
}

watch(() => [props.from, props.to], () => {
  from.value = props.from
  to.value = props.to
})
watch([from, to], () => void load(), { immediate: true })
</script>

<template>
  <div class="compare sans">
    <div class="pickers">
      <label class="field">
        <span>从</span>
        <select v-model="from">
          <option v-for="version in versions" :key="version.id" :value="version.number">v{{ version.number }} · {{ version.responseCount }} 份答卷</option>
          <option value="draft">草稿</option>
        </select>
      </label>
      <span class="arrow" aria-hidden="true">→</span>
      <label class="field">
        <span>到</span>
        <select v-model="to">
          <option v-for="version in versions" :key="version.id" :value="version.number">v{{ version.number }} · {{ version.responseCount }} 份答卷</option>
          <option value="draft">草稿</option>
        </select>
      </label>
    </div>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !view" kind="loading" />
    <template v-else-if="view">
      <p class="headline" :data-level="view.level ?? 'none'">{{ diffHeadline(view) }}</p>
      <VersionDiffList v-if="view.changes.length" :changes="view.changes" />
    </template>
  </div>
</template>

<style scoped>
.compare {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.pickers {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-2) var(--space-3);
}

.field {
  display: flex;
  flex: 1 1 10rem;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

.field select {
  width: 100%;
  min-height: 36px;
  padding: var(--space-1) 10px;
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
  font-weight: 400;
  transition: border-color var(--dur-fast) var(--ease-out);
}

.field select:hover {
  border-color: var(--ink-muted);
}

.arrow {
  padding-bottom: var(--space-2);
  color: var(--ink-muted);
}

.headline {
  font-weight: 500;
}

.headline[data-level='breaking'] {
  color: var(--danger);
}
</style>
