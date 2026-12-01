<script setup lang="ts">
// 对应功能：FIL-03 分页导航、FIL-04 校验定位
import { itemsByCode, pipeItem } from './pipe'
import { computed, nextTick, ref, watch } from 'vue'
import RippleMark from '@/components/ui/RippleMark.vue'
import { findQuestionType } from '@/questions/registry'
import type { Item, SurveyDefinition } from '@/protocol/survey'
import type { FillRunner } from './runner'

const props = defineProps<{
  definition: SurveyDefinition
  runner: FillRunner
  saveHint?: string
  submitting?: boolean
  submitError?: string
}>()

const emit = defineEmits<{ submit: [] }>()

const body = ref<HTMLElement | null>(null)
const whyOpen = ref<string | null>(null)
/** 翻页方向，决定新一页从哪边进来。 */
const direction = ref<'forward' | 'back'>('forward')

const settings = computed(() => props.definition.settings ?? {})
/** 答案引用（LOG-11）：这一页每道题换好 {变量名} 后的副本。 */
const byCode = computed(() => itemsByCode(props.definition))
const piped = computed(() => new Map((page.value?.items ?? []).map((entry) => [entry.item.id, pipeItem(entry.item, byCode.value, props.runner.answers.value)])))
const shown = (item: Item) => piped.value.get(item.id) ?? item
const page = computed(() => props.runner.page.value)
const pageCount = computed(() => props.runner.pages.value.length)
const isFirst = computed(() => props.runner.index.value === 0)
const progress = computed(() => props.runner.progress.value)
const remainingText = computed(() => {
  if (progress.value.remaining === 0) return '可以提交了'
  const time = progress.value.seconds < 60 ? '不到 1 分钟' : `约 ${Math.ceil(progress.value.seconds / 60)} 分钟`
  return `还剩 ${progress.value.remaining} 题 · ${time}`
})

/** 走到结束页且这是最后一页时才能提交。比如不同意知情同意时，第一页就是最后一页。 */
const canFinish = computed(() => props.runner.isLast.value && props.runner.ending.value !== null)

/**
 * 这一页要作答的只有知情同意时，不显示“下一页”：同意按钮本身就会往下走，
 * 再放一个“下一页”就是第一屏上两个主操作，而且点了会因为还没表态而报错。
 */
const consentOnly = computed(() => {
  const answerable = (page.value?.items ?? []).filter((entry) => findQuestionType(entry.item.type)?.answerable)
  return answerable.length > 0 && answerable.every((entry) => entry.item.type === 'consent')
})

function messageFor(itemId: string) {
  return props.runner.problems.value.find((problem) => problem.itemId === itemId)?.message
}

function numberOf(itemId: string): string {
  let count = 0
  for (const candidate of props.runner.pages.value) {
    for (const entry of candidate.items) {
      if (findQuestionType(entry.item.type)?.answerable) count++
      if (entry.item.id === itemId) return String(count)
    }
  }
  return ''
}

async function focusFirstProblem() {
  await nextTick()
  body.value?.querySelector<HTMLElement>('[data-invalid="true"]')?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

async function goNext() {
  if (!(await props.runner.next()) && props.runner.problems.value.length > 0) void focusFirstProblem()
}

function finish() {
  if (props.runner.validateAll()) {
    emit('submit')
  } else {
    void focusFirstProblem()
  }
}

/** 知情同意按钮本身就是决定，答完直接往下走；不同意时直接进入结束页。 */
async function answer(item: Item, value: unknown) {
  if (!item.code) return
  props.runner.setAnswer(item.code, value)
  if (item.type !== 'consent') return
  await nextTick()
  if (canFinish.value) finish()
  else goNext()
}

/** 服务端拒绝提交后（FIL-04），出错的题已经标好，滚到第一道。 */
watch(() => props.submitError, (message) => {
  if (message && props.runner.problems.value.length > 0) void focusFirstProblem()
})

watch(() => props.runner.index.value, (next, previous) => {
  direction.value = next < previous ? 'back' : 'forward'
  whyOpen.value = null
  window.scrollTo({ top: 0 })
})
</script>

<template>
  <div v-if="page" ref="body" class="form">
    <div v-if="settings.showProgress !== false" class="progress sans">
      <div class="bar" role="progressbar" :aria-valuenow="progress.percent" aria-valuemin="0" aria-valuemax="100" :aria-label="`已完成 ${progress.percent}%`">
        <div class="bar-fill" :style="{ width: `${progress.percent}%` }" />
      </div>
      <p>{{ remainingText }}<template v-if="saveHint"> · {{ saveHint }}</template></p>
    </div>

    <!-- 换页时整页换一个节点，新页做一次短的进场，旧页直接换掉，不等退场，不挡操作。 -->
    <div :key="runner.index.value" class="page" :data-direction="direction">
    <h1 v-if="page.block.title && pageCount > 1" class="block-title">{{ page.block.title }}</h1>

    <div class="questions">
      <section
        v-for="entry in page.items"
        :key="entry.item.id"
        class="question"
        :data-invalid="messageFor(entry.item.id) ? 'true' : undefined"
      >
        <template v-if="findQuestionType(entry.item.type)">
          <h2 v-if="entry.item.type !== 'note'" class="title">
            <span v-if="settings.showQuestionNumber !== false && findQuestionType(entry.item.type)?.answerable" class="number mono">{{ numberOf(entry.item.id) }}</span>
            {{ shown(entry.item).title }}
            <span v-if="entry.required" class="required" aria-label="必答">*</span>
          </h2>
          <p v-if="entry.item.description" class="description sans">{{ shown(entry.item).description }}</p>
          <p v-if="entry.item.whyAsked" class="why sans">
            <button type="button" class="why-toggle" :aria-expanded="whyOpen === entry.item.id" @click="whyOpen = whyOpen === entry.item.id ? null : entry.item.id">为什么问这道题</button>
            <span v-if="whyOpen === entry.item.id">{{ entry.item.whyAsked }}</span>
          </p>
          <component
            :is="findQuestionType(entry.item.type)?.widget"
            :item="shown(entry.item)"
            :model-value="entry.item.code ? runner.answers.value[entry.item.code] : undefined"
            :readonly="!entry.enabled"
            :visible-choices="entry.visibleChoices"
            @update:model-value="(value: unknown) => answer(entry.item, value)"
          />
          <p v-if="messageFor(entry.item.id)" class="problem sans" role="alert">{{ messageFor(entry.item.id) }}</p>
        </template>
        <p v-else class="problem sans">这道题的题型暂不支持显示：{{ entry.item.type }}</p>
      </section>
    </div>
    </div>

    <p v-if="submitError" class="problem sans" role="alert">{{ submitError }}</p>
    <p v-if="runner.assignError.value" class="problem sans" role="alert">{{ runner.assignError.value }}</p>
    <p v-if="submitting" class="submitting sans" role="status"><RippleMark :size="20" />正在提交，请不要关闭页面</p>

    <div class="actions sans">
      <button v-if="settings.allowBack !== false && !isFirst" type="button" class="button button--ghost nav" @click="runner.previous()">上一页</button>
      <button v-if="canFinish" type="button" class="button button--primary nav primary" :disabled="submitting" @click="finish">{{ submitting ? '提交中' : '提交' }}</button>
      <button v-else-if="!consentOnly" type="button" class="button button--ink nav primary" :disabled="runner.assigning.value" @click="goNext">
        {{ runner.assigning.value ? '请稍候' : '下一页' }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

.progress p {
  margin-top: var(--space-2);
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.bar {
  height: 4px;
  overflow: hidden;
  background: var(--secondary);
  border-radius: 2px;
}

.bar-fill {
  height: 100%;
  background: var(--clay);
  border-radius: 2px;
  transition: width var(--dur) var(--ease-out);
}

.page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  animation: page-in var(--dur) var(--ease-out);
}

/* 只在纵向上移动，窄屏不会出现横向滚动。 */
.page[data-direction='back'] {
  animation-name: page-in-back;
}

@keyframes page-in {
  from {
    opacity: 0;
    transform: translateY(var(--space-2));
  }
}

@keyframes page-in-back {
  from {
    opacity: 0;
    transform: translateY(calc(var(--space-2) * -1));
  }
}

.submitting {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.block-title {
  font-size: var(--text-h3);
  line-height: 1.5;
}

.questions {
  display: flex;
  flex-direction: column;
  gap: var(--space-6);
}

.question[data-invalid='true'] {
  padding-left: var(--space-3);
  border-left: 2px solid var(--danger);
}

.title {
  margin-bottom: var(--space-3);
  font-size: 18px;
  line-height: 1.6;
}

.number {
  margin-right: var(--space-2);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.required {
  margin-left: var(--space-1);
  color: var(--danger);
}

.description,
.why {
  margin: calc(var(--space-2) * -1) 0 var(--space-3);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.why-toggle {
  padding: 0;
  margin-right: var(--space-2);
  border: 0;
  background: transparent;
  color: var(--primary-strong);
  text-decoration: underline;
  cursor: pointer;
}

.problem {
  margin-top: var(--space-2);
  font-size: var(--text-label);
  color: var(--danger);
}

.actions {
  display: flex;
  gap: var(--space-3);
  padding-top: var(--space-2);
}

.nav {
  flex: 1;
  height: 48px;
  font-size: var(--text-body);
}

.primary {
  flex: 2;
}
</style>
