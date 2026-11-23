<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import type { ApiError } from '@/api/http'
import { createShare, listShares, revokeShare, shareUrl, type ShareLink } from '@/api/shares'
import { formatDateTime } from '@/analysis/format'
import UiDialog from '@/components/ui/UiDialog.vue'

/**
 * 只读分享链接（RPT-05）：生成一个不用登录就能看报告的链接，只显示一次；列出已有的链接，可以撤销。
 * 分享的是统计结果，不含原始答卷和 AI 解读。
 */
const open = defineModel<boolean>({ required: true })
const props = defineProps<{ surveyId: string; excludeFlagged: boolean; responses: number }>()

const links = shallowRef<ShareLink[]>([])
const created = ref('')
const copied = ref(false)
const busy = ref(false)
const failure = ref('')
const confirming = ref<number | null>(null)

async function load() {
  try {
    links.value = await listShares(props.surveyId)
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}

watch(open, (value) => {
  if (!value) return
  created.value = ''
  copied.value = false
  failure.value = ''
  confirming.value = null
  void load()
})

async function create() {
  busy.value = true
  failure.value = ''
  try {
    created.value = shareUrl((await createShare(props.surveyId, props.excludeFlagged)).token)
    copied.value = false
    await load()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}

async function copy() {
  try {
    await navigator.clipboard.writeText(created.value)
    copied.value = true
  } catch {
    copied.value = false
  }
}

async function revoke(id: number) {
  if (confirming.value !== id) {
    confirming.value = id
    return
  }
  try {
    await revokeShare(props.surveyId, id)
    confirming.value = null
    await load()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  }
}
</script>

<template>
  <UiDialog v-model="open" title="分享只读链接">
    <div class="body sans">
      <p>拿到链接的人不用登录就能看这份研究报告：统计结果、计划分析、结论体检和编码频数。不含原始答卷，也不含 AI 解读。</p>
      <p v-if="responses < 10" class="warning">现在只有 {{ responses }} 份答卷。样本很少时，统计结果（尤其是背景题）可能让人认出个别填写者，公开分享前想一想。</p>
      <p class="muted">新链接{{ excludeFlagged ? '排除可疑答卷' : '包含可疑答卷' }}，跟报告页上的选择一致；链接一直显示最新的数据。</p>
      <div v-if="created" class="created">
        <label class="field">
          <span>新链接（只显示这一次）</span>
          <input :value="created" readonly @focus="($event.target as HTMLInputElement).select()" />
        </label>
        <button type="button" class="button button--ghost" @click="copy">{{ copied ? '已复制' : '复制' }}</button>
      </div>
      <p v-if="failure" class="danger" role="alert">{{ failure }}</p>

      <section v-if="links.length" aria-label="已有的分享链接">
        <h3>已有的链接</h3>
        <ul class="links">
          <li v-for="link in links" :key="link.id" :data-revoked="link.revokedAt ? 'true' : undefined">
            <span>创建于 {{ formatDateTime(link.createdAt) }} · {{ link.excludeFlagged ? '排除可疑' : '含可疑' }} · 打开 {{ link.views }} 次<template v-if="link.lastViewedAt">，最近 {{ formatDateTime(link.lastViewedAt) }}</template></span>
            <span v-if="link.revokedAt" class="muted">已撤销</span>
            <button v-else type="button" class="link" @click="revoke(link.id)">{{ confirming === link.id ? '确认撤销' : '撤销' }}</button>
          </li>
        </ul>
      </section>
    </div>
    <template #footer>
      <button type="button" class="button button--ghost" data-autofocus @click="open = false">关闭</button>
      <button type="button" class="button button--ink" :disabled="busy" @click="create">{{ busy ? '生成中' : '生成新链接' }}</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.body {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.body p {
  margin: 0;
}

.muted {
  color: var(--ink-muted);
}

.warning {
  color: var(--warning);
}

.danger {
  color: var(--danger);
}

.created {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-2);
}

.field {
  display: flex;
  flex: 1 1 16rem;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
  font-size: var(--text-label);
  font-weight: 500;
}

.field input {
  min-height: 36px;
  padding: var(--space-1) var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-sunken);
  font-family: var(--font-mono), var(--font-sans);
  font-size: var(--text-xs);
}

h3 {
  margin: 0 0 var(--space-1);
  font-size: var(--text-sm);
}

.links {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  margin: 0;
  padding: 0;
  list-style: none;
}

.links li {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-2);
  padding: var(--space-1) 0;
  border-bottom: 1px solid var(--line);
}

.links li[data-revoked] {
  color: var(--ink-muted);
}

.link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  cursor: pointer;
}
</style>
