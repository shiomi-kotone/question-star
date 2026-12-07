<script setup lang="ts">
defineProps<{ step: number }>()

/**
 * 备用页：状态转换的依据。
 * 问卷是 SurveyLifecycle.TRANSITIONS 的转换表（行是当前状态，列是操作，格子里是下一个状态，空格表示不允许）。
 * 答卷的转换分散在 FillService、ResponseService、ReceiptService，按条列出。
 */
const actions = ['发布', '暂停', '恢复', '结束', '重新开放', '归档', '取消归档']
const matrix: { state: string; next: (string | null)[] }[] = [
  { state: '草稿', next: ['收集中', null, null, null, null, null, null] },
  { state: '收集中', next: ['收集中', '已暂停', null, '已结束', null, null, null] },
  { state: '已暂停', next: ['已暂停', null, '收集中', '已结束', null, null, null] },
  { state: '已结束', next: ['已结束', null, null, null, '收集中', '已归档', null] },
  { state: '已归档', next: [null, null, null, null, null, null, '已结束'] },
]

const responses = [
  { from: '进行中', event: '暂存，或校验未通过', to: '进行中', code: 'FillService' },
  { from: '进行中', event: '提交 [无质量标记]', to: '已提交', code: 'FillService.submit' },
  { from: '进行中', event: '提交 [有质量标记]', to: '可疑', code: 'FillService.submit' },
  { from: '进行中', event: '拒绝同意或配额筛除', to: '已放弃', code: 'FillService' },
  { from: '已提交、可疑', event: '标记无效', to: '无效', code: 'ResponseService' },
  { from: '无效', event: '恢复', to: '按质量标记回到原类别', code: 'ResponseService' },
  { from: '已提交、可疑、无效', event: '凭有效回执撤回', to: '已撤回', code: 'ReceiptService' },
]
</script>

<template>
  <div class="page">
    <section>
      <p class="deck-kicker">问卷 · SurveyLifecycle.TRANSITIONS</p>
      <table class="table matrix">
        <thead>
          <tr>
            <th>当前状态</th>
            <th v-for="action in actions" :key="action">{{ action }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in matrix" :key="row.state">
            <td class="state">{{ row.state }}</td>
            <td v-for="(next, index) in row.next" :key="index" :class="{ same: next === row.state, empty: !next }">{{ next ?? '—' }}</td>
          </tr>
        </tbody>
      </table>
      <p class="deck-note">橙色格子：再次发布，状态不变但生成新快照。</p>
    </section>

    <section>
      <p class="deck-kicker">答卷</p>
      <table class="table">
        <tbody>
          <tr v-for="(row, index) in responses" :key="index">
            <td>{{ row.from }}</td>
            <td class="event">{{ row.event }}</td>
            <td>→ {{ row.to }}</td>
            <td class="code deck-mono">{{ row.code }}</td>
          </tr>
        </tbody>
      </table>
    </section>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  grid-template-columns: 0.9fr 1.1fr;
  gap: 48px;
  height: 100%;
}

section {
  display: grid;
  align-content: start;
  gap: 14px;
}

.table {
  width: 100%;
  border-collapse: collapse;
  font-family: var(--font-sans);
  font-size: 18px;
}

.table th {
  padding: 0 8px 10px 0;
  border-bottom: 1px solid var(--line-ink);
  color: var(--ink-muted);
  font-size: 16px;
  font-weight: 500;
  text-align: left;
}

.table td {
  padding: 12px 8px 12px 0;
  border-bottom: 1px solid var(--line);
  vertical-align: baseline;
}

.matrix td {
  text-align: left;
}

.state {
  font-family: var(--font-serif);
  font-weight: 500;
}

.same {
  color: var(--primary-strong);
  font-weight: 600;
}

.empty {
  color: var(--line-ink);
  opacity: 0.35;
}

.event {
  color: var(--ink-soft);
  white-space: nowrap;
}

td:first-child {
  white-space: nowrap;
}

.code {
  color: var(--ink-muted);
  font-size: 15px;
}
</style>
