<script setup lang="ts">
defineProps<{ step: number }>()

const features = [
  { name: '知情同意', text: '不同意就直接结束，答案不保存' },
  { name: '随机分组', text: '把填写者随机分到不同实验条件' },
  { name: '研究问题对照', text: '每道题能追溯到它服务的研究问题' },
  { name: '问卷编译器', text: '发布前检查结构和跳转逻辑' },
]

const timeline = [
  { mark: 'v1', text: '研究者发布第一版' },
  { mark: '答', text: '有人打开问卷，开始作答' },
  { mark: 'v2', text: '研究者改了一道题，发布第二版' },
  { mark: '交', text: '这份答卷提交，按 v1 校验和分析' },
]
</script>

<template>
  <div class="intro">
    <div class="left">
      <p class="deck-lead">帮做研究的学生和课题组，把研究问题做成问卷、收集答卷，再做出能追溯的分析。</p>
      <ul class="features">
        <li v-for="item in features" :key="item.name">
          <span class="deck-body fname">{{ item.name }}</span>
          <span class="deck-small">{{ item.text }}</span>
        </li>
      </ul>
    </div>

    <div class="right">
      <div class="deck-hard">
        <p class="deck-kicker">建模抓住的核心问题</p>
        <p class="deck-lead core">问卷会改版，答卷要一直对应作答时的那个版本。</p>
      </div>
      <ol class="timeline">
        <li v-for="(item, index) in timeline" :key="index" :class="{ 'is-key': index === 3 }">
          <span class="mark deck-mono">{{ item.mark }}</span>
          <span class="deck-small">{{ item.text }}</span>
        </li>
      </ol>
      <p class="deck-note">后面七个实验的图，都从不同角度讲这件事。</p>
    </div>
  </div>
</template>

<style scoped>
.intro {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 72px;
  height: 100%;
}

.left,
.right {
  display: grid;
  align-content: start;
  gap: 36px;
}

.features {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 28px 32px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.features li {
  display: grid;
  gap: 4px;
  padding-top: 14px;
  border-top: 1px solid var(--line);
}

.fname {
  font-weight: 500;
}

.core {
  margin-top: 8px;
}

.timeline {
  display: grid;
  gap: 14px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.timeline li {
  display: flex;
  align-items: center;
  gap: 18px;
}

.mark {
  display: grid;
  place-items: center;
  width: 48px;
  height: 36px;
  border: 1px solid var(--line);
  border-radius: var(--radius-sm);
  background: var(--surface);
  font-size: var(--deck-note);
}

.timeline li.is-key .mark {
  border-color: var(--clay);
  background: var(--clay-tint);
  color: var(--primary-strong);
}
</style>
