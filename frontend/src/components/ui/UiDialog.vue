<script setup lang="ts">
import { ref, useId } from 'vue'
import { isScrimClick, useOverlay } from './overlay'

/**
 * 居中的弹窗。v-model 控制开关。
 * 插槽：title（标题）、默认（内容）、footer（底部操作）。
 * 想让某个按钮在打开时获得焦点，给它加 data-autofocus；否则焦点落在面板上。
 */
const props = withDefaults(
  defineProps<{
    /** 没有用 title 插槽时显示的标题。 */
    title?: string
    /** 既没有标题文字也没有标题插槽时，用它给弹窗命名。 */
    label?: string
    /** 面板最大宽度，任意 CSS 长度。 */
    width?: string
    closeOnEsc?: boolean
    closeOnScrim?: boolean
  }>(),
  { width: '34rem', closeOnEsc: true, closeOnScrim: true },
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
    <Transition name="ui-dialog">
      <div v-if="open" ref="scrim" class="ui-dialog" @mousedown="pressTarget = $event.target" @click="onClick">
        <div
          ref="panel"
          class="panel sans"
          role="dialog"
          aria-modal="true"
          :aria-labelledby="title || $slots.title ? titleId : undefined"
          :aria-label="title || $slots.title ? undefined : label"
          :style="{ maxWidth: width }"
          tabindex="-1"
        >
          <h2 v-if="title || $slots.title" :id="titleId" class="title">
            <slot name="title">{{ title }}</slot>
          </h2>
          <div class="body">
            <slot />
          </div>
          <div v-if="$slots.footer" class="footer">
            <slot name="footer" />
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.ui-dialog {
  position: fixed;
  z-index: var(--z-dialog);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--space-5);
  background: var(--scrim);
  inset: 0;
}

.panel {
  display: flex;
  flex-direction: column;
  width: 100%;
  max-height: min(80vh, 100%);
  background: var(--surface-raised);
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  box-shadow: var(--elev-4);
  color: var(--ink);
  font-size: var(--text-sm);
}

/* 面板只是焦点的落脚处，不是键盘能停到的控件，不画焦点框。 */
.panel:focus {
  outline: none;
}

.title {
  flex: none;
  padding: var(--space-6) var(--space-6) 0;
  font-family: var(--font-serif);
  font-size: var(--text-h3);
  line-height: 1.4;
}

.body {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: var(--space-3);
  min-height: 0;
  padding: var(--space-6);
  overflow-y: auto;
}

.title + .body {
  padding-top: var(--space-3);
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
  border-radius: 0 0 var(--radius-lg) var(--radius-lg);
}

/* 遮罩淡入，面板在淡入的同时上移到位。 */
.ui-dialog-enter-active,
.ui-dialog-leave-active {
  transition: opacity var(--dur) var(--ease-out);
}

.ui-dialog-enter-active .panel,
.ui-dialog-leave-active .panel {
  transition: transform var(--dur) var(--ease-out);
}

.ui-dialog-enter-from,
.ui-dialog-leave-to {
  opacity: 0;
}

.ui-dialog-enter-from .panel {
  transform: translateY(var(--space-3));
}

.ui-dialog-leave-to .panel {
  transform: translateY(var(--space-1));
}
</style>
