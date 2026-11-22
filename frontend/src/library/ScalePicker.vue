<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import type { ApiError } from '@/api/http'
import { getScale, listScales, type ScaleSummary } from '@/api/scales'
import UiDialog from '@/components/ui/UiDialog.vue'
import { assertInsertable, insertScale } from '@/editor/scaleInsert'
import { useEditorStore } from '@/stores/editor'

/** 选一份成熟量表插入问卷（EDT-14、SCL-05）。 */
const emit = defineEmits<{ close: []; inserted: [itemId: string] }>()
const store = useEditorStore()

const scales = shallowRef<ScaleSummary[] | null>(null)
const loading = ref(true)
const failure = ref('')
const selected = ref('')
const busy = ref(false)
const insertError = ref('')
/** 由父组件挂载即打开；挂载后再置为 true，弹窗才有进场动画。 */
const open = ref(false)

const usable = computed(() => (scales.value ?? []).filter((scale) => scale.kind === 'instrument' && scale.usage === 'embed'))

async function load() {
  loading.value = true
  failure.value = ''
  try {
    scales.value = await listScales()
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

async function confirm() {
  if (!selected.value) return
  busy.value = true
  insertError.value = ''
  try {
    const { definition: scale, textHashes } = await getScale(selected.value)
    if (!store.definition) return
    // 先检查再 mutate，失败时不留下空的撤销记录。
    assertInsertable(store.definition, scale, textHashes)
    let firstItem = ''
    store.mutate((draft) => {
      firstItem = insertScale(draft, scale, textHashes).items[0].id
    })
    emit('inserted', firstItem)
  } catch (cause) {
    insertError.value = (cause as { message: string }).message
  } finally {
    busy.value = false
  }
}

onMounted(() => {
  open.value = true
  void load()
})
</script>

<template>
  <UiDialog v-model="open" title="插入成熟量表" :close-on-scrim="false" @close="emit('close')">
    <p class="muted">量表会作为新题组放在问卷末尾。插入后原题默认锁定，修改后这组题会降级为参照框架。</p>

    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading" kind="loading" />
    <StatusBlock v-else-if="usable.length === 0" kind="empty" message="量表库里还没有可以内置使用的量表。" />
    <fieldset v-else>
      <legend class="muted">选择量表</legend>
      <label v-for="scale in usable" :key="scale.slug" class="option">
        <input v-model="selected" type="radio" name="scale" :value="scale.slug" />
        <span class="name">{{ scale.name }}</span>
        <span v-if="scale.abbreviation" class="mono muted">{{ scale.abbreviation }}</span>
        <span v-if="scale.demo" class="muted">演示数据</span>
      </label>
    </fieldset>

    <p v-if="insertError" class="error" role="alert">{{ insertError }}</p>
    <template #footer>
      <button type="button" class="button button--ghost" @click="emit('close')">取消</button>
      <button type="button" class="button button--ink" :disabled="!selected || busy" @click="confirm">{{ busy ? '插入中' : '插入问卷' }}</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

fieldset {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  padding: 0;
  margin: 0;
  border: 0;
}

legend {
  margin-bottom: var(--space-2);
}

.option {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  min-height: 40px;
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius);
  cursor: pointer;
  transition: background-color var(--dur-fast) var(--ease-out);
}

.option:hover {
  background: var(--secondary);
}

.name {
  min-width: 0;
  overflow-wrap: anywhere;
}

.error {
  color: var(--danger);
}
</style>
