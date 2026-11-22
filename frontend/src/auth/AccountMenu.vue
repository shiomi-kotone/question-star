<script setup lang="ts">
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { useRouter } from 'vue-router'
import { changePassword, type PasswordCheck } from '@/api/auth'
import type { ApiError } from '@/api/http'
import UiDialog from '@/components/ui/UiDialog.vue'
import { useAuthStore } from '@/stores/auth'
import { ROLE_LABELS } from './guard'
import PasswordField from './PasswordField.vue'
import { acceptable } from './password'

/**
 * 顶栏右侧的账号菜单（ACC-01、ACC-02、ACC-04）：显示名称和角色，修改密码，管理员的用户管理入口，退出登录。
 * compact 时只显示名字的第一个字，给问卷页顶栏省地方。
 */
withDefaults(defineProps<{ compact?: boolean }>(), { compact: false })

const auth = useAuthStore()
const router = useRouter()
const menuId = useId()
const open = ref(false)
const root = ref<HTMLElement | null>(null)

const account = computed(() => auth.account)
const initial = computed(() => Array.from(account.value?.displayName ?? '?')[0] ?? '?')

function onDocumentPointer(event: PointerEvent) {
  if (root.value && !root.value.contains(event.target as Node)) open.value = false
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') open.value = false
}

watch(open, (value) => {
  if (value) {
    document.addEventListener('pointerdown', onDocumentPointer)
    document.addEventListener('keydown', onKeydown)
  } else {
    document.removeEventListener('pointerdown', onDocumentPointer)
    document.removeEventListener('keydown', onKeydown)
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onDocumentPointer)
  document.removeEventListener('keydown', onKeydown)
})

async function signOut() {
  open.value = false
  await auth.signOut()
  await router.replace('/login')
}

// ---------- 修改密码 ----------

const passwordOpen = ref(false)
const oldPassword = ref('')
const newPassword = ref('')
const confirm = ref('')
const strength = ref<PasswordCheck | null>(null)
const saving = ref(false)
const passwordError = ref('')
const saved = ref(false)

const mismatch = computed(() => confirm.value !== '' && confirm.value !== newPassword.value)
const canSave = computed(() => oldPassword.value !== '' && confirm.value === newPassword.value && acceptable(strength.value))

function openPassword() {
  open.value = false
  oldPassword.value = ''
  newPassword.value = ''
  confirm.value = ''
  passwordError.value = ''
  saved.value = false
  passwordOpen.value = true
}

async function savePassword() {
  if (!canSave.value || saving.value) return
  saving.value = true
  passwordError.value = ''
  try {
    await changePassword(oldPassword.value, newPassword.value)
    saved.value = true
  } catch (cause) {
    passwordError.value = (cause as ApiError).message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <div v-if="account" ref="root" class="account sans">
    <button type="button" class="trigger" :aria-expanded="open" :aria-controls="menuId" :aria-label="`账号：${account.displayName}`" @click="open = !open">
      <span class="avatar" aria-hidden="true">{{ initial }}</span>
      <span v-if="!compact" class="name">{{ account.displayName }}</span>
    </button>
    <div v-if="open" :id="menuId" class="menu">
      <div class="who">
        <p class="display">{{ account.displayName }}</p>
        <p class="meta"><span class="mono">{{ account.username }}</span> · {{ ROLE_LABELS[account.role] }}</p>
      </div>
      <button type="button" class="item" @click="openPassword">修改密码</button>
      <RouterLink v-if="auth.isAdmin" class="item" to="/app/admin/users" @click="open = false">用户管理</RouterLink>
      <button type="button" class="item" @click="signOut">退出登录</button>
    </div>

    <UiDialog v-model="passwordOpen" title="修改密码">
      <p v-if="saved" class="done">密码已修改。在其他设备上的登录已经退出，这台设备保持登录。</p>
      <form v-else id="password-form" class="form" novalidate @submit.prevent="savePassword">
        <PasswordField v-model="oldPassword" label="原密码" autocomplete="current-password" />
        <PasswordField v-model="newPassword" label="新密码" :username="account.username" show-strength autocomplete="new-password" @strength="strength = $event" />
        <PasswordField v-model="confirm" label="再输入一次新密码" autocomplete="new-password" :invalid="mismatch" />
        <p v-if="mismatch" class="problem" role="alert">两次输入的密码不一样。</p>
        <p v-if="passwordError" class="problem" role="alert">{{ passwordError }}</p>
      </form>
      <template #footer>
        <button type="button" class="button button--ghost" @click="passwordOpen = false">{{ saved ? '关闭' : '取消' }}</button>
        <button v-if="!saved" type="submit" form="password-form" class="button button--primary" :disabled="!canSave || saving">{{ saving ? '保存中' : '保存' }}</button>
      </template>
    </UiDialog>
  </div>
</template>

<style scoped>
.account {
  position: relative;
  display: flex;
  align-items: center;
}

.trigger {
  display: flex;
  align-items: center;
  gap: var(--space-2);
  height: 36px;
  padding: 0 var(--space-2) 0 4px;
  border: 1px solid transparent;
  border-radius: var(--radius-pill);
  background: transparent;
  color: var(--ink);
  font-size: var(--text-label);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) var(--ease-out);
}

.trigger:hover,
.trigger[aria-expanded='true'] {
  background: var(--secondary);
  border-color: var(--line);
}

.avatar {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--primary);
  color: var(--on-primary);
  font-size: var(--text-label);
  font-weight: 600;
}

.name {
  max-width: 8rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 浮层：菜单盖在顶栏和页面之上。 */
.menu {
  position: absolute;
  top: calc(100% + var(--space-1));
  right: 0;
  z-index: var(--z-panel-top);
  display: flex;
  flex-direction: column;
  min-width: 12rem;
  padding: var(--space-1);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  box-shadow: var(--elev-3);
  animation: menu-in var(--dur-fast) var(--ease-out);
}

@keyframes menu-in {
  from {
    opacity: 0;
    transform: translateY(-4px);
  }
}

.who {
  padding: var(--space-2) var(--space-3);
  border-bottom: 1px solid var(--line-soft);
  margin-bottom: var(--space-1);
}

.display {
  font-weight: 500;
}

.meta {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.item {
  display: block;
  padding: var(--space-2) var(--space-3);
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--ink);
  font-size: var(--text-label);
  text-align: left;
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.item:hover {
  background: var(--secondary);
}

.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
}

.problem {
  font-size: var(--text-label);
  color: var(--danger);
}

.done {
  font-size: var(--text-sm);
}

/* 等宽字体没有中文字形，回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

/* 手机上顶栏放不下名字，只留头像，名字在菜单里。 */
@media (max-width: 640px) {
  .name {
    display: none;
  }
}
</style>
