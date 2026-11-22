<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { login, register, type PasswordCheck } from '@/api/auth'
import type { ApiError } from '@/api/http'
import AuthShell from '@/auth/AuthShell.vue'
import PasswordField from '@/auth/PasswordField.vue'
import { safeNext } from '@/auth/guard'
import { acceptable } from '@/auth/password'
import { useAuthStore } from '@/stores/auth'

/** 登录和注册（ACC-01）。注册的都是创建者；系统还没初始化时转去初始化页。 */
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const mode = ref<'login' | 'register'>('login')
const username = ref('')
const displayName = ref('')
const password = ref('')
const confirm = ref('')
const strength = ref<PasswordCheck | null>(null)
const busy = ref(false)
const failure = ref('')

const registrationOpen = computed(() => auth.status?.registrationOpen !== false)
const mismatch = computed(() => mode.value === 'register' && confirm.value !== '' && confirm.value !== password.value)
const canSubmit = computed(() => {
  if (!username.value.trim() || !password.value) return false
  if (mode.value === 'login') return true
  return confirm.value === password.value && acceptable(strength.value)
})

function switchTo(next: 'login' | 'register') {
  mode.value = next
  failure.value = ''
  confirm.value = ''
}

async function submit() {
  if (!canSubmit.value || busy.value) return
  busy.value = true
  failure.value = ''
  try {
    const account =
      mode.value === 'login'
        ? await login(username.value.trim(), password.value)
        : await register({ username: username.value.trim(), displayName: displayName.value.trim() || undefined, password: password.value })
    auth.signedIn(account)
    await router.replace(safeNext(route.query.next))
  } catch (cause) {
    const error = cause as ApiError
    if (error.code === 'SETUP_REQUIRED') {
      await router.replace('/setup')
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
    if (status.setupRequired) await router.replace('/setup')
  } catch {
    // 后端没启动时提交会给出连不上的提示。
  }
})
</script>

<template>
  <AuthShell :title="mode === 'login' ? '登录问渠' : '注册账号'" :lead="mode === 'login' ? '登录后管理你的问卷和数据。填写问卷不需要账号。' : '注册后可以创建问卷。每个人只能看到自己的问卷和答卷。'">
    <div v-if="registrationOpen" class="tabs sans" role="tablist" aria-label="登录或注册">
      <button type="button" role="tab" :aria-selected="mode === 'login'" @click="switchTo('login')">登录</button>
      <button type="button" role="tab" :aria-selected="mode === 'register'" @click="switchTo('register')">注册</button>
    </div>

    <form class="form sans" novalidate @submit.prevent="submit">
      <div class="field">
        <label for="auth-username">用户名</label>
        <input
          id="auth-username"
          v-model="username"
          type="text"
          autocomplete="username"
          autocapitalize="off"
          spellcheck="false"
          maxlength="32"
        />
        <p v-if="mode === 'register'" class="hint">3～32 个字符，只能用英文字母、数字和 _ . -</p>
      </div>
      <div v-if="mode === 'register'" class="field">
        <label for="auth-display">显示名称（选填）</label>
        <input id="auth-display" v-model="displayName" type="text" autocomplete="nickname" maxlength="32" />
      </div>
      <PasswordField
        v-model="password"
        label="密码"
        :username="username"
        :show-strength="mode === 'register'"
        :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
        @strength="strength = $event"
      />
      <PasswordField v-if="mode === 'register'" v-model="confirm" label="再输入一次密码" autocomplete="new-password" :invalid="mismatch" />
      <p v-if="mismatch" class="problem" role="alert">两次输入的密码不一样。</p>
      <p v-if="failure" class="problem" role="alert">{{ failure }}</p>
      <button type="submit" class="button button--primary submit" :disabled="!canSubmit || busy">
        {{ busy ? '请稍候' : mode === 'login' ? '登录' : '注册并登录' }}
      </button>
    </form>

    <template #foot>
      <RouterLink to="/receipt" class="link">有回执码？查看或撤回答卷</RouterLink>
    </template>
  </AuthShell>
</template>

<style scoped>
.tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  padding: 3px;
  border-radius: var(--radius);
  background: var(--surface-sunken);
}

.tabs button {
  height: 34px;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink-muted);
  font-size: var(--text-label);
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.tabs button[aria-selected='true'] {
  background: var(--surface-raised);
  color: var(--ink);
  box-shadow: var(--elev-1);
}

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

.link {
  color: var(--ink-muted);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.link:hover {
  color: var(--ink);
}
</style>
