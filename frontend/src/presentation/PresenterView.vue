<script setup lang="ts">
import { computed } from 'vue'
import { formatClock, next } from './deck'
import SlideStage from './SlideStage.vue'
import { mainCount, plannedSeconds, slides } from './slides'
import type { useDeck } from './useDeck'

/**
 * 讲稿窗口：放在自己的屏幕上，投影只显示幻灯片。
 * 左边是当前页（可以点），右边是下一页预览、计时和讲稿。
 */
const props = defineProps<{ deck: ReturnType<typeof useDeck>; talkSeconds: number }>()
defineEmits<{ overview: [] }>()

const shape = { steps: slides.map((slide) => slide.steps ?? 1), mainCount }
const upcoming = computed(() => next(shape, props.deck.at.value))
const isLast = computed(() => upcoming.value.slide === props.deck.at.value.slide && upcoming.value.step === props.deck.at.value.step)

/** 讲到当前页之前，按计划应该用掉多少秒，用来判断快了还是慢了。 */
const plannedBefore = computed(() =>
  slides.slice(0, Math.min(props.deck.at.value.slide, mainCount)).reduce((sum, slide) => sum + (slide.seconds ?? 0), 0),
)
const pace = computed(() => props.deck.elapsed.value - plannedBefore.value)
const remaining = computed(() => props.talkSeconds - props.deck.elapsed.value)
const slideLabel = computed(() => {
  const index = props.deck.at.value.slide
  return index < mainCount ? `${index + 1} / ${mainCount}` : `备用 B${index - mainCount + 1}`
})
</script>

<template>
  <div class="presenter sans">
    <section class="current">
      <div class="label">
        <span>当前 · {{ slideLabel }}</span>
        <span v-if="(deck.slide.value.steps ?? 1) > 1">第 {{ deck.at.value.step + 1 }} / {{ deck.slide.value.steps }} 步</span>
      </div>
      <div class="frame">
        <SlideStage :slide="deck.slide.value" :step="deck.at.value.step" @step="deck.setStep" @goto="deck.goToId" />
      </div>
      <div class="buttons">
        <button type="button" class="button button--ghost" @click="deck.prev()">上一步</button>
        <button type="button" class="button button--ink" @click="deck.next()">下一步</button>
        <button type="button" class="button button--ghost" @click="$emit('overview')">总览</button>
      </div>
    </section>

    <aside class="side">
      <div class="clock">
        <div>
          <p class="clock-label">已用</p>
          <p class="clock-big mono">{{ formatClock(deck.elapsed.value) }}</p>
        </div>
        <div>
          <p class="clock-label">剩余（共 {{ formatClock(talkSeconds) }}）</p>
          <p class="clock-big mono" :class="{ 'is-over': remaining < 0 }">{{ formatClock(remaining) }}</p>
        </div>
        <div v-if="deck.startedAt.value !== null && deck.at.value.slide < mainCount">
          <p class="clock-label">比计划</p>
          <p class="clock-mid mono" :class="{ 'is-over': pace > 20 }">{{ pace >= 0 ? '慢' : '快' }} {{ formatClock(Math.abs(pace)) }}</p>
        </div>
        <button type="button" class="button button--ghost restart" @click="deck.restartTimer()">
          {{ deck.startedAt.value === null ? '开始计时' : '重新计时' }}
        </button>
      </div>
      <p class="plan">
        本页计划 {{ formatClock(deck.slide.value.seconds ?? 0) }} · 正文合计 {{ formatClock(plannedSeconds) }}
      </p>

      <div class="notes">
        <p class="label">讲稿</p>
        <p v-for="(line, index) in deck.slide.value.notes" :key="index" class="note">{{ line }}</p>
      </div>

      <div class="upcoming">
        <p class="label">{{ isLast ? '已是本段最后一页' : '下一步' }}</p>
        <div v-if="!isLast" class="mini">
          <SlideStage :slide="slides[upcoming.slide]" :step="upcoming.step" :interactive="false" />
        </div>
      </div>
    </aside>
  </div>
</template>

<style scoped>
.presenter {
  position: fixed;
  inset: 0;
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(20rem, 1fr);
  gap: var(--space-5);
  padding: var(--space-5);
  background: var(--surface-sunken);
  color: var(--ink);
}

.current,
.side {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 0;
}

.label {
  display: flex;
  justify-content: space-between;
  font-size: var(--text-label);
  font-weight: 500;
  letter-spacing: 0.04em;
  color: var(--ink-muted);
}

.frame {
  aspect-ratio: 16 / 9;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: var(--elev-2);
}

.buttons {
  display: flex;
  gap: var(--space-2);
}

.clock {
  display: flex;
  flex-wrap: wrap;
  align-items: end;
  gap: var(--space-5);
  padding: var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  box-shadow: var(--elev-2);
}

.clock-label {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.clock-big {
  font-size: 2.25rem;
  font-weight: 600;
  line-height: 1.1;
}

.clock-mid {
  font-size: 1.25rem;
  font-weight: 600;
  line-height: 1.6;
}

.is-over {
  color: var(--warning);
}

.restart {
  margin-left: auto;
}

.plan {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.notes {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: var(--space-4);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
}

.note {
  margin-top: var(--space-3);
  font-family: var(--font-serif);
  font-size: 1.15rem;
  line-height: 1.7;
}

.upcoming .mini {
  width: 60%;
  aspect-ratio: 16 / 9;
  overflow: hidden;
  border: 1px solid var(--line);
  border-radius: var(--radius);
}
</style>
