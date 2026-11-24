<script setup lang="ts">
// 对应功能：EDT-09 多端预览
import { computed, onMounted, provide, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import StatusBlock from '@/analysis/StatusBlock.vue'
import { previewInterview } from '@/api/ai'
import { getPreview } from '@/api/fill'
import type { ApiError } from '@/api/http'
import type { Compiled, RandomizerNode } from '@/engine/types'
import { useAiStatus } from '@/ai/useAiStatus'
import FillForm from '@/fill/FillForm.vue'
import { interviewContextKey } from '@/fill/interview'
import { createRunner, type FillRunner } from '@/fill/runner'
import { fillThemeId } from '@/fill/theme'
import { usePackStore } from '@/stores/packs'
import type { SurveyDefinition } from '@/protocol/survey'

const SEED = 'preview'

const route = useRoute()
const surveyId = String(route.params.surveyId)

const preview = shallowRef<{ definition: SurveyDefinition; compiled: Compiled } | null>(null)
const runner = shallowRef<FillRunner | null>(null)
const loading = ref(true)
const failure = ref<ApiError | null>(null)
const width = ref<'phone' | 'desktop'>('phone')
const assignments = ref<Record<string, string>>({})
const finishedEnding = ref<string | null>(null)
const packs = usePackStore()
void packs.ensure()

/** 预览不提交，结果页（PKG-06）的分数要等正式提交后由服务端算；这里只说明会显示哪些分数。 */
const resultLabels = computed(() => {
  const definition = preview.value?.definition
  if (!definition || !packs.find(definition.meta.kind)?.features.includes('result-feedback')) return []
  return (definition.settings?.result?.variables ?? []).map((name) => definition.variables?.find((variable) => variable.name === name)?.label || name)
})
/** 每次重新开始都重建表单，题型组件内部的状态不会带到下一轮。 */
const runId = ref(0)
const ai = useAiStatus()

/** AI-11：预览里也能试追问，读草稿、不签名。AI 不可用或问卷关了 AI 时访谈题就是普通多行文本框。 */
provide(interviewContextKey, {
  enabled: () => ai.ready.value && preview.value?.definition.settings?.aiEnabled !== false,
  ask: (body) => previewInterview(surveyId, body),
})

const groups = computed(() =>
  Object.values(preview.value?.compiled.nodes ?? {}).filter((node): node is RandomizerNode => node.kind === 'randomizer' && node.mode === 'assign'),
)

const problems = computed(() =>
  (failure.value?.details ?? []).flatMap((detail) => {
    const message = (detail as { message?: unknown } | null)?.message
    return typeof message === 'string' ? [message] : []
  }),
)

const endingTitle = computed(() => {
  const id = finishedEnding.value
  return preview.value?.definition.endings.find((ending) => ending.id === id)?.title || id
})

function restart() {
  if (!preview.value) return
  finishedEnding.value = null
  runId.value++
  runner.value = createRunner(preview.value.definition, preview.value.compiled, {
    assignments: { ...assignments.value },
    hidden: {},
    seed: SEED,
  })
}

async function load() {
  loading.value = true
  failure.value = null
  try {
    preview.value = await getPreview(surveyId)
    assignments.value = Object.fromEntries(groups.value.map((node) => [node.id, node.arms[0]?.value ?? '']))
    restart()
  } catch (cause) {
    failure.value = cause as ApiError
  } finally {
    loading.value = false
  }
}

/** 预览不发请求，只记下走到了哪个结束页。 */
function onSubmit() {
  finishedEnding.value = runner.value?.ending.value ?? null
  window.scrollTo({ top: 0 })
}

onMounted(() => void load())
</script>

<template>
  <div class="page">
    <header class="head">
      <div>
        <h1>预览</h1>
        <p class="lead sans">预览，数据不会保存</p>
      </div>
      <RouterLink class="button button--ghost" :to="{ name: 'survey-edit', params: route.params }">返回编辑</RouterLink>
    </header>

    <StatusBlock v-if="loading" kind="loading" />
    <template v-else-if="failure">
      <StatusBlock kind="error" :message="failure.message" @retry="load">
        <RouterLink class="button button--ink" :to="{ name: 'survey-edit', params: route.params }">回到编辑页修改</RouterLink>
      </StatusBlock>
      <ul v-if="problems.length" class="problems sans">
        <li v-for="(problem, index) in problems" :key="index">{{ problem }}</li>
      </ul>
    </template>
    <template v-else-if="preview && runner">
      <div class="controls sans">
        <div class="switch" role="group" aria-label="预览宽度">
          <button type="button" :aria-pressed="width === 'phone'" @click="width = 'phone'">手机</button>
          <button type="button" :aria-pressed="width === 'desktop'" @click="width = 'desktop'">电脑</button>
        </div>
        <label v-for="node in groups" :key="node.id" class="group">
          <span>随机分组 <span class="mono">{{ node.saveAs ?? node.id }}</span></span>
          <select v-model="assignments[node.id]" @change="restart">
            <option v-for="arm in node.arms" :key="arm.value" :value="arm.value">{{ arm.label }}</option>
          </select>
        </label>
      </div>

      <div class="sunken stage">
      <div class="frame" :data-width="width" :data-fill-theme="fillThemeId(preview.definition)">
        <div v-if="finishedEnding" class="done sans" role="status">
          <p>预览结束，走到了结束页：{{ endingTitle }}</p>
          <p v-if="resultLabels.length" class="result-note">正式提交后还会显示结果页：{{ resultLabels.join('、') }}，分数由服务端按答案计算，并附“怎么算的”。</p>
          <button type="button" class="button button--ink" @click="restart">重新开始</button>
        </div>
        <StatusBlock v-else-if="runner.pages.value.length === 0" kind="empty" message="这份问卷还没有可以显示的题目。">
          <RouterLink class="button button--ink" :to="{ name: 'survey-edit', params: route.params }">去添加题目</RouterLink>
        </StatusBlock>
        <FillForm v-else :key="runId" :definition="preview.definition" :runner="runner" @submit="onSubmit" />
      </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  min-width: 0;
}

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--space-3);
}

h1 {
  font-size: var(--text-h1);
  line-height: 1.25;
  letter-spacing: -0.012em;
}

.lead {
  margin-top: var(--space-1);
  font-size: var(--text-sm);
  color: var(--warning);
}

.problems {
  padding-left: var(--space-5);
  margin: 0;
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.controls {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--space-4);
}

.switch {
  display: flex;
  gap: var(--space-1);
}

.switch button {
  height: 36px;
  padding: 0 var(--space-4);
  border: 0;
  border-radius: var(--radius);
  background: var(--secondary);
  font-size: var(--text-label);
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

.switch button[aria-pressed='true'] {
  background: var(--ink);
  color: var(--on-primary);
}

.group {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.group select {
  max-width: 100%;
  height: 36px;
  padding: 0 var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font-size: var(--text-sm);
}

/* 预览放在下沉的桌面上，填写页是一张浮起的纸，切换宽度时平滑收放。 */
.stage {
  padding: var(--space-6) var(--space-4);
  border-radius: var(--radius-lg);
}

.frame {
  width: 100%;
  max-width: 45rem;
  padding: var(--space-6) var(--space-5);
  margin: 0 auto;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--bg);
  box-shadow: var(--elev-2);
  transition: max-width var(--dur-slow) var(--ease-in-out);
}

.frame[data-width='phone'] {
  max-width: 375px;
}

@media (max-width: 640px) {
  .stage {
    padding: var(--space-3) var(--space-2);
  }

  .frame {
    padding: var(--space-5) var(--space-4);
  }
}

.done {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: var(--space-3);
}

.result-note {
  color: var(--ink-muted);
  font-size: var(--text-sm);
}
</style>
