<script setup lang="ts">
import { onBeforeUnmount, ref, useId, watch } from 'vue'
import { checkPasswordStrength, type PasswordCheck } from '@/api/auth'
import { LEVEL_LABELS, meterSegments } from './password'

/**
 * 带强度提示的密码框（ACC-01）。强度由后端 PasswordPolicy 判断，输入停顿后问一次，前端不另写一套规则。
 * showStrength 为 false 时只是普通密码框（登录、输入原密码）。
 */
const props = withDefaults(defineProps<{ label: string; username?: string; showStrength?: boolean; autocomplete?: string; invalid?: boolean }>(), {
  username: '',
  showStrength: false,
  autocomplete: 'current-password',
  invalid: false,
})
const model = defineModel<string>({ required: true })
const emit = defineEmits<{ strength: [value: PasswordCheck | null] }>()

const id = useId()
const visible = ref(false)
const check = ref<PasswordCheck | null>(null)
let timer: ReturnType<typeof setTimeout> | undefined
let ticket = 0

/** 输入停顿 300 毫秒后再问，避免每个字都发请求。 */
const DELAY = 300

watch([model, () => props.username], () => {
  if (!props.showStrength) return
  clearTimeout(timer)
  const current = ++ticket
  if (!model.value) {
    check.value = null
    emit('strength', null)
    return
  }
  timer = setTimeout(async () => {
    try {
      const result = await checkPasswordStrength(model.value, props.username)
      if (current === ticket) {
        check.value = result
        emit('strength', result)
      }
    } catch {
      // 拿不到提示不影响提交，最终以后端注册时的校验为准。
    }
  }, DELAY)
})

onBeforeUnmount(() => clearTimeout(timer))
</script>

<template>
  <div class="field">
    <label :for="id">{{ label }}</label>
    <div class="input">
      <input
        :id="id"
        v-model="model"
        :type="visible ? 'text' : 'password'"
        :autocomplete="autocomplete"
        :aria-invalid="invalid || undefined"
        :aria-describedby="showStrength ? `${id}-strength` : undefined"
        maxlength="64"
      />
      <button type="button" class="reveal" :aria-pressed="visible" @click="visible = !visible">{{ visible ? '隐藏' : '显示' }}</button>
    </div>
    <div v-if="showStrength" :id="`${id}-strength`" class="strength" aria-live="polite">
      <div class="meter" aria-hidden="true">
        <span v-for="(segment, index) in meterSegments(check)" :key="index" :data-tone="segment" />
      </div>
      <p v-if="check" class="level" :data-level="check.level">
        强度：{{ LEVEL_LABELS[check.level] }}<template v-if="check.problems.length">。{{ check.problems.join('；') }}</template>
      </p>
      <p v-else class="level hint">至少 8 个字符；混用字母、数字和符号，或者用 12 个字符以上的短语。</p>
    </div>
  </div>
</template>

<style scoped>
.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

label {
  font-size: var(--text-label);
  font-weight: 500;
}

.input {
  display: flex;
  align-items: stretch;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  transition: border-color var(--dur-fast) var(--ease-out);
}

.input:focus-within {
  border-color: var(--ink-muted);
}

input[aria-invalid='true'] {
  color: var(--danger);
}

.input:has(input[aria-invalid='true']) {
  border-color: var(--danger);
}

input {
  flex: 1;
  min-width: 0;
  height: 42px;
  padding: 0 var(--space-3);
  border: 0;
  background: transparent;
  color: var(--ink);
  font-size: var(--text-body);
}

input:focus {
  outline: none;
}

.reveal {
  padding: 0 var(--space-3);
  border: 0;
  background: transparent;
  color: var(--ink-muted);
  font-size: var(--text-label);
  cursor: pointer;
}

.reveal:hover {
  color: var(--ink);
}

.strength {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

.meter {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
}

.meter span {
  height: 4px;
  border-radius: var(--radius-pill);
  background: var(--line);
  transition: background-color var(--dur) var(--ease-out);
}

.meter span[data-tone='danger'] {
  background: var(--danger);
}

.meter span[data-tone='warning'] {
  background: var(--warning);
}

.meter span[data-tone='success'] {
  background: var(--success);
}

.level {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.level[data-level='weak'] {
  color: var(--danger);
}
</style>
