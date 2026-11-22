<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { setupAdmin, type PasswordCheck } from '@/api/auth'
import type { ApiError } from '@/api/http'
import AuthShell from '@/auth/AuthShell.vue'
import PasswordField from '@/auth/PasswordField.vue'
import { acceptable } from '@/auth/password'
import { useAuthStore } from '@/stores/auth'

/**
 * 首次使用（ACC-01、ACC-02）：给登录前就在用的本机账号设置用户名和密码，它成为管理员，
 * 之前建的问卷和收到的答卷都归它。只能做一次，做过之后这个页面转去登录。
 */
const router = useRouter()
const auth = useAuthStore()

const username = ref('')
const displayName = ref('')
const password = ref('')
const confirm = ref('')
const strength = ref<PasswordCheck | null>(null)
const busy = ref(false)
const failure = ref('')

const mismatch = computed(() => confirm.value !== '' && confirm.value !== password.value)
const canSubmit = computed(() => username.value.trim() !== '' && confirm.value === password.value && acceptable(strength.value))

async function submit() {
  if (!canSubmit.value || busy.value) return
  busy.value = true
  failure.value = ''
  try {
    auth.signedIn(await setupAdmin({ username: username.value.trim(), displayName: displayName.value.trim() || undefined, password: password.value }))
    await router.replace('/app')
  } catch (cause) {
    const error = cause as ApiError
    if (error.code === 'SETUP_DONE') {
      await router.replace('/login')
      return
    }
    failure.value = error.message
  } finally {
    busy.value = false
  }
}

onMounted(async () => {
  try {
    const status = await auth.loadStatus()
    if (!status.setupRequired) await router.replace('/login')
  } catch {
    // 后端没启动时提交会给出连不上的提示。
  }
})
</script>

<template>
  <AuthShell title="设置管理员账号" lead="第一次使用问渠。这个账号会成为管理员，之前建的问卷和收到的答卷都归它。之后其他人可以自己注册创建者账号。">
    <form class="form sans" novalidate @submit.prevent="submit">
      <div class="field">
        <label for="setup-username">用户名</label>
        <input id="setup-username" v-model="username" type="text" autocomplete="username" autocapitalize="off" spellcheck="false" maxlength="32" />
        <p class="hint">3～32 个字符，只能用英文字母、数字和 _ . -</p>
      </div>
      <div class="field">
        <label for="setup-display">显示名称（选填）</label>
        <input id="setup-display" v-model="displayName" type="text" autocomplete="nickname" maxlength="32" />
      </div>
      <PasswordField v-model="password" label="密码" :username="username" show-strength autocomplete="new-password" @strength="strength = $event" />
      <PasswordField v-model="confirm" label="再输入一次密码" autocomplete="new-password" :invalid="mismatch" />
      <p v-if="mismatch" class="problem" role="alert">两次输入的密码不一样。</p>
      <p v-if="failure" class="problem" role="alert">{{ failure }}</p>
      <button type="submit" class="button button--primary submit" :disabled="!canSubmit || busy">{{ busy ? '请稍候' : '完成设置并进入工作台' }}</button>
    </form>
  </AuthShell>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
}

label {
  font-size: var(--text-label);
  font-weight: 500;
}

input {
  height: 42px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font-size: var(--text-body);
  transition: border-color var(--dur-fast) var(--ease-out);
}

input:focus {
  border-color: var(--ink-muted);
  outline: none;
}

.hint {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.problem {
  font-size: var(--text-label);
  color: var(--danger);
}

.submit {
  height: 44px;
}
</style>
