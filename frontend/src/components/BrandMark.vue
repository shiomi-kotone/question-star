<script setup lang="ts">
withDefaults(defineProps<{ size?: number }>(), { size: 26 })
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 26 26" fill="none" aria-hidden="true">
    <circle cx="13" cy="13" r="12" fill="var(--ink)" />
    <path
      d="M6 11c2.3-2 4.7-2 7 0s4.7 2 7 0M6 16c2.3-2 4.7-2 7 0s4.7 2 7 0"
      stroke="var(--on-primary)"
      stroke-width="1.6"
      stroke-linecap="round"
    />
  </svg>
</template>
