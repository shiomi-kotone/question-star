<script setup lang="ts">
import { copyText } from '@/platform'
import { computed, onBeforeUnmount, ref } from 'vue'

const props = defineProps<{ code: string }>()

const url = computed(() => `${location.origin}/f/${props.code}`)
const input = ref<HTMLInputElement | null>(null)
const feedback = ref('')
let timer: ReturnType<typeof setTimeout> | null = null

function say(text: string) {
  feedback.value = text
  if (timer !== null) clearTimeout(timer)
  timer = setTimeout(() => (feedback.value = ''), 3000)
}

async function copy() {
  if (await copyText(url.value)) {
    say('已复制')
  } else {
    input.value?.select()
    say('浏览器不允许自动复制，链接已选中，请按 Ctrl+C')
  }
}

onBeforeUnmount(() => {
  if (timer !== null) clearTimeout(timer)
})
</script>

<template>
  <div class="link sans">
    <input ref="input" class="mono" readonly aria-label="填写链接" :value="url" @focus="input?.select()" />
    <div class="buttons">
      <button type="button" class="button button--ink" @click="copy">复制</button>
      <a class="button button--ghost" :href="url" target="_blank" rel="noopener">打开</a>
    </div>
    <p class="feedback" aria-live="polite">{{ feedback }}</p>
  </div>
</template>

<style scoped>
.link {
  display: flex;
  flex-wrap: wrap;
  gap: var(--space-2);
}

input {
  flex: 1 1 16rem;
  min-width: 0;
  height: 40px;
  padding: 0 var(--space-3);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  background: var(--surface-raised);
  font-size: var(--text-label);
}

.buttons {
  display: flex;
  gap: var(--space-2);
}

.feedback {
  flex-basis: 100%;
  min-height: 1.4em;
  font-size: var(--text-xs);
  color: var(--ink-muted);
}
</style>
