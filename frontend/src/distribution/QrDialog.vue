<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { Distribution } from '@/api/distributions'
import UiDialog from '@/components/ui/UiDialog.vue'
import { drawQr, qrColors, qrFileName, qrMatrix } from './qr'

/** DST-03：填写链接的二维码。在浏览器里生成，下载时用更大的格子重画一张 PNG。 */
const props = defineProps<{ distribution: Distribution | null; surveyTitle: string }>()
const open = defineModel<boolean>({ default: false })

const canvas = ref<HTMLCanvasElement | null>(null)
const failure = ref('')
const url = computed(() => (props.distribution ? `${location.origin}/f/${props.distribution.code}` : ''))

function colors() {
  const style = getComputedStyle(document.documentElement)
  return qrColors(style.getPropertyValue('--ink').trim(), style.getPropertyValue('--surface-raised').trim())
}

async function render() {
  failure.value = ''
  await nextTick()
  if (!canvas.value || !url.value) return
  try {
    drawQr(canvas.value, qrMatrix(url.value), 6, colors())
  } catch {
    failure.value = '二维码生成失败，请直接复制链接。'
  }
}

watch([open, url], ([isOpen]) => {
  if (isOpen) void render()
})

function download() {
  if (!props.distribution || !url.value) return
  const big = document.createElement('canvas')
  drawQr(big, qrMatrix(url.value), 16, colors())
  big.toBlob((blob) => {
    if (!blob || !props.distribution) {
      failure.value = '浏览器不支持导出图片，可以右键二维码另存为。'
      return
    }
    const link = document.createElement('a')
    link.href = URL.createObjectURL(blob)
    link.download = qrFileName(props.surveyTitle, props.distribution.name, props.distribution.code)
    link.click()
    setTimeout(() => URL.revokeObjectURL(link.href), 1000)
  }, 'image/png')
}
</script>

<template>
  <UiDialog v-model="open" :title="distribution ? `二维码 · ${distribution.name}` : '二维码'" width="24rem">
    <div class="qr sans">
      <canvas ref="canvas" class="code" role="img" :aria-label="`填写链接 ${url} 的二维码`" />
      <p class="mono url">{{ url }}</p>
      <p v-if="failure" class="failure" role="alert">{{ failure }}</p>
      <p class="hint">扫码打开的是同一个链接，起止时间、上限、密码等规则同样生效。</p>
    </div>
    <template #footer>
      <button type="button" class="button button--ghost" @click="open = false">关闭</button>
      <button type="button" class="button button--ink" data-autofocus @click="download">下载 PNG</button>
    </template>
  </UiDialog>
</template>

<style scoped>
.qr {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--space-3);
}

.code {
  width: 15rem;
  max-width: 100%;
  height: auto;
  image-rendering: pixelated;
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
}

.url {
  max-width: 100%;
  font-size: var(--text-xs);
  color: var(--ink-muted);
  overflow-wrap: anywhere;
  text-align: center;
}

.failure {
  font-size: var(--text-sm);
  color: var(--danger);
}

.hint {
  font-size: var(--text-xs);
  color: var(--ink-muted);
}
</style>
