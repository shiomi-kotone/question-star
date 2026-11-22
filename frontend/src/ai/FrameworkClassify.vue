<script setup lang="ts">
import { computed, onMounted, ref, shallowRef, watch } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { formatDecimal } from '@/analysis/format'
import { classifySurvey, type ClassifySuggestion } from '@/api/ai'
import type { ApiError } from '@/api/http'
import { getScale, listScales, localText, type ScaleDefinition, type ScaleSummary } from '@/api/scales'
import { allItems } from '@/editor/operations'
import type { Classification, Item } from '@/protocol/survey'
import { useEditorStore } from '@/stores/editor'
import AiMark from './AiMark.vue'
import { classifiableItems, classificationSummary, confirmedFor, frameworkSlug, setFramework } from './classification'
import { useAiStatus } from './useAiStatus'

/** 框架归类（AI-23）：AI 只给建议，手动归类不依赖 AI。 */
const REASON_LIMIT = 300

const props = defineProps<{ surveyId: string }>()
const store = useEditorStore()
const { reason: aiReason, ready: aiReady } = useAiStatus()

const frameworks = shallowRef<ScaleSummary[] | null>(null)
const listLoading = ref(true)
const listFailure = ref('')

const scale = shallowRef<ScaleDefinition | null>(null)
const scaleLoading = ref(false)
const scaleFailure = ref('')

const suggestions = shallowRef<ReadonlyMap<string, ClassifySuggestion>>(new Map())
const suggesting = ref(false)
const suggestFailure = ref('')
let latest = 0

const slug = computed(() => frameworkSlug(store.definition))
const items = computed(() => (store.definition ? classifiableItems(store.definition) : []))
const dimensions = computed(() => scale.value?.dimensions ?? [])
const summary = computed(() => classificationSummary(items.value, slug.value, dimensions.value.map((dimension) => dimension.id)))

function dimensionName(id: string | null | undefined) {
  const found = dimensions.value.find((dimension) => dimension.id === id)
  return found ? localText(found.name) : (id ?? '')
}

function directionLabel(direction: string | null | undefined) {
  return direction === 'reverse' ? '反向' : '正向'
}

function current(item: Item) {
  return confirmedFor(item, slug.value)
}

async function loadList() {
  listLoading.value = true
  listFailure.value = ''
  try {
    frameworks.value = (await listScales()).filter((entry) => entry.kind === 'framework')
  } catch (cause) {
    listFailure.value = (cause as ApiError).message
  } finally {
    listLoading.value = false
  }
}

async function loadScale() {
  const ticket = ++latest
  suggestions.value = new Map()
  suggestFailure.value = ''
  suggesting.value = false
  scaleFailure.value = ''
  scale.value = null
  if (!slug.value) {
    scaleLoading.value = false
    return
  }
  scaleLoading.value = true
  try {
    const detail = await getScale(slug.value)
    if (ticket === latest) scale.value = detail.definition
  } catch (cause) {
    if (ticket === latest) scaleFailure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) scaleLoading.value = false
  }
}

function chooseFramework(value: string) {
  store.mutate((draft) => setFramework(draft, value))
}

function write(itemId: string, classification: Classification | null) {
  store.mutate((draft) => {
    const target = allItems(draft).find((candidate) => candidate.id === itemId)
    if (!target) return
    if (classification) target.classification = classification
    else delete target.classification
  })
}

function chooseDimension(item: Item, dimension: string) {
  if (!dimension) {
    write(item.id, null)
    return
  }
  write(item.id, { framework: slug.value, dimension, direction: current(item)?.direction ?? 'positive', status: 'confirmed' })
}

function chooseDirection(item: Item, direction: 'positive' | 'reverse') {
  const dimension = current(item)?.dimension
  if (dimension) write(item.id, { framework: slug.value, dimension, direction, status: 'confirmed' })
}

function adopt(suggestion: ClassifySuggestion) {
  if (!suggestion.dimension || !suggestion.direction) return
  write(suggestion.itemId, {
    framework: slug.value,
    dimension: suggestion.dimension,
    direction: suggestion.direction,
    status: 'confirmed',
    confidence: suggestion.confidence,
    reason: suggestion.reason.slice(0, REASON_LIMIT),
    model: suggestion.model,
  })
  const next = new Map(suggestions.value)
  next.delete(suggestion.itemId)
  suggestions.value = next
}

async function suggest() {
  const ticket = latest
  suggesting.value = true
  suggestFailure.value = ''
  try {
    // 后端读的是已保存的草稿。
    await store.flush()
    if (store.saveState !== 'saved') {
      suggestFailure.value = store.saveError ?? '内容还没有保存完，请稍后再试'
      return
    }
    const list = await classifySurvey(props.surveyId, slug.value)
    if (ticket === latest) suggestions.value = new Map(list.map((entry) => [entry.itemId, entry]))
  } catch (cause) {
    if (ticket === latest) suggestFailure.value = (cause as ApiError).message
  } finally {
    if (ticket === latest) suggesting.value = false
  }
}

onMounted(() => void loadList())
watch(slug, loadScale, { immediate: true })
</script>

<template>
  <section class="section classify sans" aria-labelledby="classify-title">
    <header>
      <h2 id="classify-title">框架归类</h2>
      <p class="muted">借用一个框架的维度，看每道题落在哪个维度、方向是正向还是反向。量表原题由量表决定，不需要归类。</p>
    </header>

    <StatusBlock v-if="listFailure" kind="error" :message="listFailure" @retry="loadList" />
    <StatusBlock v-else-if="listLoading" kind="loading" />
    <StatusBlock v-else-if="frameworks && frameworks.length === 0" kind="empty" message="量表库里还没有框架模板。" />
    <template v-else-if="frameworks">
      <label class="field">
        <span>框架模板</span>
        <select :value="slug" @change="chooseFramework(($event.target as HTMLSelectElement).value)">
          <option value="">不使用框架</option>
          <option v-for="entry in frameworks" :key="entry.slug" :value="entry.slug">{{ entry.name }}</option>
        </select>
      </label>

      <StatusBlock v-if="!slug" kind="empty" message="选择一个框架模板后，可以给题目归类。" />
      <StatusBlock v-else-if="scaleFailure" kind="error" :message="scaleFailure" @retry="loadScale" />
      <StatusBlock v-else-if="scaleLoading" kind="loading" />
      <template v-else-if="scale">
        <div class="raised summary">
          <div v-for="dimension in dimensions" :key="dimension.id" class="dimension">
            <p class="strong">{{ localText(dimension.name) }}</p>
            <p v-if="dimension.guidance" class="muted">{{ dimension.guidance }}</p>
            <p class="muted">
              <span class="mono">{{ summary.byDimension[dimension.id]?.total ?? 0 }}</span> 题 · 正向
              <span class="mono">{{ summary.byDimension[dimension.id]?.positive ?? 0 }}</span> · 反向
              <span class="mono">{{ summary.byDimension[dimension.id]?.reverse ?? 0 }}</span>
            </p>
          </div>
          <p class="muted total">还有 <span class="mono">{{ summary.unclassified }}</span> 道题没有归类</p>
        </div>

        <StatusBlock v-if="items.length === 0" kind="empty" message="这份问卷还没有需要归类的题目。" />
        <template v-else>
          <div class="ai-bar">
            <button type="button" class="button button--ghost" :disabled="!aiReady || suggesting" @click="suggest">{{ suggesting ? '获取中' : 'AI 建议归类' }}</button>
            <span v-if="!aiReady" class="muted">{{ aiReason }}</span>
            <span v-else-if="suggesting" class="muted" role="status">可能需要一两分钟。</span>
            <span v-if="suggestFailure" class="danger" role="alert">{{ suggestFailure }}</span>
          </div>

          <ul class="rows">
            <li v-for="item in items" :key="item.id" class="raised row">
              <p class="title">{{ item.title || item.code }} <span class="mono muted">{{ item.code }}</span></p>
              <div class="pickers">
                <label class="field">
                  <span>维度</span>
                  <select :value="current(item)?.dimension ?? ''" @change="chooseDimension(item, ($event.target as HTMLSelectElement).value)">
                    <option value="">未归类</option>
                    <option v-for="dimension in dimensions" :key="dimension.id" :value="dimension.id">{{ localText(dimension.name) }}</option>
                  </select>
                </label>
                <label class="field">
                  <span>方向</span>
                  <select :value="current(item)?.direction ?? 'positive'" :disabled="!current(item)" @change="chooseDirection(item, ($event.target as HTMLSelectElement).value as 'positive' | 'reverse')">
                    <option value="positive">正向</option>
                    <option value="reverse">反向</option>
                  </select>
                </label>
              </div>

              <div v-if="suggestions.get(item.id)" class="suggestion">
                <template v-for="suggestion in [suggestions.get(item.id) as ClassifySuggestion]" :key="suggestion.itemId">
                  <p class="line">
                    <AiMark>AI 建议</AiMark>
                    <template v-if="suggestion.status === 'suggested'">
                      <span class="strong">{{ dimensionName(suggestion.dimension) }}</span>
                      <span class="direction" :data-reverse="suggestion.direction === 'reverse'">{{ directionLabel(suggestion.direction) }}</span>
                    </template>
                    <span v-else class="warning">未归类，请手动选择</span>
                    <span class="muted">把握度 <span class="mono">{{ formatDecimal(suggestion.confidence) }}</span></span>
                    <button v-if="suggestion.status === 'suggested'" type="button" class="adopt" @click="adopt(suggestion)">采用</button>
                  </p>
                  <p class="muted">{{ suggestion.reason }}</p>
                </template>
              </div>
            </li>
          </ul>
        </template>
      </template>
    </template>
  </section>
</template>

<style scoped>
.classify,
.rows,
.row,
.field {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.classify {
  gap: var(--space-4);
  padding: var(--space-5);
  font-size: var(--text-sm);
}

h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.strong {
  font-weight: 500;
}

.danger {
  color: var(--danger);
}

.warning {
  color: var(--warning);
  font-weight: 500;
}

.field {
  gap: 4px;
  font-size: var(--text-label);
}

.field > span {
  font-weight: 500;
}

select {
  width: 100%;
  min-height: 36px;
  padding: var(--space-1) var(--space-2);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-sm);
}

select:disabled {
  color: var(--ink-muted);
  cursor: not-allowed;
}

.summary {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 14rem), 1fr));
  gap: var(--space-3) var(--space-5);
  padding: var(--space-4);
}

.total {
  grid-column: 1 / -1;
}

.ai-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
}

.rows {
  gap: var(--space-2);
  padding: 0;
  margin: 0;
  list-style: none;
}

.row {
  gap: var(--space-2);
  padding: var(--space-3) var(--space-4);
}

.title {
  overflow-wrap: anywhere;
}

.pickers {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 12rem), 1fr));
  gap: var(--space-2) var(--space-3);
}

.suggestion {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-top: var(--space-2);
  border-top: 1px solid var(--line);
  overflow-wrap: anywhere;
}

.line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-3);
}

.direction[data-reverse='true'] {
  padding: 0 var(--space-2);
  border-radius: var(--radius-pill);
  background: var(--warning-tint);
  color: var(--warning);
  font-weight: 600;
}

.adopt {
  padding: 0;
  margin-left: auto;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  font-weight: 500;
  cursor: pointer;
}

.adopt:hover {
  text-decoration: underline;
}

@media (max-width: 640px) {
  .classify {
    padding: var(--space-4);
  }
}
</style>
