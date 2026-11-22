<script setup lang="ts">
import { ref, useId } from 'vue'
import { isScrimClick, useOverlay } from './overlay'

/**
 * 从右侧滑入的抽屉。v-model 控制开关，小屏占满宽度。
 * 插槽：title（标题）、默认（内容）、footer（底部操作）。
 */
const props = withDefaults(
  defineProps<{
    title?: string
    /** 既没有标题文字也没有标题插槽时，用它给抽屉命名。 */
    label?: string
    /** 抽屉宽度，任意 CSS 长度；窗口比它窄时占满。 */
    width?: string
    closeOnEsc?: boolean
    closeOnScrim?: boolean
    /** 标题栏右侧的关闭按钮。 */
    showClose?: boolean
  }>(),
  { width: '36rem', closeOnEsc: true, closeOnScrim: true, showClose: true },
)
const open = defineModel<boolean>({ default: false })
const emit = defineEmits<{ close: [] }>()

const titleId = useId()
const scrim = ref<HTMLElement | null>(null)
const panel = ref<HTMLElement | null>(null)
let pressTarget: EventTarget | null = null

function close() {
  open.value = false
  emit('close')
}

function onClick(event: MouseEvent) {
  if (props.closeOnScrim && isScrimClick(scrim.value, pressTarget, event.target)) close()
  pressTarget = null
}

useOverlay(open, { panel, closeOnEsc: () => props.closeOnEsc, close })
</script>

<template>
  <Teleport to="body">
    <Transition name="ui-drawer">
      <div v-if="open" ref="scrim" class="ui-drawer" @mousedown="pressTarget = $event.target" @click="onClick">
        <aside
          ref="panel"
          class="panel sans"
          role="dialog"
          aria-modal="true"
          :aria-labelledby="title || $slots.title ? titleId : undefined"
          :aria-label="title || $slots.title ? undefined : label"
          :style="{ width }"
          tabindex="-1"
        >
          <header v-if="title || $slots.title || showClose" class="head">
            <h2 v-if="title || $slots.title" :id="titleId" class="title">
              <slot name="title">{{ title }}</slot>
            </h2>
            <button v-if="showClose" type="button" class="close" @click="close">关闭</button>
          </header>
          <div class="body">
            <slot />
          </div>
          <div v-if="$slots.footer" class="footer">
            <slot name="footer" />
          </div>
        </aside>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.ui-drawer {
  position: fixed;
  z-index: var(--z-drawer);
  display: flex;
  justify-content: flex-end;
  overflow: hidden;
  background: var(--scrim);
  inset: 0;
}

.panel {
  display: flex;
  flex-direction: column;
  max-width: 100%;
  height: 100%;
  background: var(--surface-raised);
  /* 方向性阴影自带 1px 线，不再加边框。 */
  box-shadow: var(--elev-4-left);
  color: var(--ink);
  font-size: var(--text-sm);
}

.panel:focus {
  outline: none;
}

.head {
  display: flex;
  flex: none;
  align-items: flex-start;
  justify-content: space-between;
  gap: var(--space-4);
  padding: var(--space-5) var(--space-6) var(--space-3);
}

.title {
  min-width: 0;
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.close {
  flex: none;
  height: 32px;
  padding: 0 var(--space-3);
  margin-left: auto;
  background: transparent;
  border: 1px solid var(--line);
  border-radius: var(--radius);
  font-size: var(--text-label);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.close:hover {
  background: var(--secondary);
}

.close:active {
  transform: translateY(1px);
}

.body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-4);
  min-height: 0;
  padding: var(--space-3) var(--space-6) var(--space-6);
  overflow-y: auto;
}

.footer {
  display: flex;
  flex: none;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: var(--space-2);
  padding: var(--space-4) var(--space-6);
  background: var(--surface);
  border-top: 1px solid var(--line);
}

/* 遮罩淡入，面板从右边滑进来。 */
.ui-drawer-enter-active,
.ui-drawer-leave-active {
  transition: background-color var(--dur-slow) var(--ease-out);
}

.ui-drawer-enter-active .panel,
.ui-drawer-leave-active .panel {
  transition: transform var(--dur-slow) var(--ease-out);
}

.ui-drawer-enter-from,
.ui-drawer-leave-to {
  background-color: transparent;
}

.ui-drawer-enter-from .panel,
.ui-drawer-leave-to .panel {
  transform: translateX(100%);
}

@media (max-width: 640px) {
  .panel {
    /* 盖掉行内样式里的宽度，小屏占满。 */
    width: 100% !important;
    border-left: 0;
  }
}
</style>
