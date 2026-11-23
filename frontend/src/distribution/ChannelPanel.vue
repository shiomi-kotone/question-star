<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, useId } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { compareChannels, type ChannelComparison } from '@/api/distributions'
import type { ApiError } from '@/api/http'
import { formatDuration as durationText, formatPercent as percentText } from '@/analysis/format'
import { channelConclusion } from './channels'

/**
 * 渠道分析（DST-16）：比较各个链接的回收情况，口径和概览页相同。
 * 结论是否在各渠道都成立，看分析页“结论体检”里按投放链接分组的结果。
 */
const props = defineProps<{ surveyId: string }>()

const id = useId()
const loading = ref(true)
const failure = ref('')
const result = shallowRef<ChannelComparison | null>(null)

const conclusion = computed(() => (result.value ? channelConclusion(result.value) : ''))

async function load() {
  loading.value = true
  failure.value = ''
  try {
    result.value = await compareChannels(props.surveyId)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

defineExpose({ load })
onMounted(() => void load())
</script>

<template>
  <section class="section panel" :aria-labelledby="`${id}-title`">
    <header class="panel-head">
      <div>
        <h2 :id="`${id}-title`">渠道对比</h2>
        <p class="lead sans">每个链接的回收情况，口径和概览页相同，不含测试答卷。完成率 = 完成 / 开始。</p>
      </div>
      <button v-if="!loading" type="button" class="button button--ghost sans" @click="load">刷新</button>
    </header>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !result" kind="loading" />
    <template v-else-if="result">
      <div class="table-wrap">
        <table class="sans">
          <thead>
            <tr>
              <th scope="col">链接</th>
              <th scope="col" class="num">名单</th>
              <th scope="col" class="num">开始</th>
              <th scope="col" class="num">完成</th>
              <th scope="col" class="num">完成率</th>
              <th scope="col" class="num">可疑</th>
              <th scope="col" class="num">配额已满</th>
              <th scope="col" class="num">中位用时</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="channel in result.channels" :key="channel.id">
              <th scope="row">{{ channel.name }}</th>
              <td class="num mono">
                <template v-if="channel.roster">{{ channel.invited }}<small v-if="channel.responseRate !== null">（回复 {{ percentText(channel.responseRate) }}）</small></template>
                <template v-else>—</template>
              </td>
              <td class="num mono">{{ channel.overview.started }}</td>
              <td class="num mono">{{ channel.overview.submitted + channel.overview.flagged }}</td>
              <td class="num mono">{{ percentText(channel.overview.completionRate) }}</td>
              <td class="num mono">{{ channel.overview.flagged }}</td>
              <td class="num mono">{{ channel.overview.screened }}</td>
              <td class="num mono">{{ durationText(channel.overview.medianDurationMs) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p class="conclusion sans">{{ conclusion }}</p>
      <p class="hint sans">
        结论在各渠道是否一致，到<RouterLink :to="{ name: 'survey-analysis', params: { surveyId } }">分析页</RouterLink>的“结论体检”里选“投放链接”。
      </p>
    </template>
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
.hint {
  max-width: 42rem;
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.table-wrap {
  overflow-x: auto;
}

table {
  width: 100%;
  border-collapse: collapse;
  font-size: var(--text-sm);
}

th,
td {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--line);
  text-align: left;
  white-space: nowrap;
}

thead th {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

tbody tr:hover {
  background: var(--secondary);
}

tbody th {
  min-width: 7rem;
  font-weight: 500;
  white-space: normal;
}

.num {
  text-align: right;
}

small {
  margin-left: 4px;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.conclusion {
  font-size: var(--text-sm);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }
}
</style>
