<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import { useRouter } from 'vue-router'
import StatusBlock from '@/analysis/StatusBlock.vue'
import type { ApiError } from '@/api/http'
import { createSurvey } from '@/api/surveys'
import { deleteTemplate, getTemplate, listTemplates, updateTemplate, type TemplateCard, type TemplateDetail } from '@/api/templates'
import UiDialog from '@/components/ui/UiDialog.vue'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { factLine, groupBySource, SOURCE_LABELS } from '@/templates/facts'

/** 模板中心（MGT-13，页面 P-15）：内置、我的、别人共享的模板。卡片上的题数、用时、量表、研究设计都由编译器算出。 */
const router = useRouter()

const cards = shallowRef<TemplateCard[] | null>(null)
const loading = ref(true)
const failure = ref('')
const groups = computed(() => groupBySource(cards.value ?? []))

async function load() {
  loading.value = true
  failure.value = ''
  try {
    cards.value = await listTemplates()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

/** 预览抽屉：题组和题目的大纲，量表原题标“原题锁定”。 */
const previewOpen = ref(false)
const detail = shallowRef<TemplateDetail | null>(null)
const detailError = ref('')

async function openPreview(card: TemplateCard) {
  detail.value = null
  detailError.value = ''
  previewOpen.value = true
  try {
    detail.value = await getTemplate(card.key)
  } catch (cause) {
    detailError.value = (cause as ApiError).message
  }
}

/** 用模板新建：只问标题，类型跟模板走。 */
const useOpen = ref(false)
const useTarget = shallowRef<TemplateCard | null>(null)
const title = ref('')
const useBusy = ref(false)
const useError = ref('')

function askUse(card: TemplateCard) {
  useTarget.value = card
  title.value = card.name
  useError.value = ''
  useOpen.value = true
}

async function confirmUse() {
  const card = useTarget.value
  const name = title.value.trim()
  if (!card) return
  if (!name) {
    useError.value = '请填写问卷标题'
    return
  }
  useBusy.value = true
  useError.value = ''
  try {
    const created = await createSurvey({ title: name, kind: card.kind, template: card.key })
    useOpen.value = false
    previewOpen.value = false
    void router.push({ name: 'survey-edit', params: { surveyId: created.id } })
  } catch (cause) {
    useError.value = (cause as ApiError).message
  } finally {
    useBusy.value = false
  }
}

/** 我的模板：共享开关和删除。 */
const busyKey = ref('')
const actionError = ref('')

async function toggleShared(card: TemplateCard) {
  busyKey.value = card.key
  actionError.value = ''
  try {
    const updated = await updateTemplate(card.key, { shared: !card.shared })
    cards.value = (cards.value ?? []).map((entry) => (entry.key === card.key ? updated : entry))
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyKey.value = ''
  }
}

const deleteOpen = ref(false)
const deleteTarget = shallowRef<TemplateCard | null>(null)

function askDelete(card: TemplateCard) {
  deleteTarget.value = card
  actionError.value = ''
  deleteOpen.value = true
}

async function confirmDelete() {
  const card = deleteTarget.value
  if (!card) return
  busyKey.value = card.key
  try {
    await deleteTemplate(card.key)
    cards.value = (cards.value ?? []).filter((entry) => entry.key !== card.key)
    deleteOpen.value = false
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyKey.value = ''
  }
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header>
      <h1>模板</h1>
      <p class="lead sans">从模板开始，题目、逻辑和研究设计都带着。卡片上的题数、用时、量表和研究设计由编译器算出；量表原题照样锁定。想把自己的问卷存成模板，到问卷概览页点“存为模板”。</p>
    </header>

    <p v-if="actionError" class="error sans" role="alert">{{ actionError }}</p>
    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading && !cards" kind="loading" />
    <template v-else>
      <section v-for="group in groups" :key="group.source" class="group" :aria-labelledby="`group-${group.source}`">
        <h2 :id="`group-${group.source}`">{{ group.title }}</h2>
        <div class="grid">
          <article v-for="card in group.cards" :key="card.key" class="raised liftable card sans">
            <button type="button" class="card-main" @click="openPreview(card)">
              <span class="kind">{{ card.kindLabel }}<template v-if="card.source === 'shared' && card.owner"> · {{ card.owner }} 共享</template></span>
              <span class="name">{{ card.name }}</span>
              <span v-if="card.description" class="description">{{ card.description }}</span>
              <span class="facts mono">{{ factLine(card.facts) }}</span>
              <span v-if="card.facts.features.length || card.facts.scales.length" class="tags">
                <span v-for="scale in card.facts.scales" :key="scale" class="tag tag--scale">{{ scale }}</span>
                <span v-for="feature in card.facts.features" :key="feature" class="tag">{{ feature }}</span>
              </span>
            </button>
            <div class="actions">
              <button type="button" class="button button--ink" @click="askUse(card)">用这个模板</button>
              <template v-if="card.source === 'mine'">
                <button type="button" class="act" :disabled="busyKey === card.key" @click="toggleShared(card)">{{ card.shared ? '取消共享' : '共享给所有人' }}</button>
                <button type="button" class="act act--danger" :disabled="busyKey === card.key" @click="askDelete(card)">删除</button>
              </template>
            </div>
          </article>
        </div>
      </section>
      <p v-if="!groups.some((group) => group.source === 'mine')" class="none sans">你还没有存过模板。到问卷概览页点“存为模板”，就会出现在这里。</p>
    </template>

    <UiDrawer v-model="previewOpen" :title="detail?.card.name ?? '模板'">
      <StatusBlock v-if="detailError" kind="error" :message="detailError" />
      <StatusBlock v-else-if="!detail" kind="loading" />
      <div v-else class="preview sans">
        <p v-if="detail.card.description" class="muted">{{ detail.card.description }}</p>
        <p class="mono facts">{{ SOURCE_LABELS[detail.card.source] }} · {{ detail.card.kindLabel }} · {{ factLine(detail.card.facts) }}</p>
        <section v-for="(block, index) in detail.outline" :key="index" class="outline-block">
          <h3>{{ block.title || `第 ${index + 1} 页` }}</h3>
          <ol>
            <li v-for="(item, position) in block.items" :key="position">
              <span>{{ item.title || '（没有题干）' }}</span>
              <span v-if="item.locked" class="tag tag--scale">原题锁定</span>
            </li>
          </ol>
        </section>
        <button type="button" class="button button--ink" @click="askUse(detail.card)">用这个模板新建问卷</button>
      </div>
    </UiDrawer>

    <UiDialog v-model="useOpen" title="用模板新建问卷" :close-on-scrim="false">
      <form id="use-template" class="form" @submit.prevent="confirmUse">
        <p class="muted">模板：{{ useTarget?.name }}（{{ useTarget?.kindLabel }}）</p>
        <label class="field">
          <span>问卷标题</span>
          <input v-model="title" type="text" maxlength="200" required data-autofocus />
        </label>
        <p v-if="useError" class="error" role="alert">{{ useError }}</p>
      </form>
      <template #footer>
        <button type="button" class="button button--ghost" @click="useOpen = false">取消</button>
        <button type="submit" form="use-template" class="button button--ink" :disabled="useBusy">{{ useBusy ? '创建中' : '创建并编辑' }}</button>
      </template>
    </UiDialog>

    <UiDialog v-model="deleteOpen" title="删除模板" :close-on-scrim="false">
      <p>删除模板“{{ deleteTarget?.name }}”？已经用它建好的问卷不受影响。</p>
      <template #footer>
        <button type="button" class="button button--ghost" data-autofocus @click="deleteOpen = false">取消</button>
        <button type="button" class="button button--ink" :disabled="busyKey === deleteTarget?.key" @click="confirmDelete">删除</button>
      </template>
    </UiDialog>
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
}

h2 {
  font-family: var(--font-sans);
  font-size: var(--text-body);
  font-weight: 600;
}

.lead,
.muted,
.none {
  color: var(--ink-muted);
}

.lead {
  max-width: 48rem;
  margin-top: var(--space-2);
}

.none {
  font-size: var(--text-sm);
}

.error {
  color: var(--danger);
  font-size: var(--text-label);
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 18rem), 1fr));
  gap: var(--space-4);
}

.card {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.card-main {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-4) var(--space-3);
  border: 0;
  background: none;
  color: inherit;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.kind {
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.name {
  font-size: var(--text-body);
  font-weight: 600;
  overflow-wrap: anywhere;
}

.description {
  color: var(--ink-muted);
  font-size: var(--text-sm);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.facts {
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.tags {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}

.tag {
  padding: 0 var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius-pill);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  white-space: nowrap;
}

.tag--scale {
  border-color: var(--primary);
  color: var(--primary);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-2) var(--space-3);
  padding: var(--space-3) var(--space-4);
  border-top: 1px solid var(--line-soft);
}

.act {
  padding: 0;
  border: 0;
  background: none;
  color: var(--primary);
  font: inherit;
  font-size: var(--text-label);
  cursor: pointer;
}

.act--danger {
  color: var(--danger);
}

.act:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.preview {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.outline-block h3 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
  font-weight: 600;
}

.outline-block ol {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: var(--space-2) 0 0;
  padding-left: 1.4em;
  font-size: var(--text-sm);
}

.outline-block li span:first-child {
  overflow-wrap: anywhere;
}

.outline-block .tag {
  margin-left: var(--space-2);
}

.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-weight: 500;
}
</style>
