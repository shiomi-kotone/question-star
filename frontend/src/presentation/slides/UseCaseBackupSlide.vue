<script setup lang="ts">
defineProps<{ step: number }>()

/**
 * 实验报告的用例编号（UC01～UC11）和 docs/领域模型.md 的系统用例编号（UC1～UC23）对照。
 * 实验只画两条主线用到的用例，系统文档还包括团队、管理员、外部系统等用例。
 */
const rows = [
  { lab: 'UC01', name: '创建与编辑草稿', system: 'UC1 设计问卷、UC2 配置逻辑和流程', actor: '研究者' },
  { lab: 'UC02', name: 'AI 辅助起草', system: 'UC13 AI 生成问卷', actor: '研究者、模型服务' },
  { lab: 'UC03', name: '编译检查', system: 'UC3 检查问卷', actor: '研究者；也被 UC04 包含' },
  { lab: 'UC04', name: '发布问卷', system: 'UC4 发布问卷', actor: '研究者', key: true },
  { lab: 'UC05', name: '管理投放', system: 'UC5 创建投放', actor: '研究者' },
  { lab: 'UC06', name: '查看分析与导出', system: 'UC11 分析数据、UC12 导出和分享报告', actor: '研究者' },
  { lab: 'UC07', name: '打开问卷并开始作答', system: 'UC7 填写问卷、UC8 校验访问权限', actor: '填写者' },
  { lab: 'UC08', name: '保存作答进度', system: 'UC7 填写问卷的一部分', actor: '填写者' },
  { lab: 'UC09', name: '校验并提交答卷', system: 'UC9 校验并提交答卷', actor: '填写者', key: true },
  { lab: 'UC10', name: '确认发布风险', system: 'UC4 发布问卷中的警告确认', actor: '扩展 UC04' },
  { lab: 'UC11', name: '重放路径并校验答案', system: 'UC9 中的服务端校验', actor: '被 UC09 包含' },
]
</script>

<template>
  <div class="page">
    <table class="table">
      <thead>
        <tr>
          <th>实验编号</th>
          <th>用例</th>
          <th>参与者或关系</th>
          <th>系统文档里的用例</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.lab" :class="{ 'is-key': row.key }">
          <td class="deck-mono num">{{ row.lab }}</td>
          <td class="name">{{ row.name }}</td>
          <td class="muted">{{ row.actor }}</td>
          <td class="muted">{{ row.system }}</td>
        </tr>
      </tbody>
    </table>
    <p class="deck-note">实验只画两条主线用到的 11 个用例；系统文档共 23 个，另有团队管理、系统配置、外部接入等。</p>
  </div>
</template>

<style scoped>
.page {
  display: grid;
  grid-template-rows: minmax(0, 1fr) auto;
  gap: 14px;
  height: 100%;
}

.table {
  align-self: start;
  width: 100%;
  border-collapse: collapse;
  font-family: var(--font-sans);
  font-size: 19px;
}

.table th {
  padding: 0 16px 10px 0;
  border-bottom: 1px solid var(--line-ink);
  color: var(--ink-muted);
  font-size: var(--deck-note);
  font-weight: 500;
  text-align: left;
}

.table td {
  padding: 6px 16px 6px 0;
  border-bottom: 1px solid var(--line);
}

.num {
  width: 7em;
  font-size: 18px;
}

.name {
  font-family: var(--font-serif);
}

.muted {
  color: var(--ink-soft);
}

tr.is-key .num,
tr.is-key .name {
  color: var(--primary-strong);
}
</style>
