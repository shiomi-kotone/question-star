<script setup lang="ts">
import { onMounted, ref, shallowRef } from 'vue'
import { listCodableItems, type CodableItem } from '@/api/coding'
import type { ApiError } from '@/api/http'
import BarList from '@/analysis/BarList.vue'
import CodingDrawer from './CodingDrawer.vue'
import { codeBars, frequencyNote } from './coding'

/** 分析页上的开放题编码入口（RSP-07）：列出可以编码的题，点开在抽屉里编码。没有开放题时不显示。 */
const props = defineProps<{ surveyId: string }>()

const items = shallowRef<CodableItem[]>([])
const failure = ref('')
const current = shallowRef<CodableItem | null>(null)
const open = ref(false)

async function load() {
  failure.value = ''
  try {
    items.value = await listCodableItems(props.surveyId)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

function start(item: CodableItem) {
  current.value = item
  open.value = true
}

onMounted(() => void load())
</script>

<template>
  <section v-if="items.length || failure" class="panel section sans" aria-labelledby="coding-title">
    <header>
      <h2 id="coding-title">开放题编码</h2>
      <p class="muted">给文字回答建编码表、逐条编码，再按编码统计。AI 可以建议主题和归类，研究者复核后才算数，页面会算出 AI 和研究者的一致性。</p>
    </header>
    <p v-if="failure" class="danger" role="alert">{{ failure }}</p>
    <ul class="items">
      <li v-for="item in items" :key="item.code" class="item">
        <span class="title">{{ item.title }}</span>
        <span class="muted mono">{{ item.code }} · 回答 {{ item.answered }} · 已复核 {{ item.reviewed }}</span>
        <button type="button" class="button button--ghost" :disabled="item.answered === 0" @click="start(item)">{{ item.reviewed ? '继续编码' : '开始编码' }}</button>
        <div v-if="item.reviewed && item.codes.length" class="frequency">
          <BarList :options="codeBars(item)" />
          <p class="muted">{{ frequencyNote(item) }}</p>
        </div>
      </li>
    </ul>
    <CodingDrawer v-model="open" :survey-id="surveyId" :item="current" @changed="load" />
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
  font-size: var(--text-sm);
}

h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.muted {
  margin: 0;
  color: var(--ink-muted);
}

.items {
  margin: 0;
  padding: 0;
  list-style: none;
}

.item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-4);
  padding: var(--space-3) 0;
  border-top: 1px solid var(--line);
}

.title {
  flex: 1 1 14rem;
  min-width: 0;
  font-weight: 600;
  overflow-wrap: anywhere;
}

.frequency {
  display: flex;
  flex: 1 1 100%;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
}

.danger {
  margin: 0;
  color: var(--danger);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }
}
</style>
