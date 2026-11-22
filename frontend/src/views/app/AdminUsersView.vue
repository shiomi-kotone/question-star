<script setup lang="ts">
import { onMounted, ref, shallowRef } from 'vue'
import { listUsers, updateUser, type ManagedUser, type Role } from '@/api/auth'
import type { ApiError } from '@/api/http'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { formatDateTime } from '@/analysis/format'
import { ROLE_LABELS } from '@/auth/guard'
import UiDialog from '@/components/ui/UiDialog.vue'
import { useAuthStore } from '@/stores/auth'

/**
 * 用户管理（ACC-02）：管理员看全部账号，改角色、停用和恢复。只显示每人的问卷数，不看问卷内容和答卷。
 * 不能改自己，免得最后一个管理员把自己锁在外面（后端也拦）。停用要确认，会让对方立即退出登录。
 */
const auth = useAuthStore()
const users = shallowRef<ManagedUser[]>([])
const loading = ref(true)
const failure = ref('')
const actionError = ref('')
const busyId = ref<number | null>(null)
const confirming = shallowRef<ManagedUser | null>(null)

async function load() {
  loading.value = true
  failure.value = ''
  try {
    users.value = await listUsers()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

async function apply(user: ManagedUser, patch: { role?: Role; disabled?: boolean }) {
  busyId.value = user.id
  actionError.value = ''
  try {
    await updateUser(user.id, patch)
    users.value = users.value.map((entry) => (entry.id === user.id ? { ...entry, ...patch } : entry))
  } catch (cause) {
    actionError.value = (cause as ApiError).message
  } finally {
    busyId.value = null
  }
}

function toggleRole(user: ManagedUser) {
  void apply(user, { role: user.role === 'admin' ? 'creator' : 'admin' })
}

function toggleDisabled(user: ManagedUser) {
  if (user.disabled) void apply(user, { disabled: false })
  else confirming.value = user
}

async function confirmDisable() {
  const user = confirming.value
  confirming.value = null
  if (user) await apply(user, { disabled: true })
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header class="head">
      <h1>用户管理</h1>
      <p class="sans">管理员可以改角色、停用账号。每人只能看到自己的问卷和答卷，管理员也看不到别人的问卷内容。</p>
    </header>

    <StatusBlock v-if="loading && users.length === 0" kind="loading" ripple message="正在读取账号" />
    <StatusBlock v-else-if="failure" kind="error" :message="failure" @retry="load" />
    <section v-else class="section block sans" aria-labelledby="users-title">
      <h2 id="users-title" class="visually-hidden">全部账号</h2>
      <p v-if="actionError" class="problem" role="alert">{{ actionError }}</p>
      <div class="scroll" tabindex="0" role="region" aria-label="账号列表，可横向滚动">
        <table>
          <thead>
            <tr>
              <th scope="col" class="stub">账号</th>
              <th scope="col">角色</th>
              <th scope="col">问卷</th>
              <th scope="col">最近登录</th>
              <th scope="col">状态</th>
              <th scope="col"><span class="visually-hidden">操作</span></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="user in users" :key="user.id" :data-disabled="user.disabled">
              <th scope="row" class="stub">
                <span class="display">{{ user.displayName }}</span>
                <span class="mono muted">{{ user.username }}</span>
              </th>
              <td>{{ ROLE_LABELS[user.role] }}</td>
              <td class="mono">{{ user.surveys }}</td>
              <td class="mono">{{ user.lastLoginAt ? formatDateTime(user.lastLoginAt) : '从未' }}</td>
              <td>
                <span class="tag" :data-tone="user.disabled ? 'muted' : 'success'">{{ user.disabled ? '已停用' : '正常' }}</span>
              </td>
              <td>
                <div class="actions">
                <span v-if="user.id === auth.account?.id" class="muted">当前账号</span>
                <template v-else>
                  <button type="button" class="button button--ghost small" :disabled="busyId === user.id || user.disabled" @click="toggleRole(user)">
                    {{ user.role === 'admin' ? '改为创建者' : '设为管理员' }}
                  </button>
                  <button type="button" class="button button--ghost small" :disabled="busyId === user.id" @click="toggleDisabled(user)">
                    {{ user.disabled ? '恢复' : '停用' }}
                  </button>
                </template>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <UiDialog :model-value="confirming !== null" title="停用账号" @update:model-value="(value: boolean) => !value && (confirming = null)">
      <p class="sans">停用后“{{ confirming?.displayName }}”会立即退出登录，也不能再登录。这个账号的问卷和答卷都保留，恢复后照常可用。</p>
      <template #footer>
        <button type="button" class="button button--ghost" @click="confirming = null">取消</button>
        <button type="button" class="button button--primary" @click="confirmDisable">停用</button>
      </template>
    </UiDialog>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
}

.head p {
  margin-top: var(--space-2);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.block {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: var(--space-6);
}

.scroll {
  overflow-x: auto;
}

table {
  width: 100%;
  min-width: 40rem;
  border-collapse: collapse;
  font-size: var(--text-label);
}

th,
td {
  padding: var(--space-3);
  border-bottom: 1px solid var(--line);
  font-weight: 400;
  text-align: left;
  white-space: nowrap;
}

thead th {
  font-size: var(--text-xs);
  font-weight: 500;
  color: var(--ink-muted);
}

tbody tr {
  transition: background-color var(--dur-fast) var(--ease-out);
}

tbody tr:hover {
  background: var(--secondary);
}

tr[data-disabled='true'] .display {
  color: var(--ink-muted);
}

.stub {
  white-space: normal;
}

.stub > span {
  display: block;
}

.display {
  font-weight: 500;
}

.muted {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.actions {
  display: flex;
  justify-content: flex-end;
  gap: var(--space-2);
}

.small {
  height: 30px;
  padding: 0 var(--space-3);
  font-size: var(--text-xs);
}

.tag {
  display: inline-flex;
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

.tag[data-tone='success'] {
  background: var(--success-tint);
  color: var(--success);
}

.problem {
  font-size: var(--text-label);
  color: var(--danger);
}

/* 等宽字体没有中文字形，回落到无衬线。 */
.mono {
  font-family: var(--font-mono), var(--font-sans);
}

.visually-hidden {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip: rect(0 0 0 0);
  white-space: nowrap;
}

@media (max-width: 640px) {
  .block {
    padding: var(--space-4);
  }
}
</style>
