<script setup lang="ts">
import { computed } from 'vue'
import { publishFull, submitFull } from '../diagrams/interactions'
import SequenceDiagram from '../diagrams/SequenceDiagram.vue'

/** 备用页：完整序列图，主流程和备选过程放进同一个 alt 片段。 */
const props = defineProps<{ step: number; which: 'publish' | 'submit' }>()
const spec = computed(() => (props.which === 'publish' ? publishFull : submitFull))
</script>

<template>
  <div class="full">
    <SequenceDiagram :spec="spec" :width="1300" :row="34" />
  </div>
</template>

<style scoped>
.full {
  height: 100%;
  min-height: 0;
}
</style>
