<script setup lang="ts">
import { computed } from 'vue'
import type { ScopeVersion } from '@/api/analysis'
import type { VersionSummary } from '@/api/surveys'
import { exclusionText, excludedVersions, mergeCaveats, mergeSummary } from './versionScope'

/**
 * 分析页的统计范围（MGT-10）：默认合并和当前版本之间没有破坏性改动的旧版本，也可以只看某一个版本。
 * 合并时说明合并了哪些版本、要注意什么；没合并的版本写明原因，可以单独查看。
 */
const props = defineProps<{ versions: ScopeVersion[]; all: VersionSummary[]; selected: number | undefined }>()
const emit = defineEmits<{ select: [versionId: number | undefined] }>()

const summary = computed(() => mergeSummary(props.versions))
const caveats = computed(() => mergeCaveats(props.versions))
const excluded = computed(() => excludedVersions(props.versions))
const show = computed(() => props.all.length > 1)

function idOf(number: number): number | undefined {
  return props.all.find((version) => version.number === number)?.id
}

function onChange(event: Event) {
  const value = (event.target as HTMLSelectElement).value
  emit('select', value === '' ? undefined : Number(value))
}
</script>

<template>
  <section v-if="show" class="scope sans" aria-label="统计范围">
    <label class="picker">
      <span>统计范围</span>
      <select :value="selected ?? ''" @change="onChange">
        <option value="">合并可比的版本</option>
        <option v-for="version in all" :key="version.id" :value="version.id">只看 v{{ version.number }}（{{ version.responseCount }} 份答卷）</option>
      </select>
    </label>
    <template v-if="selected === undefined">
      <p v-if="summary">{{ summary }}</p>
      <ul v-if="caveats.length" class="caveats">
        <li v-for="caveat in caveats" :key="caveat.number">
          <span class="mono">v{{ caveat.number }}</span> 到当前版本：{{ caveat.items.join('；') }}。旧版本的答卷在这些新内容上为空。
        </li>
      </ul>
      <ul v-if="excluded.length" class="excluded">
        <li v-for="version in excluded" :key="version.number">
          {{ exclusionText(version) }}
          <button v-if="idOf(version.number) !== undefined && version.responses > 0" type="button" class="act" @click="emit('select', idOf(version.number))">单独查看</button>
        </li>
      </ul>
    </template>
    <p v-else>
      只统计这一个版本的答卷。<button type="button" class="act" @click="emit('select', undefined)">回到合并统计</button>
    </p>
  </section>
</template>

<style scoped>
.scope {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface);
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.picker {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  color: var(--ink);
  font-weight: 500;
}

.picker select {
  min-height: 34px;
  max-width: 100%;
  padding: var(--space-1) 10px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-size: var(--text-label);
  font-weight: 400;
}

.picker select:hover {
  border-color: var(--ink-muted);
}

ul {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding-left: 1.2em;
}

.excluded li::marker {
  color: var(--danger);
}

.act {
  margin-left: var(--space-2);
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary);
  font: inherit;
  cursor: pointer;
}

.act:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}
</style>
