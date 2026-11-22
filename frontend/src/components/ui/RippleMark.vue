<script setup lang="ts">
/**
 * 水波纹：从一个源头向外扩散并淡出的同心圆，呼应“问渠”的 logo。
 * loop 用于加载中，once 用于成功提示（想重播时换一个 key），
 * static 只当品牌记号，显示静止的同心圆（例如空状态）。
 * 系统要求减少动态效果时也显示静止的同心圆。
 */
withDefaults(
  defineProps<{
    size?: number
    mode?: 'loop' | 'once' | 'static'
    /** 给读屏用的说明，例如“加载中”。不传时只作装饰。 */
    label?: string
  }>(),
  { size: 32, mode: 'loop' },
)

/** 每一圈静止时的半径，以及扩散到最外圈需要放大的倍数。 */
const rings = [7, 14, 21].map((radius, index) => ({ radius, grow: 21 / radius, index }))
</script>

<template>
  <svg
    class="ripple"
    :data-mode="mode"
    :width="size"
    :height="size"
    viewBox="0 0 48 48"
    fill="none"
    :role="label ? 'img' : undefined"
    :aria-label="label"
    :aria-hidden="label ? undefined : 'true'"
  >
    <circle
      v-for="ring in rings"
      :key="ring.radius"
      class="ring"
      cx="24"
      cy="24"
      :r="ring.radius"
      :style="{ '--grow': ring.grow, '--order': ring.index }"
    />
    <circle class="source" cx="24" cy="24" r="2.5" />
  </svg>
</template>

<style scoped>
.ripple {
  /* 一圈从出现到淡出的时间。 */
  --ripple-dur: var(--dur-ambient);

  display: inline-block;
  flex: none;
  overflow: visible;
  vertical-align: middle;
}

.source {
  fill: var(--clay);
}

/* 没有动画时的样子就是静止的同心圆：越往外越淡。 */
.ring {
  stroke: var(--clay);
  stroke-width: 1.5;
  vector-effect: non-scaling-stroke;
  opacity: calc(0.9 - var(--order) * 0.3);
  transform-box: fill-box;
  transform-origin: center;
  animation: ripple-spread var(--ripple-dur) var(--ease-out) calc(var(--ripple-dur) / 3 * var(--order)) infinite both;
}

.ripple[data-mode='once'] .ring {
  animation-iteration-count: 1;
}

.ripple[data-mode='static'] .ring {
  animation: none;
}

@keyframes ripple-spread {
  from {
    opacity: 0.9;
    transform: scale(0.12);
  }

  to {
    opacity: 0;
    transform: scale(var(--grow));
  }
}

@media (prefers-reduced-motion: reduce) {
  .ring {
    animation: none;
  }
}
</style>
