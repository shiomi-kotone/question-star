<script setup lang="ts">
defineProps<{ step: number }>()

/** 每张图依据的代码，取自七份实验报告的“代码依据”。 */
const rows = [
  { diagram: '类图、对象图', code: 'SurveyEntities.java · V1__init.sql' },
  { diagram: '序列图、协作图', code: 'SurveyService.publish · FillService.submit' },
  { diagram: '状态图', code: 'SurveyLifecycle · ResponseService · ReceiptService' },
  { diagram: '活动图', code: 'FillService.start · DistributionAccess' },
  { diagram: '部署图', code: 'vite.config.ts · application.yml' },
]
</script>

<template>
  <div class="split">
    <table class="table">
      <thead>
        <tr>
          <th>图</th>
          <th>依据的代码</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.diagram">
          <td class="deck-body">{{ row.diagram }}</td>
          <td class="deck-small deck-mono">{{ row.code }}</td>
        </tr>
      </tbody>
    </table>

    <ul class="deck-points side">
      <li class="is-key">
        <p class="deck-body">类图有自动检查</p>
        <p class="deck-small">ModelConsistencyTest 把文档里的类图和代码、数据库表对照，不一致时测试失败</p>
      </li>
      <li>
        <p class="deck-body">功能能追到用例</p>
        <p class="deck-small">追溯矩阵把功能编号归到用例，由脚本生成</p>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.split {
  display: grid;
  grid-template-columns: 1.4fr 1fr;
  gap: 64px;
  height: 100%;
}

.table {
  align-self: start;
  width: 100%;
  border-collapse: collapse;
}

.table th {
  padding: 0 0 12px;
  border-bottom: 1px solid var(--line-ink);
  color: var(--ink-muted);
  font-family: var(--font-sans);
  font-size: var(--deck-note);
  font-weight: 500;
  text-align: left;
}

.table td {
  padding: 16px 24px 16px 0;
  border-bottom: 1px solid var(--line);
  vertical-align: baseline;
}

.side {
  align-content: start;
}
</style>
