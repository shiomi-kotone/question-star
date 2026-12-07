<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import UiDialog from '@/components/ui/UiDialog.vue'
import { nextChoice, setTheme, themeChoice, themeLabels } from '@/theme'
import { formatClock } from './deck'
import PresenterView from './PresenterView.vue'
import SlideStage from './SlideStage.vue'
import { mainCount, slides } from './slides'
import { shouldIgnoreKey, useDeck } from './useDeck'

/**
 * 答辩幻灯片。地址栏带 ?presenter 时是讲稿窗口，否则是投影窗口。
 *
 * 鼠标：单击空白处下一步，右键上一步；点在按钮、标签页、链接上不翻页。
 * 按键：→ 空格 PageDown 下一步；← PageUp 上一步；Home 封面；End 致谢页；
 * G 总览（提问时跳备用页）；F 全屏；T 切换深浅色；B 显示或隐藏计时条；P 打开讲稿窗口；? 按键说明。
 */
const presenter = new URLSearchParams(window.location.search).has('presenter')
const deck = useDeck()

/** 正文讲完加演示一共 7 分钟。 */
const TALK_SECONDS = 7 * 60

const showOverview = ref(false)
const showHelp = ref(false)
const showBar = ref(true)

const progress = computed(() => Math.min(1, deck.elapsed.value / TALK_SECONDS))
const overtime = computed(() => deck.elapsed.value > TALK_SECONDS)
const mainSlides = computed(() => slides.slice(0, mainCount).map((slide, index) => ({ slide, index })))
const backupSlides = computed(() => slides.slice(mainCount).map((slide, index) => ({ slide, index: index + mainCount })))

function pick(index: number) {
  deck.go({ slide: index, step: 0 })
  showOverview.value = false
}

function toggleFullscreen() {
  if (document.fullscreenElement) void document.exitFullscreen()
  else void document.documentElement.requestFullscreen?.()
}

function openPresenter() {
  const url = `${window.location.pathname}?presenter${window.location.hash}`
  window.open(url, 'wenqu-presenter', 'width=1280,height=760')
}

function onKey(event: KeyboardEvent) {
  if (shouldIgnoreKey(event)) return
  const key = event.key
  if (['ArrowRight', 'ArrowDown', 'PageDown', ' ', 'Enter'].includes(key)) deck.next()
  else if (['ArrowLeft', 'ArrowUp', 'PageUp', 'Backspace'].includes(key)) deck.prev()
  else if (key === 'Home') deck.first()
  else if (key === 'End') deck.lastMain()
  else if (key === 'g' || key === 'G') showOverview.value = true
  else if (key === 'f' || key === 'F') toggleFullscreen()
  else if (key === 't' || key === 'T') setTheme(nextChoice(themeChoice.value))
  else if (key === 'b' || key === 'B') showBar.value = !showBar.value
  else if ((key === 'p' || key === 'P') && !presenter) openPresenter()
  else if (key === '?') showHelp.value = true
  else return
  event.preventDefault()
}

/** 点在按钮、标签页、链接这类可操作的东西上，或者正在选文字时，不当作翻页。 */
function isPlainClick(event: MouseEvent) {
  const target = event.target as HTMLElement | null
  if (target?.closest('button, a, input, select, textarea, label, [role="tab"], [role="button"]')) return false
  return !window.getSelection()?.toString()
}

/** 左键单击空白处下一步，右键上一步（不弹出浏览器菜单）。 */
function onStageClick(event: MouseEvent) {
  if (event.button === 0 && isPlainClick(event)) deck.next()
}

function onStageContextMenu(event: MouseEvent) {
  if (!isPlainClick(event)) return
  event.preventDefault()
  deck.prev()
}

onMounted(() => window.addEventListener('keydown', onKey))
onBeforeUnmount(() => window.removeEventListener('keydown', onKey))

const keys: [string, string][] = [
  ['→ 空格 PageDown', '下一步'],
  ['← PageUp', '上一步'],
  ['单击空白处 / 右键', '下一步 / 上一步'],
  ['Home / End', '封面 / 致谢页'],
  ['G', '总览，提问时跳到备用页'],
  ['F', '全屏'],
  ['T', '切换深浅色'],
  ['B', '显示或隐藏计时条'],
  ['P', '打开讲稿窗口（备注、计时、下一页）'],
]
</script>

<template>
  <PresenterView v-if="presenter" :deck="deck" :talk-seconds="TALK_SECONDS" @overview="showOverview = true" />

  <div v-else class="audience" @click="onStageClick" @contextmenu="onStageContextMenu">
    <SlideStage
      :slide="deck.slide.value"
      :step="deck.at.value.step"
      :number="deck.at.value.slide < mainCount ? deck.at.value.slide + 1 : undefined"
      :total="mainCount"
      @step="deck.setStep"
      @goto="deck.goToId"
    />

    <div v-if="showBar && deck.startedAt.value !== null" class="timebar" :class="{ 'is-over': overtime }" aria-hidden="true">
      <span :style="{ transform: `scaleX(${progress})` }" />
    </div>

    <nav class="controls sans" aria-label="翻页">
      <button type="button" class="ctl" aria-label="上一步" @click="deck.prev()">‹</button>
      <button type="button" class="ctl ctl--wide mono" aria-label="打开总览" @click="showOverview = true">
        {{ deck.at.value.slide + 1 }} / {{ slides.length }}
      </button>
      <button type="button" class="ctl" aria-label="下一步" @click="deck.next()">›</button>
      <button type="button" class="ctl ctl--wide" @click="showHelp = true">按键</button>
    </nav>
  </div>

  <UiDialog v-model="showOverview" title="总览" width="68rem">
    <div class="overview">
      <ol class="grid">
        <li v-for="{ slide, index } in mainSlides" :key="slide.id">
          <button type="button" class="card raised liftable" :class="{ 'is-current': index === deck.at.value.slide }" @click="pick(index)">
            <span class="num mono">{{ String(index + 1).padStart(2, '0') }}</span>
            <span class="name">{{ slide.title }}</span>
            <span class="meta">{{ slide.kicker ?? '' }}</span>
          </button>
        </li>
      </ol>
      <h3 class="group">备用页 · 提问时用</h3>
      <ol class="grid">
        <li v-for="{ slide, index } in backupSlides" :key="slide.id">
          <button type="button" class="card raised liftable" :class="{ 'is-current': index === deck.at.value.slide }" @click="pick(index)">
            <span class="num mono">B{{ index - mainCount + 1 }}</span>
            <span class="name">{{ slide.title }}</span>
            <span class="meta">{{ slide.kicker ?? '' }}</span>
          </button>
        </li>
      </ol>
    </div>
  </UiDialog>

  <UiDialog v-model="showHelp" title="按键" width="30rem">
    <dl class="keys">
      <template v-for="[key, what] in keys" :key="key">
        <dt class="mono">{{ key }}</dt>
        <dd>{{ what }}</dd>
      </template>
    </dl>
    <p class="theme-now">当前主题：{{ themeLabels[themeChoice] }}。计时从离开封面开始，{{ formatClock(TALK_SECONDS) }} 为止。</p>
  </UiDialog>
</template>

<style scoped>
.audience {
  position: fixed;
  inset: 0;
}

/* 计时条：贴着底边的一条细线，讲到 7 分钟填满，超时变成警告色。 */
.timebar {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  height: 3px;
  background: var(--line-soft);
}

.timebar span {
  display: block;
  height: 100%;
  background: var(--clay);
  transform-origin: left;
  transition: transform var(--dur-slow) var(--ease-in-out);
}

.timebar.is-over span {
  background: var(--warning);
}

/* 翻页按钮平时几乎看不见，鼠标移过去才显出来，不打扰投影画面。 */
.controls {
  position: absolute;
  right: 16px;
  bottom: 14px;
  display: flex;
  gap: 4px;
  opacity: 0;
  transition: opacity var(--dur) var(--ease-out);
}

.controls:hover,
.controls:focus-within {
  opacity: 1;
}

.ctl {
  min-width: 36px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font-size: var(--text-sm);
  cursor: pointer;
}

.ctl:hover {
  background: var(--secondary);
}

.overview {
  display: grid;
  gap: var(--space-4);
}

.grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(14rem, 1fr));
  gap: var(--space-3);
  margin: 0;
  padding: 0;
  list-style: none;
}

.card {
  display: grid;
  gap: 2px;
  width: 100%;
  padding: var(--space-3) var(--space-4);
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}

.card.is-current {
  border-color: var(--clay);
}

.num {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.name {
  font-family: var(--font-serif);
  font-size: var(--text-body);
}

.meta {
  min-height: 1.4em;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.group {
  font-size: var(--text-sm);
  color: var(--ink-muted);
}

.keys {
  display: grid;
  grid-template-columns: auto 1fr;
  gap: var(--space-2) var(--space-5);
  margin: 0;
}

.keys dd {
  margin: 0;
}

.theme-now {
  margin-top: var(--space-4);
  font-size: var(--text-sm);
  color: var(--ink-muted);
}
</style>
