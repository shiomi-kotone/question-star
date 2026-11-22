<script setup lang="ts">
import { computed, onMounted, ref, shallowRef } from 'vue'
import StatusBlock from '@/analysis/StatusBlock.vue'
import type { ApiError } from '@/api/http'
import { getScale, localText, type ScaleDefinition, type ScaleScore } from '@/api/scales'
import { licenseLabels, scaleKindLabels, transcriptionLabels, usageLabels } from './labels'

const props = defineProps<{ slug: string }>()

const scale = shallowRef<ScaleDefinition | null>(null)
const loading = ref(true)
const failure = ref('')

const dimensionNames = computed(() => new Map((scale.value?.dimensions ?? []).map((dimension) => [dimension.id, localText(dimension.name)])))
const englishOnly = computed(() => scale.value?.items?.some((item) => !item.text.zh) ?? false)
/** 全部是原文时上面一句话说明就够了，每题再标一次是噪音；中英混合时才逐题标出。 */
const mixedLanguage = computed(() => englishOnly.value && (scale.value?.items?.some((item) => item.text.zh) ?? false))
const noFeedback = computed(() => scale.value?.audience.sensitivity === 'clinical' || scale.value?.audience.feedbackAllowed === false)

function scoreSource(score: ScaleScore): string {
  if ('dimension' in score.source) return `维度“${dimensionNames.value.get(score.source.dimension) ?? score.source.dimension}”的题目`
  if ('items' in score.source) return `指定的 ${score.source.items.length} 道题`
  return '全部题目'
}

function scoreRule(score: ScaleScore): string {
  const aggregate = score.aggregate === 'sum' ? '求和' : '取平均'
  const missing = score.missing.policy === 'require_all' ? '缺一题不出分' : `至少答 ${score.missing.minAnswered} 题才出分`
  const transform = score.transform?.type === 'rescale' ? `，线性转换到 ${score.transform.to[0]}～${score.transform.to[1]}` : ''
  return `${scoreSource(score)}${aggregate}，${missing}${transform}`
}

async function load() {
  loading.value = true
  failure.value = ''
  try {
    scale.value = (await getScale(props.slug)).definition
  } catch (cause) {
    failure.value = (cause as ApiError).message
  } finally {
    loading.value = false
  }
}

onMounted(() => void load())
</script>

<template>
  <div class="detail">
    <StatusBlock v-if="failure" kind="error" :message="failure" @retry="load" />
    <StatusBlock v-else-if="loading" kind="loading" />
    <template v-else-if="scale">
      <header>
        <p class="kicker">{{ scaleKindLabels[scale.kind] }}</p>
        <h2>{{ localText(scale.name) }}</h2>
        <p class="muted">
          <span v-if="scale.abbreviation" class="mono">{{ scale.abbreviation }}</span>
          版本 <span class="mono">{{ scale.version }}</span>
        </p>
        <p v-if="scale.description">{{ localText(scale.description) }}</p>
      </header>

      <p v-if="scale.demo" class="note" data-tone="warning">这是本项目自拟的演示数据，不是真实量表，不能用于研究结论。</p>
      <p v-if="noFeedback" class="note" data-tone="warning">不提供结果反馈</p>

      <section>
        <h3>出处</h3>
        <p class="wrap">{{ scale.citation.original }}</p>
        <p v-if="scale.citation.translation" class="wrap">中文修订版：{{ scale.citation.translation }}</p>
        <p v-if="scale.citation.url"><a class="wrap" :href="scale.citation.url" target="_blank" rel="noreferrer">查看来源</a></p>
      </section>

      <section>
        <h3>授权说明</h3>
        <p>{{ licenseLabels[scale.license.category] ?? scale.license.category }} · {{ usageLabels[scale.license.usage] }}</p>
        <p v-if="scale.license.terms" class="wrap">{{ scale.license.terms }}</p>
        <p class="muted">最近核对：<span class="mono">{{ scale.license.checkedAt }}</span></p>
        <p v-if="scale.license.url"><a class="wrap" :href="scale.license.url" target="_blank" rel="noreferrer">查看授权条款</a></p>
      </section>

      <section v-if="scale.transcription">
        <h3>录入核对记录</h3>
        <p>{{ transcriptionLabels[scale.transcription.status] ?? scale.transcription.status }}</p>
        <p v-if="scale.transcription.sourceDocument" class="wrap">原文来源：{{ scale.transcription.sourceDocument }}</p>
        <p v-if="scale.transcription.verifiedBy" class="wrap">核对人：{{ scale.transcription.verifiedBy }}</p>
        <p v-if="scale.transcription.verifiedAt" class="muted">核对日期：<span class="mono">{{ scale.transcription.verifiedAt }}</span></p>
      </section>

      <section>
        <h3>维度及文献信度</h3>
        <ul class="plain">
          <li v-for="dimension in scale.dimensions" :key="dimension.id">
            <p class="strong">{{ localText(dimension.name) }}</p>
            <p v-if="dimension.description">{{ localText(dimension.description) }}</p>
            <p v-if="dimension.guidance" class="muted">编写建议：{{ dimension.guidance }}</p>
            <p v-if="dimension.reliability" class="muted wrap">
              文献 α = <span class="mono">{{ dimension.reliability.alpha.toFixed(2) }}</span>
              <template v-if="dimension.reliability.sample">（{{ dimension.reliability.sample }}）</template>
              来源：{{ dimension.reliability.source }}
            </p>
            <p v-else-if="scale.kind === 'instrument'" class="muted">这里没有收录文献信度。</p>
          </li>
        </ul>
      </section>

      <section v-if="scale.sections?.length">
        <h3>问卷结构</h3>
        <ul class="plain">
          <li v-for="section in scale.sections" :key="section.id">
            <p class="strong">{{ section.title }}</p>
            <p v-if="section.purpose" class="muted">{{ section.purpose }}</p>
          </li>
        </ul>
      </section>

      <section v-if="scale.items?.length">
        <h3>题目（{{ scale.items.length }}）</h3>
        <p v-if="mixedLanguage" class="note">标着“原文（英文）”的题目没有经授权的中文修订版，不能由模型翻译。</p>
        <p v-else-if="englishOnly" class="note">题目是原文（英文）。没有经授权的中文修订版，不能由模型翻译。</p>
        <ol class="items">
          <li v-for="item in scale.items" :key="item.id">
            <p>
              <span v-if="mixedLanguage && !item.text.zh" class="tag">原文（英文）</span>
              {{ localText(item.text) }}
            </p>
            <p class="muted">
              {{ dimensionNames.get(item.dimension) ?? item.dimension }}
              <span v-if="item.reverse" class="reverse">反向计分</span>
            </p>
          </li>
        </ol>
      </section>

      <section v-if="scale.responseScales?.length">
        <h3>选项</h3>
        <div v-for="group in scale.responseScales" :key="group.id" class="options">
          <span v-for="option in group.options" :key="option.value" class="tag">
            <span class="mono">{{ option.value }}</span> {{ localText(option.label) }}
            <template v-if="option.score !== undefined">（计 <span class="mono">{{ option.score }}</span> 分）</template>
          </span>
        </div>
      </section>

      <section v-if="scale.scoring">
        <h3>计分方式</h3>
        <ul class="plain">
          <li v-for="score in scale.scoring.scores" :key="score.id">
            <p class="strong">{{ localText(score.label) }}</p>
            <p>{{ scoreRule(score) }}</p>
            <p v-if="score.norm" class="muted wrap">常模样本：{{ score.norm.population }}。来源：{{ score.norm.source }}</p>
            <p v-else class="muted">没有常模，只和量表中点比较。</p>
          </li>
        </ul>
      </section>
    </template>
  </div>
</template>

<style scoped>
.detail,
section,
header {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  min-width: 0;
}

.detail {
  gap: var(--space-5);
}

h3 {
  font-family: var(--font-sans);
  font-size: var(--text-sm);
  font-weight: 600;
}

.muted {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

.muted .mono {
  margin-right: var(--space-1);
}

.strong {
  font-weight: 500;
}

.wrap {
  overflow-wrap: anywhere;
}

.note {
  padding: var(--space-2) var(--space-3);
  border-radius: var(--radius-sm);
  background: var(--info-tint);
  color: var(--info);
  font-size: var(--text-label);
}

.note[data-tone='warning'] {
  background: var(--warning-tint);
  color: var(--warning);
}

.plain,
.items {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  padding: 0;
  margin: 0;
}

.plain {
  list-style: none;
}

.items {
  padding-left: var(--space-6);
}

.tag {
  display: inline-block;
  padding: 0 var(--space-2);
  border-radius: var(--radius-pill);
  background: var(--secondary);
  color: var(--ink-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.reverse {
  margin-left: var(--space-2);
  color: var(--warning);
  font-weight: 500;
}

.options {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-1);
}
</style>
