<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import type { SlideDef } from './slides'

/**
 * 把一页幻灯片按 1600×900 排版，再整体缩放到容器里，四周留出纸面色。
 * 投影窗口和讲稿窗口的预览都用它，所以两边看到的版式完全一样。
 */
const props = withDefaults(
  defineProps<{
    slide: SlideDef
    step: number
    /** 页码，从 1 开始；不传时不显示。 */
    number?: number
    total?: number
    /** 预览缩略图不响应点击。 */
    interactive?: boolean
  }>(),
  { interactive: true },
)
const emit = defineEmits<{ step: [step: number]; goto: [id: string] }>()

const WIDTH = 1600
const HEIGHT = 900
const host = ref<HTMLElement | null>(null)
const scale = ref(1)
let observer: ResizeObserver | undefined

function fit() {
  const box = host.value?.getBoundingClientRect()
  if (box && box.width > 0 && box.height > 0) scale.value = Math.min(box.width / WIDTH, box.height / HEIGHT)
}

onMounted(() => {
  fit()
  observer = new ResizeObserver(fit)
  if (host.value) observer.observe(host.value)
})
onBeforeUnmount(() => observer?.disconnect())
</script>

<template>
  <div ref="host" class="stage-host">
    <div
      class="stage deck-type"
      :class="{ 'is-preview': !props.interactive }"
      :style="{ transform: `translate(-50%, -50%) scale(${scale})` }"
      :inert="!props.interactive || undefined"
    >
      <template v-if="slide.bare">
        <component :is="slide.component" v-bind="slide.props" :step="step" @step="emit('step', $event)" @goto="emit('goto', $event)" />
      </template>
      <div v-else class="frame">
        <header class="head">
          <p v-if="slide.kicker" class="deck-kicker">{{ slide.kicker }}</p>
          <h1 class="deck-title">{{ slide.title }}</h1>
        </header>
        <main class="body">
          <component :is="slide.component" v-bind="slide.props" :step="step" @step="emit('step', $event)" @goto="emit('goto', $event)" />
        </main>
        <footer class="foot deck-note">
          <span class="brand">
            <svg width="22" height="22" viewBox="0 0 48 48" fill="none" aria-hidden="true">
              <circle cx="24" cy="24" r="7" class="ring" />
              <circle cx="24" cy="24" r="14" class="ring ring--2" />
              <circle cx="24" cy="24" r="2.5" class="dot" />
            </svg>
            问渠 · UML 建模
          </span>
          <span v-if="number" class="deck-mono">{{ String(number).padStart(2, '0') }}<template v-if="total"> / {{ String(total).padStart(2, '0') }}</template></span>
        </footer>
      </div>
    </div>
  </div>
</template>

<style scoped>
.stage-host {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: var(--bg);
}

.stage {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 1600px;
  height: 900px;
  overflow: hidden;
  background: var(--bg);
  color: var(--ink);
  transform-origin: center;
}

.frame {
  display: grid;
  grid-template-rows: auto 1fr auto;
  height: 100%;
  padding: 64px 88px 36px;
}

.head {
  display: grid;
  gap: 6px;
  padding-bottom: 28px;
}

.body {
  min-height: 0;
}

.foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-top: 20px;
  border-top: 1px solid var(--line);
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.ring {
  stroke: var(--clay);
  stroke-width: 2.5;
}

.ring--2 {
  opacity: 0.5;
}

.dot {
  fill: var(--clay);
}
</style>
