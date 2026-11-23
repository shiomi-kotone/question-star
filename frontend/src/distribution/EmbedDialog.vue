<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { Distribution } from '@/api/distributions'
import UiDialog from '@/components/ui/UiDialog.vue'
import { embedSnippet, embedUrl, MAX_HEIGHT, MIN_HEIGHT } from './embed'

/** 网页嵌入（DST-15）：把这个链接放进课程网站、博客之类的页面。名单链接要带个人码，不适合嵌入。 */
const props = defineProps<{ distribution: Distribution | null; surveyTitle: string }>()
const open = defineModel<boolean>({ default: false })

const height = ref(720)
const autoHeight = ref(true)
const feedback = ref('')
const origin = location.origin

const snippet = computed(() =>
  props.distribution
    ? embedSnippet({ origin, code: props.distribution.code, title: props.surveyTitle, height: height.value, autoHeight: autoHeight.value })
    : '',
)

watch(open, (isOpen) => {
  if (isOpen) feedback.value = ''
})

async function copy() {
  try {
    await navigator.clipboard.writeText(snippet.value)
    feedback.value = '已复制，粘贴到网页的 HTML 里就行'
  } catch {
    feedback.value = '浏览器不允许自动复制，请选中下面的代码手动复制'
  }
}
</script>

<template>
  <UiDialog v-model="open" :title="distribution ? `嵌入网页 · ${distribution.name}` : '嵌入网页'" width="36rem">
    <div v-if="distribution" class="embed sans">
      <p class="muted">把下面的代码粘贴到其他网站的页面里，问卷会出现在页面中，答卷照常记在这个链接下。嵌入页面去掉了外边距，配色和填写页一样。</p>
      <div class="options">
        <label class="field">
          <span>初始高度（像素）</span>
          <input v-model.number="height" type="number" :min="MIN_HEIGHT" :max="MAX_HEIGHT" step="20" />
        </label>
        <label class="check">
          <input v-model="autoHeight" type="checkbox" />
          <span>
            <strong>自动调整高度</strong>
            <small>附几行脚本，问卷翻页时 iframe 跟着变高变矮，不出现滚动条。有的网站不允许放脚本，可以去掉。</small>
          </span>
        </label>
      </div>
      <textarea class="code mono" readonly rows="8" :value="snippet" aria-label="嵌入代码" @focus="($event.target as HTMLTextAreaElement).select()" />
      <p class="muted small">
        嵌入地址：<span class="mono">{{ embedUrl(origin, distribution.code) }}</span>。答辩演示时，外层页面要能访问到这台电脑的地址，localhost 只在本机有效。
      </p>
      <p class="feedback" aria-live="polite">{{ feedback }}</p>
    </div>
    <template #footer>
      <button type="button" class="button button--ghost" @click="open = false">关闭</button>
      <button type="button" class="button button--ink" data-autofocus @click="copy">复制代码</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.embed {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
  font-size: var(--text-sm);
}

.muted {
  color: var(--ink-muted);
}

.small {
  font-size: var(--text-xs);
  overflow-wrap: anywhere;
}

.options {
  display: flex;
  flex-direction: column;
  gap: var(--space-3);
}

.field {
  display: flex;
  flex-direction: column;
  gap: var(--space-1);
  max-width: 12rem;
  font-weight: 500;
}

.field input {
  height: 40px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  color: var(--ink);
  font: inherit;
  font-weight: 400;
}

.check {
  display: flex;
  align-items: flex-start;
  gap: var(--space-2);
  cursor: pointer;
}

.check input {
  margin-top: 3px;
}

.check span {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

small {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}

.code {
  width: 100%;
  padding: var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-sunken);
  color: var(--ink);
  font-size: var(--text-xs);
  resize: vertical;
}

.feedback {
  min-height: 1.4em;
  color: var(--ink-muted);
}
</style>
