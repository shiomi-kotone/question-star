<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { downloadPackage, type AnalysisScope, type CompareRequest, type CompareResult, type CorrelationRequest } from '@/api/analysis'
import type { ApiError } from '@/api/http'
import { packageContents } from './package'

/**
 * 可复现包（RPT-10）：问卷快照、这次分析用到的答卷、分析设置和页面结果、只用 Python 标准库的核对脚本，打成一个 zip。
 * 范围和选择同分析页：当前筛选、版本范围、交叉分析、组间比较和算过的相关分析。不经过 AI。
 */
const props = defineProps<{
  surveyId: string
  scope: AnalysisScope
  /** 分题统计的题数。 */
  questions: number
  crosstab: { row: string; column: string } | null
  comparison?: CompareRequest | null
  comparisonResult?: CompareResult | null
  correlation?: CorrelationRequest | null
}>()

const busy = ref(false)
const failure = ref('')
const saved = ref('')

const contents = computed(() =>
  packageContents({
    questions: props.questions,
    crosstab: props.crosstab,
    comparison: props.comparison && props.comparisonResult ? { group: props.comparisonResult.groupLabel, outcome: props.comparisonResult.outcomeLabel } : null,
    correlation: props.correlation?.variables.length ?? 0,
  }),
)

async function download() {
  busy.value = true
  failure.value = ''
  saved.value = ''
  try {
    saved.value = await downloadPackage(props.surveyId, {
      ...props.scope,
      crosstabs: props.crosstab ? [props.crosstab] : [],
      comparisons: props.comparison ? [props.comparison] : [],
      correlation: props.correlation ?? null,
    })
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    busy.value = false
  }
}

watch([() => props.scope, () => props.crosstab, () => props.comparison, () => props.correlation], () => {
  saved.value = ''
  failure.value = ''
})
</script>

<template>
  <section class="panel section sans" aria-labelledby="package-title">
    <header>
      <div>
        <h2 id="package-title">可复现包</h2>
        <p class="muted">
          把这次分析打包带走：问卷快照、用到的答卷、分析设置和页面上的结果，再加一个只用 Python 标准库的核对脚本。
          在任何电脑上运行 <code class="mono">python reproduce.py</code>，它会从数据重新算一遍，和页面上的数字逐项比对。
        </p>
      </div>
      <button type="button" class="button button--ink" :disabled="busy" @click="download">{{ busy ? '打包中' : '下载可复现包' }}</button>
    </header>
    <ul class="contents">
      <li v-for="line in contents" :key="line">{{ line }}</li>
    </ul>
    <p v-if="saved" class="done" role="status">已下载 <span class="mono">{{ saved }}</span>。原始答卷里的邮箱、手机号、长串号码已换成占位符，开放题的文字答案分享前请再看一遍。</p>
    <p v-if="failure" class="danger" role="alert">{{ failure }}</p>
  </section>
</template>

<style scoped>
.panel {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  min-width: 0;
  padding: var(--space-6);
  font-size: var(--text-sm);
}

header {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-3);
}

header > div {
  flex: 1 1 22rem;
  min-width: 0;
}

h2 {
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.muted {
  margin: 0;
  font-size: var(--text-label);
  color: var(--ink-muted);
}

code {
  padding: 0 var(--space-1);
  border-radius: var(--radius-sm);
  background: var(--surface-sunken);
}

.contents {
  margin: 0;
  padding-left: 1.2em;
  font-size: var(--text-sm);
}

.done {
  margin: 0;
  font-size: var(--text-sm);
  color: var(--ink-muted);
  overflow-wrap: anywhere;
}

.danger {
  margin: 0;
  color: var(--danger);
  font-size: var(--text-sm);
}

@media (max-width: 640px) {
  .panel {
    padding: var(--space-4);
  }
}
</style>
