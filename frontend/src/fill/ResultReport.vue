<script setup lang="ts">
import RadarChart from './RadarChart.vue'
import type { AssessmentResult, ResultScaleScore, ResultScore } from '@/api/fill'
import { formatScore, position, rangeText, scaleRelation, workParts } from './result'

/**
 * 结果页（PKG-06、PKG-13）：服务端算好的分数。每个分数下面能展开“怎么算的”，
 * 计算变量列出表达式里每道题取到的值，量表列出每道题的选项、计分和反向计分。
 * 填写端保持克制：只用细线和底色，不加阴影。
 */
defineProps<{ result: AssessmentResult }>()

function scoreBar(score: ResultScore) {
  return score.value !== null && score.min !== null && score.max !== null ? position(score.value, score.min, score.max) : null
}

function scaleBar(score: ResultScaleScore) {
  return score.value === null ? null : position(score.value, score.min, score.max)
}
</script>

<template>
  <section class="report sans" aria-labelledby="report-title">
    <h2 id="report-title">你的得分</h2>

    <article v-for="score in result.scores" :key="score.name" class="score">
      <div class="head">
        <h3>{{ score.label }}</h3>
        <p class="value mono">{{ formatScore(score.value) }}</p>
      </div>
      <p v-if="score.value === null" class="muted">有题没有作答，这个分数没有算出来。</p>
      <template v-else-if="scoreBar(score) !== null">
        <div class="bar" role="img" :aria-label="`${score.label} ${formatScore(score.value)}，${rangeText(score.min, score.max)}`">
          <span class="fill" :style="{ width: `${scoreBar(score)}%` }" />
        </div>
        <p class="ends mono" aria-hidden="true"><span>{{ formatScore(score.min) }}</span><span>{{ formatScore(score.max) }}</span></p>
      </template>
      <details class="work">
        <summary>怎么算的</summary>
        <p class="formula">
          <span class="name">{{ score.label }} =</span>
          <template v-for="(part, index) in workParts(score)" :key="index">
            <span v-if="part.kind === 'term'" class="term"><span class="term-label">{{ part.label }}</span><span class="term-value mono">{{ part.value }}</span></span>
            <span v-else class="op mono">{{ part.text }}</span>
          </template>
          <span v-if="score.value !== null" class="op mono">= {{ formatScore(score.value) }}</span>
        </p>
        <p v-if="score.min !== null && score.max !== null" class="muted">最低 {{ formatScore(score.min) }}、最高 {{ formatScore(score.max) }}，由题目的分值范围推算。</p>
      </details>
    </article>

    <article v-for="scale in result.scales" :key="scale.scaleId" class="scale">
      <h3 class="scale-name">{{ scale.name }}<span v-if="scale.abbreviation" class="abbr mono">{{ scale.abbreviation }}</span></h3>
      <RadarChart :scores="scale.scores" :name="scale.name" />
      <div v-for="score in scale.scores" :key="score.id" class="score">
        <div class="head">
          <h4>{{ score.label }}</h4>
          <p class="value mono">{{ formatScore(score.value) }}</p>
        </div>
        <template v-if="scaleBar(score) !== null">
          <div class="bar" role="img" :aria-label="`${score.label} ${formatScore(score.value)}，${rangeText(score.min, score.max)}，中点 ${formatScore(score.midpoint)}`">
            <span class="fill" :style="{ width: `${scaleBar(score)}%` }" />
            <span class="mid" :style="{ left: `${position(score.midpoint, score.min, score.max)}%` }" />
          </div>
          <p class="ends mono" aria-hidden="true"><span>{{ formatScore(score.min) }}</span><span>{{ formatScore(score.max) }}</span></p>
        </template>
        <p class="relation">{{ scaleRelation(score) }}</p>
        <details class="work">
          <summary>怎么算的</summary>
          <ol class="items">
            <li v-for="(item, index) in score.items" :key="index">
              <span class="item-title">{{ item.title }}</span>
              <span class="item-answer">
                <template v-if="item.answer === null">未作答</template>
                <template v-else>{{ item.answerLabel }} → <span class="mono">{{ formatScore(item.score) }}</span> 分</template>
                <span v-if="item.reverse" class="reverse">反向计分</span>
              </span>
            </li>
          </ol>
        </details>
      </div>
    </article>

    <p v-for="note in result.notes" :key="note" class="note">{{ note }}</p>
  </section>
</template>

<style scoped>
.report {
  display: flex;
  flex-direction: column;
  gap: var(--space-4);
  padding-top: var(--space-4);
  border-top: 1px solid var(--line);
}

h2 {
  font-size: var(--text-h3);
  line-height: 1.4;
}

.score {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  padding: var(--space-4) 0;
  border-bottom: 1px solid var(--line-soft);
}

.scale {
  display: flex;
  flex-direction: column;
}

.scale-name {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: var(--space-2);
  padding-top: var(--space-2);
  font-size: var(--text-body);
  font-weight: 600;
}

.abbr {
  color: var(--ink-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: var(--space-3);
}

.head h3,
.head h4 {
  min-width: 0;
  font-size: var(--text-body);
  font-weight: 500;
  overflow-wrap: anywhere;
}

.value {
  flex: none;
  font-size: var(--text-h2);
  font-weight: 600;
  line-height: 1.2;
}

/* 分数条：凹下去的槽，填充用问卷的强调色；量表另画一条中点线。 */
.bar {
  position: relative;
  height: 8px;
  border-radius: var(--radius-pill);
  background: var(--surface-sunken);
  overflow: hidden;
}

.fill {
  position: absolute;
  inset: 0 auto 0 0;
  border-radius: var(--radius-pill);
  background: var(--primary);
}

.mid {
  position: absolute;
  top: 0;
  bottom: 0;
  width: 2px;
  margin-left: -1px;
  background: var(--ink);
  opacity: 0.55;
}

.ends {
  display: flex;
  justify-content: space-between;
  color: var(--ink-muted);
  font-size: var(--text-xs);
}

.relation {
  font-size: var(--text-sm);
}

.muted,
.note {
  color: var(--ink-muted);
  font-size: var(--text-sm);
}

.work summary {
  width: fit-content;
  color: var(--ink-muted);
  font-size: var(--text-sm);
  cursor: pointer;
}

.work summary:hover {
  color: var(--ink);
}

.work[open] summary {
  margin-bottom: var(--space-2);
}

.formula {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: var(--space-1) var(--space-2);
  font-size: var(--text-sm);
}

.name {
  font-weight: 500;
}

.term {
  display: inline-flex;
  align-items: baseline;
  gap: var(--space-1);
  max-width: 100%;
  padding: 2px var(--space-2);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
}

.term-label {
  min-width: 0;
  overflow: hidden;
  color: var(--ink-muted);
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 12em;
}

.term-value {
  font-weight: 600;
}

.op {
  color: var(--ink-muted);
}

.items {
  display: flex;
  flex-direction: column;
  gap: var(--space-2);
  margin: 0;
  padding-left: 1.4em;
  font-size: var(--text-sm);
}

.items li {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.item-title {
  overflow-wrap: anywhere;
}

.item-answer {
  color: var(--ink-muted);
}

.reverse {
  margin-left: var(--space-2);
  padding: 0 var(--space-1);
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  font-size: var(--text-xs);
}
</style>
