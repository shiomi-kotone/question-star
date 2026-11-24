<script setup lang="ts">
// 对应功能：SCL-09 场景模板
import { computed, onMounted, ref, shallowRef } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import type { ApiError } from '@/api/http'
import { listScales, type ScaleKind, type ScaleSummary } from '@/api/scales'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import ScaleDetailView from '@/library/ScaleDetailView.vue'
import { scaleKindLabels, usageLabels } from '@/library/labels'

/** 量表库（P-16，SCL-07、SCL-08）。 */
const scales = shallowRef<ScaleSummary[] | null>(null)
const loading = ref(true)
const failure = ref('')
/** 抽屉退场动画期间还要显示内容，所以开关和量表分开存。 */
const opened = ref<ScaleSummary | null>(null)
const detailOpen = ref(false)

function openDetail(scale: ScaleSummary) {
  opened.value = scale
  detailOpen.value = true
}

const groupOrder: ScaleKind[] = ['instrument', 'framework', 'scenario']
const groups = computed(() => groupOrder.map((kind) => ({ kind, label: scaleKindLabels[kind], items: (scales.value ?? []).filter((scale) => scale.kind === kind) })))

async function load() {
  loading.value = true
  failure.value = ''
  try {
    scales.value = await listScales()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header>
      <h1>量表库</h1>
      <p class="lead sans">成熟量表逐字录入，并写明出处和授权。框架模板只借用维度，题目由你自己写。</p>
    </header>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !scales" kind="loading" />
    <StatusBlock v-else-if="scales && scales.length === 0" kind="empty" message="量表库还是空的。" />
    <template v-else-if="scales">
      <section v-for="group in groups" :key="group.kind" class="group">
        <h2>{{ group.label }}</h2>
        <p v-if="group.items.length === 0" class="none sans">这一类暂时没有收录。</p>
        <ul v-else class="list section sans">
          <li v-for="scale in group.items" :key="scale.slug">
            <button type="button" class="row" @click="openDetail(scale)">
              <span class="name">{{ scale.name }}</span>
              <span v-if="scale.abbreviation" class="mono abbr">{{ scale.abbreviation }}</span>
              <span class="tags">
                <span v-if="scale.demo" class="tag">演示数据</span>
                <span class="tag" :data-usage="scale.usage">{{ usageLabels[scale.usage] }}</span>
              </span>
            </button>
          </li>
        </ul>
      </section>
    </template>

    <UiDrawer v-model="detailOpen" :label="opened ? `${opened.name} 详情` : '量表详情'">
      <ScaleDetailView v-if="opened" :key="opened.slug" :slug="opened.slug" />
    </UiDrawer>
  </div>
</template>

<style scoped>
.page,
.group {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.page {
  gap: var(--space-6);
}

.group {
  gap: var(--space-3);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

.lead {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.none {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.list {
  padding: 0;
  margin: 0;
  list-style: none;
}

li + li {
  border-top: 1px solid var(--line);
}

.row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
  width: 100%;
  min-height: 52px;
  padding: var(--space-3) var(--space-4);
  border: 0;
  background: transparent;
  font-size: var(--text-sm);
  text-align: left;
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.row:hover {
  background: var(--secondary);
}

/* 悬停底色贴合分区的圆角。 */
li:first-child .row {
  border-top-left-radius: var(--radius);
  border-top-right-radius: var(--radius);
}

li:last-child .row {
  border-bottom-left-radius: var(--radius);
  border-bottom-right-radius: var(--radius);
}

.name {
  min-width: 0;
  font-weight: 500;
  overflow-wrap: anywhere;
}

.abbr {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
  margin-left: auto;
}

.tag {
  padding: 1px var(--space-2);
  border-radius: var(--radius-pill);
  background: var(--secondary);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.tag[data-usage='embed'] {
  background: var(--success-tint);
  color: var(--success);
}

.tag[data-usage='reference_only'] {
  background: var(--warning-tint);
  color: var(--warning);
}

/* 窄屏时名称长短不一，有的标签挤在同一行、有的折到下一行右边，看起来参差。统一放到名称下面，靠左。 */
@media (max-width: 640px) {
  .tags {
    flex-basis: 100%;
    margin-left: 0;
  }
}
</style>
