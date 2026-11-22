<script setup lang="ts">
import { ref, useId, watch } from 'vue'
import { updateDistribution, type Distribution } from '@/api/distributions'
import type { ApiError } from '@/api/http'
import UiDrawer from '@/components/ui/UiDrawer.vue'
import { settingsForm, settingsPatch, type SettingsForm } from './labels'

/** 投放设置（DST-04～08）。表单里的检查只是提示，以后端校验为准。 */
const props = defineProps<{ distribution: Distribution | null }>()
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ saved: [distribution: Distribution] }>()

const id = useId()
const form = ref<SettingsForm | null>(null)
const error = ref('')
const saving = ref(false)

watch(open, (isOpen) => {
  if (isOpen && props.distribution) {
    form.value = settingsForm(props.distribution)
    error.value = ''
  }
})

async function save() {
  if (!form.value || !props.distribution || saving.value) return
  const result = settingsPatch(form.value)
  if ('error' in result) {
    error.value = result.error
    return
  }
  saving.value = true
  error.value = ''
  try {
    emit('saved', await updateDistribution(props.distribution.id, result.patch))
    open.value = false
  } catch (cause) {
    error.value = (cause as ApiError).message
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <UiDrawer v-model="open" :title="distribution ? `设置 · ${distribution.name}` : '投放设置'" width="30rem" :close-on-scrim="false">
    <form v-if="form && distribution" :id="`${id}-form`" class="form sans" @submit.prevent="save">
      <label class="field">
        <span>链接名称</span>
        <input v-model="form.name" type="text" maxlength="100" required data-autofocus />
        <small>只给你自己看，用来区分渠道，分析页按它分组。</small>
      </label>

      <fieldset>
        <legend>起止时间</legend>
        <div class="pair">
          <label class="field">
            <span>开始</span>
            <input v-model="form.opensAt" type="datetime-local" />
          </label>
          <label class="field">
            <span>结束</span>
            <input v-model="form.closesAt" type="datetime-local" />
          </label>
        </div>
        <small>留空表示不限。到了开始时间自动开放，到了结束时间自动截止，按服务器时间判断。</small>
      </fieldset>

      <label class="field">
        <span>回收上限</span>
        <input v-model="form.maxResponses" type="number" min="1" step="1" inputmode="numeric" placeholder="不限" />
        <small>达到上限后不再接受新的作答；已经在填的人仍能提交，所以最终数量可能略多于上限。</small>
      </label>

      <label class="check" :class="{ disabled: !distribution.deviceLimitAvailable }">
        <input v-model="form.deviceLimit" type="checkbox" :disabled="!distribution.deviceLimitAvailable" />
        <span>
          <strong>每台设备只能提交一次</strong>
          <small v-if="distribution.deviceLimitAvailable">按浏览器里的随机设备标记判断，换浏览器或清除数据后可以再填，只能防误操作和随手重复。</small>
          <small v-else>匿名问卷不记录设备，不能按设备限制。</small>
        </span>
      </label>

      <fieldset>
        <legend>访问密码</legend>
        <template v-if="distribution.hasPassword">
          <label class="check">
            <input v-model="form.clearPassword" type="checkbox" />
            <span><strong>清除密码</strong><small>清除后任何人拿到链接都能填。</small></span>
          </label>
          <label v-if="!form.clearPassword" class="field">
            <span>改成新密码</span>
            <input v-model="form.password" type="password" autocomplete="new-password" maxlength="64" placeholder="留空表示不改" />
          </label>
        </template>
        <label v-else class="field">
          <span>设置密码</span>
          <input v-model="form.password" type="password" autocomplete="new-password" maxlength="64" placeholder="留空表示不设" />
        </label>
        <small>至少 4 个字。填写者输入正确后才能看到题目；改密码后，已经验证过的人要重新输入。</small>
      </fieldset>

      <p class="form-error" role="alert">{{ error }}</p>
    </form>
    <template #footer>
      <button type="button" class="button button--ghost" @click="open = false">取消</button>
      <button type="submit" :form="`${id}-form`" class="button button--ink" :disabled="saving">{{ saving ? '保存中' : '保存' }}</button>
    </template>
  </UiDrawer>
</template>

<style scoped>
.form {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  font-size: var(--text-sm);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  min-width: 0;
  font-weight: 500;
}

.field input {
  height: 40px;
  min-width: 0;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font: inherit;
  font-weight: 400;
}

fieldset {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
  padding: 0;
  margin: 0;
  border: 0;
}

legend {
  margin-bottom: var(--space-2);
  font-weight: 600;
}

.pair {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(11rem, 1fr));
  gap: var(--space-3);
}

small {
  font-size: var(--text-xs);
  font-weight: 400;
  color: var(--ink-muted);
}

.check {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  cursor: pointer;
}

.check input {
  margin-top: 3px;
}

.check span {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.check.disabled {
  cursor: not-allowed;
}

.check.disabled strong {
  color: var(--ink-muted);
}

.form-error {
  min-height: 1.4em;
  color: var(--danger);
}
</style>
