<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { listEvents, type SurveyEvent } from '@/api/events'
import type { ApiError } from '@/api/http'
import StatusBlock from './StatusBlock.vue'
import { groupEvents, type FeedEntry } from './events'
import { formatDateTime } from './format'

/** 概览页的“动态”（EXT-05）：事件总线记下的发布、状态变化、答卷和投放。 */
const props = defineProps<{ surveyId: string }>()

const PAGE = 30
const events = shallowRef<SurveyEvent[]>([])
const loading = ref(true)
const more = ref(false)
const failure = ref('')
const exhausted = ref(false)

const entries = computed(() => groupEvents(events.value))
/** 动态从加入记录功能后才有；最早一条不是“创建”说明更早的操作没记下来。 */
const truncated = computed(() => exhausted.value && events.value.length > 0 && events.value[events.value.length - 1].type !== 'survey.created')

async function fetchPage(before?: number) {
  const page = await listEvents(props.surveyId, { before, limit: PAGE })
  exhausted.value = page.length < PAGE
  return page
}

async function reload() {
  loading.value = true
  failure.value = ''
  try {
    events.value = await fetchPage()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

async function loadMore() {
  const oldest = events.value[events.value.length - 1]
  if (!oldest) return
  more.value = true
  failure.value = ''
  try {
    events.value = [...events.value, ...(await fetchPage(oldest.id))]
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    more.value = false
  }
}

/** 合并的行写起止时间；同一天只写一次日期。 */
function when(entry: FeedEntry): string {
  const to = formatDateTime(entry.to)
  if (entry.from === entry.to) return to
  const from = formatDateTime(entry.from)
  return from.slice(0, 10) === to.slice(0, 10) ? `${from}–${to.slice(11)}` : `${from} – ${to}`
}

onMounted(() => void reload())
defineExpose({ reload })
</script>

<template>
  <section class="section feed sans" aria-labelledby="feed-title">
    <h2 id="feed-title">动态</h2>
    <p class="note">谁在什么时候发布、暂停、改了投放，什么时候收到答卷。同一天里连续收到的答卷合成一行。</p>
    <StatusBlock v-if="loading" kind="loading" />
    <template v-else>
      <ol v-if="entries.length" class="timeline">
        <li v-for="entry in entries" :key="entry.key" class="entry" :data-tone="entry.tone">
          <span class="dot" aria-hidden="true" />
          <p class="text">{{ entry.text }}</p>
          <time class="when mono" :datetime="entry.to">{{ when(entry) }}</time>
        </li>
      </ol>
      <p v-else-if="!failure" class="note">还没有动态。动态从加入记录功能后开始累积，更早的操作不在这里。</p>
      <p v-if="failure" class="error" role="alert">动态没有读取成功：{{ failure }}</p>
      <button v-if="!exhausted || failure" type="button" class="button button--ghost more" :disabled="more" @click="events.length ? loadMore() : reload()">
        {{ more ? '读取中' : failure ? '重试' : '更早的动态' }}
      </button>
      <p v-if="truncated" class="note">更早的操作发生在开始记录动态之前，这里没有。</p>
    </template>
  </section>
</template>

<style scoped>
.feed {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-5) var(--space-6);
  font-size: var(--text-sm);
}

.feed h2 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
}

.note {
  color: var(--ink-muted);
}

.error {
  color: var(--danger);
  font-size: var(--text-label);
}

.timeline {
  display: flex;
  flex-direction: column;
  margin: 0;
  padding: 0;
  list-style: none;
}

/* 左侧一条竖线串起各行，圆点落在线上。 */
.entry {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-1) var(--space-4);
  padding: var(--space-2) 0 var(--space-2) var(--space-6);
}

.entry::before {
  content: '';
  position: absolute;
  top: 0;
  bottom: 0;
  left: 5px;
  width: 1px;
  background: var(--line);
}

.entry:first-child::before {
  top: calc(var(--space-2) + 0.6em);
}

.entry:last-child::before {
  bottom: calc(100% - var(--space-2) - 0.6em);
}

.dot {
  position: absolute;
  top: calc(var(--space-2) + 0.6em - 5px);
  left: 0;
  width: 11px;
  height: 11px;
  border: 2px solid var(--line-ink);
  border-radius: var(--radius-pill);
  background: var(--surface);
}

.entry[data-tone='notice'] .dot {
  border-color: var(--warning);
  background: var(--warning-tint);
}

.text {
  flex: 1 1 16em;
  min-width: 0;
  color: var(--ink);
  overflow-wrap: anywhere;
}

.when {
  margin-left: auto;
  color: var(--ink-muted);
  font-size: var(--text-xs);
  white-space: nowrap;
}

.more {
  align-self: flex-start;
}

.more:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

@media (max-width: 640px) {
  .feed {
    padding: var(--space-4);
  }

  .when {
    margin-left: 0;
  }
}
</style>
