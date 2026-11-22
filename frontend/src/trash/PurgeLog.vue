<script setup lang="ts">
import { onMounted, ref, shallowRef } from 'vue'
import { formatDateTime } from '@/analysis/format'
import type { ApiError } from '@/api/http'
import { listPurges, type PurgeRecord } from '@/api/surveys'

/** 回收站下面的删除记录（MGT-16）：彻底删除后只留下标题、时间和数量，证明删过。 */
const records = shallowRef<PurgeRecord[] | null>(null)
const failure = ref('')

async function load() {
  failure.value = ''
  try {
    records.value = await listPurges()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

defineExpose({ load })
onMounted(() => void load())
</script>

<template>
  <section v-if="failure || (records && records.length)" class="section log sans" aria-labelledby="purge-log-title">
    <h2 id="purge-log-title">删除记录</h2>
    <p class="note">彻底删除的问卷只留下这些记录：标题、删除时间和删掉的数量。答卷内容已经不在系统里。</p>
    <p v-if="failure" class="error" role="alert">删除记录没有读取成功：{{ failure }}</p>
    <ul v-else class="records">
      <li v-for="record in records" :key="record.id" class="record">
        <div class="record-head">
          <span class="title">{{ record.title }}</span>
          <span class="time mono">{{ formatDateTime(record.purgedAt) }}</span>
        </div>
        <p class="lines">{{ record.deleted.join('；') }}</p>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.log {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-5) var(--space-6);
  font-size: var(--text-sm);
}

.log h2 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

.note,
.lines,
.time {
  color: var(--ink-muted);
}

.note,
.lines {
  margin: 0;
}

.error {
  color: var(--danger);
}

.records {
  margin: 0;
  padding: 0;
  list-style: none;
}

.record {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  padding: var(--space-2) 0;
  border-top: 1px solid var(--line);
}

.record-head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-1) var(--space-4);
}

.title {
  font-weight: 600;
  overflow-wrap: anywhere;
}

@media (max-width: 640px) {
  .log {
    padding: var(--space-4);
  }
}
</style>
