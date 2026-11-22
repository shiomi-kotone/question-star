<script setup lang="ts">
import { computed, inject, ref } from 'vue'
import AiMark from '@/ai/AiMark.vue'
import RippleMark from '@/components/ui/RippleMark.vue'
import {
  applyReply,
  finished,
  interviewContextKey,
  interviewStage,
  MAX_REPLY,
  MAX_TEXT,
  maxFollowUps,
  parseInterview,
  requestBody,
  shouldAskAgain,
  withReply,
  withText,
  type InterviewValue,
} from '@/fill/interview'
import type { Item } from '@/protocol/survey'
import TextBox from './TextBox.vue'
import './widgets.css'

/**
 * AI 访谈题（AI-11）。先写回答，点“发送”后由服务端判断要不要追问，最多 maxFollowUps 轮，每轮都能跳过。
 * 已经发出的内容只能看不能改，否则和追问对不上，提交时会被拒（AI-13）。
 * 没有上下文（编辑画布）、只读、AI 不可用或接口失败时就是普通多行文本框，不提示错误（fallback: plain_text）。
 */
const props = defineProps<{ item: Item; modelValue?: unknown; readonly?: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [value: unknown] }>()

const context = inject(interviewContextKey, null)
const asking = ref(false)
/** 接口失败过：还没有追问时退回普通文本框。 */
const failed = ref(false)
const reply = ref('')

const max = computed(() => maxFollowUps(props.item))
const value = computed(() => parseInterview(props.modelValue))
const interactive = computed(() => context !== null && !props.readonly && context.enabled() && max.value > 0)
/** 已经有追问时不能退回可编辑的文本框，改了正文会和追问对不上。 */
const plain = computed(() => !interactive.value || (failed.value && value.value.turns.length === 0))
const stage = computed(() => interviewStage(value.value, max.value, asking.value))
const canSend = computed(() => value.value.text.trim() !== '' && !asking.value)

function update(next: InterviewValue) {
  emit('update:modelValue', next)
}

function onText(text: string) {
  update(withText(value.value, text))
}

async function ask(current: InterviewValue) {
  if (!context) return
  asking.value = true
  try {
    update(applyReply(current, await context.ask(requestBody(props.item.id, current))))
  } catch {
    // 接口失败不提示错误：还没有追问时退回普通文本框，已经有追问时就此结束。
    if (current.turns.length === 0) failed.value = true
    else update(finished(current))
  } finally {
    asking.value = false
  }
}

function send() {
  if (!canSend.value) return
  void ask(value.value)
}

function answer() {
  if (asking.value) return
  const next = withReply(value.value, reply.value.trim())
  reply.value = ''
  if (shouldAskAgain(next, max.value)) {
    update(next)
    void ask(next)
  } else {
    update(finished(next))
  }
}

function skip() {
  if (asking.value) return
  reply.value = ''
  update(finished(withReply(value.value, '')))
}

function onKeydown(event: KeyboardEvent, action: () => void) {
  if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) {
    event.preventDefault()
    action()
  }
}
</script>

<template>
  <TextBox
    v-if="plain"
    class="q-input"
    :model-value="value.text"
    multiline
    :rows="4"
    :maxlength="MAX_TEXT"
    :aria-label="item.title"
    :disabled="readonly"
    @update:model-value="onText"
  />

  <div v-else class="iv">
    <template v-if="stage === 'compose'">
      <TextBox
        class="q-input"
        :model-value="value.text"
        multiline
        :rows="4"
        :maxlength="MAX_TEXT"
        :aria-label="item.title"
        @update:model-value="onText"
        @keydown="onKeydown($event, send)"
      />
      <div class="iv-actions sans">
        <button type="button" class="button button--ink iv-button" :disabled="!canSend" @click="send">发送</button>
      </div>
    </template>

    <template v-else>
      <ol class="iv-log" aria-label="你的回答和追问">
        <li class="iv-said">{{ value.text }}</li>
        <template v-for="(turn, index) in value.turns" :key="index">
          <li class="iv-question">
            <AiMark>AI 追问</AiMark>
            <span>{{ turn.question }}</span>
          </li>
          <li v-if="!(stage === 'reply' && index === value.turns.length - 1)" class="iv-said":data-skipped="turn.answer === '' ? 'true' : undefined">
            {{ turn.answer === '' ? '（跳过）' : turn.answer }}
          </li>
        </template>
      </ol>

      <p v-if="stage === 'waiting'" class="iv-status sans" role="status"><RippleMark :size="16" />正在想要不要追问</p>

      <template v-else-if="stage === 'reply'">
        <TextBox
          v-model="reply"
          class="q-input"
          multiline
          :rows="3"
          :maxlength="MAX_REPLY"
          :aria-label="`回复追问：${value.turns.at(-1)?.question ?? ''}`"
          @keydown="onKeydown($event, answer)"
        />
        <div class="iv-actions sans">
          <button type="button" class="button button--ghost iv-button" @click="skip">跳过</button>
          <button type="button" class="button button--ink iv-button" :disabled="reply.trim() === ''" @click="answer">回复</button>
        </div>
      </template>

      <p v-else-if="stage === 'finished'" class="iv-status sans" role="status">谢谢，可以继续下一题</p>
    </template>
  </div>
</template>

<style scoped>
/* 填写端克制：对话只用缩进和细线区分，不加底色层次和阴影。 */
.iv {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-width: 0;
}

.iv-log {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}

.iv-said {
  padding-left: var(--space-3);
  border-left: 2px solid var(--line);
  font-family: var(--font-serif);
  font-size: var(--text-body);
  line-height: 1.7;
  color: var(--ink);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.iv-said[data-skipped='true'] {
  color: var(--ink-muted);
}

.iv-question {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  font-size: var(--text-body);
  line-height: 1.7;
  color: var(--ink);
  overflow-wrap: anywhere;
}

.iv-actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
}

.iv-button {
  min-width: 5.5rem;
  min-height: 44px;
}

.iv-status {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  font-size: var(--text-label);
  color: var(--ink-muted);
}
</style>
