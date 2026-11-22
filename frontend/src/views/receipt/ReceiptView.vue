<script setup lang="ts">
/**
 * 回执查询（FIL-14、FIL-15），页面 P-56。不需要登录：凭回执码确认答卷已收到、换设备续答、在期限内撤回。
 * 回执码只放在请求体里，不写进地址栏。
 */
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { lookupReceipt, resumeByReceipt, withdrawReceipt, type ReceiptLookup } from '@/api/fill'
import type { ApiError } from '@/api/http'
import RippleMark from '@/components/ui/RippleMark.vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import EchoReport from '@/fill/EchoReport.vue'
import ResultReport from '@/fill/ResultReport.vue'
import { formatMoment, saveReceipt, STATUS_LABEL, tidyReceipt } from '@/fill/receipt'

const router = useRouter()

const input = ref('')
/** 查询成功时用的规范写法，之后的续答和撤回都用它。 */
const code = ref('')
const result = ref<ReceiptLookup | null>(null)
const busy = ref(false)
const error = ref('')
/** 问卷被研究者彻底删除（MGT-16）时后端返回 410，这不是出错，是明确的答复。 */
const purged = ref('')
const confirmOpen = ref(false)
const withdrawError = ref('')
const justWithdrawn = ref(false)

const hint = computed(() => (input.value.trim() && !tidyReceipt(input.value) ? '回执码由三个词和两位数字组成，例如 清泉-远山-明月-37' : ''))

const detail = computed(() => {
  const found = result.value
  if (!found) return ''
  switch (found.status) {
    case 'in_progress':
      return found.canResume ? '这份答卷还没有提交，可以在这台设备上接着填。' : '问卷现在暂停或已结束收集，暂时不能继续填写。'
    case 'received':
      if (found.canWithdraw) return `如果改变主意，可以在 ${formatMoment(found.withdrawDeadline)} 之前撤回。`
      return found.withdrawDeadline ? `撤回期限已过（截止 ${formatMoment(found.withdrawDeadline)}）。` : '这份问卷不允许撤回答卷。'
    case 'withdrawn':
      return justWithdrawn.value ? '已撤回，答案已经删除。研究者只能看到有一份答卷已撤回。' : '这份答卷已经撤回，答案已经删除。'
    default:
      return '这次作答没有完成，没有留下答案。'
  }
})

async function lookup() {
  const tidy = tidyReceipt(input.value)
  if (!tidy || busy.value) return
  busy.value = true
  error.value = ''
  purged.value = ''
  result.value = null
  justWithdrawn.value = false
  try {
    result.value = await lookupReceipt(tidy)
    code.value = tidy
  } catch (cause) {
    const apiError = cause as ApiError
    if (apiError.code === 'RECEIPT_PURGED') purged.value = apiError.message
    else error.value = apiError.message
  } finally {
    busy.value = false
  }
}

async function resume() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const { formCode, sessionId } = await resumeByReceipt(code.value)
    // FillView 用 wenqu.fill.<投放短码> 找回会话。
    try {
      localStorage.setItem(`wenqu.fill.${formCode}`, sessionId)
    } catch {
      // 存储不可用时 FillView 会开一份新的答卷，这里只能提示。
      error.value = '这台设备不能保存会话，请换个浏览器或关闭无痕模式后再试。'
      return
    }
    saveReceipt(formCode, code.value)
    await router.push(`/f/${formCode}`)
  } catch (cause) {
    error.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}

async function withdraw() {
  busy.value = true
  withdrawError.value = ''
  try {
    result.value = await withdrawReceipt(code.value)
    justWithdrawn.value = true
    confirmOpen.value = false
  } catch (cause) {
    withdrawError.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}

function askWithdraw() {
  withdrawError.value = ''
  confirmOpen.value = true
}
</script>

<template>
  <main class="receipt-page sans">
    <div class="sheet">
      <h1>回执查询</h1>
      <p class="lead">输入提交或换设备时拿到的回执码，可以确认答卷是否收到、接着填写，或在期限内撤回。</p>

      <form class="lookup" @submit.prevent="lookup">
        <label for="receipt-input" class="label">回执码</label>
        <div class="row">
          <input
            id="receipt-input"
            v-model="input"
            class="code-input mono"
            autocomplete="off"
            autocapitalize="off"
            spellcheck="false"
            placeholder="清泉-远山-明月-37"
            :aria-invalid="hint ? 'true' : undefined"
            aria-describedby="receipt-hint"
          />
          <button type="submit" class="button button--ink" :disabled="busy || !tidyReceipt(input)">查询</button>
        </div>
        <p id="receipt-hint" class="hint">{{ hint || '分隔符可以省略，也可以用空格。' }}</p>
      </form>

      <p v-if="busy && !result" class="status" role="status"><RippleMark :size="24" />正在查询</p>
      <p v-else-if="error && !result" class="status status--error" role="alert">{{ error }}</p>
      <section v-else-if="purged" class="result" aria-live="polite">
        <div class="raised card">
          <h2>答卷已经不在了</h2>
          <p class="detail">{{ purged }}</p>
        </div>
      </section>

      <section v-if="result" class="result" aria-live="polite">
        <div class="raised card">
          <div class="card-head">
            <h2>{{ result.surveyTitle }}</h2>
            <span class="tag" :data-status="result.status">{{ STATUS_LABEL[result.status] }}</span>
          </div>
          <dl v-if="result.submittedAt" class="facts">
            <dt>提交时间</dt>
            <dd>{{ formatMoment(result.submittedAt) }}</dd>
          </dl>
          <p class="detail">{{ detail }}</p>
          <p v-if="error" class="status--error" role="alert">{{ error }}</p>
          <ResultReport v-if="result.result" :result="result.result" />
          <EchoReport v-if="result.echo" :echo="result.echo" />
          <div v-if="result.canResume || result.canWithdraw" class="actions">
            <button v-if="result.canResume" type="button" class="button button--primary" :disabled="busy" @click="resume">继续填写</button>
            <button v-if="result.canWithdraw" type="button" class="button button--ghost danger" :disabled="busy" @click="askWithdraw">撤回答卷</button>
          </div>
        </div>
      </section>
    </div>

    <UiDialog v-model="confirmOpen" title="撤回这份答卷？" width="26rem">
      <p>撤回后答案会被删除，无法恢复。研究者只能看到有一份答卷已撤回。</p>
      <p v-if="withdrawError" class="status--error" role="alert">{{ withdrawError }}</p>
      <template #footer>
        <button type="button" class="button button--ghost" data-autofocus @click="confirmOpen = false">取消</button>
        <button type="button" class="button danger-solid" :disabled="busy" @click="withdraw">确认撤回</button>
      </template>
    </UiDialog>
  </main>
</template>

<style scoped>
.receipt-page {
  display: flex;
  justify-content: center;
  min-height: 100vh;
  padding: var(--space-6) var(--space-4);
  background: var(--bg);
}

.sheet {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  width: 100%;
  max-width: 34rem;
  padding-top: var(--space-6);
}

h1 {
  font-family: var(--font-serif);
  font-size: var(--text-h2);
  line-height: 1.3;
}

.lead {
  color: var(--ink-muted);
}

.lookup {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
}

.label {
  font-size: var(--text-sm);
  font-weight: 600;
}

.row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.code-input {
  flex: 1 1 14rem;
  min-width: 0;
  height: 40px;
  padding: 0 var(--space-3);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-body);
  transition: border-color var(--dur-fast) var(--ease-out);
}

.code-input:hover {
  border-color: var(--ink-muted);
}

.code-input[aria-invalid='true'] {
  border-color: var(--warning);
}

.hint {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.status {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  color: var(--ink-muted);
}

.status--error {
  color: var(--danger);
}

/* 只有一张结果卡片，不再套分区，填写者看的页面保持简单。 */
.result {
  display: flex;
  flex-direction: column;
}

.card {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-5);
}

.card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-2);
}

h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
  overflow-wrap: anywhere;
}

/* 状态标签：胶囊形，淡色底配语义文字色，前面带圆点。 */
.tag {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 6px;
  padding: 2px 10px;
  border-radius: var(--radius-pill);
  background: var(--secondary);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.tag::before {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  content: '';
}

.tag[data-status='received'] {
  background: var(--success-tint);
  color: var(--success);
}

.tag[data-status='in_progress'] {
  background: var(--info-tint);
  color: var(--info);
}

.facts {
  display: flex;
  gap: var(--space-3);
  margin: 0;
  font-size: var(--text-sm);
}

.facts dt {
  color: var(--ink-muted);
}

.facts dd {
  margin: 0;
}

.detail {
  font-size: var(--text-sm);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

.danger {
  color: var(--danger);
}

.danger:hover:not(:disabled) {
  color: var(--danger);
  border-color: var(--danger);
}

.danger-solid {
  background: var(--danger);
  color: var(--on-primary);
}

.danger-solid:hover:not(:disabled) {
  box-shadow: var(--elev-2);
}
</style>
