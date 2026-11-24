<script setup lang="ts">
// 对应功能：ACC-09 产品首页
import { computed, onMounted, ref } from 'vue'
import type { ApiError } from '@/api/http'
import { fetchHealth, type Health } from '@/api/system'
import BrandMark from '@/components/BrandMark.vue'

const health = ref<Health | null>(null)
const failed = ref(false)

onMounted(async () => {
  try {
    health.value = await fetchHealth()
  } catch (error) {
    failed.value = (error as ApiError).code !== undefined
  }
})

const connection = computed(() => {
  if (failed.value) return { label: '后端未连接', tone: 'danger' }
  if (!health.value) return { label: '正在检查后端', tone: 'muted' }
  if (health.value.status === 'UP') return { label: `后端已连接 · MySQL ${health.value.database.version}`, tone: 'success' }
  return { label: '后端已启动，数据库未连接', tone: 'warning' }
})

const capabilities = [
  { no: '01', title: '问卷编译器', body: '发布前分析所有填写路径，找出到不了的题、死循环和逻辑矛盾。' },
  { no: '02', title: '研究问题对照', body: '每道题都对应研究问题，没有理由的题在发布前就会被提示。' },
  { no: '03', title: '研究级实验设计', body: '知情同意、随机分组和量表计分串成完整流程。' },
  { no: '04', title: '可追溯的结论', body: '数字由统计层计算，每条结论都能回到数据。' },
]
</script>

<template>
  <div class="landing">
    <header class="topbar">
      <RouterLink to="/" class="brand">
        <BrandMark />
        <span>问渠</span>
      </RouterLink>
      <RouterLink to="/app" class="button button--ink">进入工作台</RouterLink>
    </header>

    <main class="main">
      <section class="hero sunken">
        <p class="kicker">问渠那得清如许，为有源头活水来</p>
        <h1>从一个研究问题，<br />到一份可信的结论</h1>
        <p class="lead">面向做研究的学生和课题组。问卷像程序一样接受检查，每条结论都能追到原始数据。</p>
        <div class="actions">
          <RouterLink to="/app" class="button button--primary">开始设计问卷</RouterLink>
          <RouterLink to="/f/demo" class="button button--ghost">体验填写</RouterLink>
        </div>
      </section>

      <section class="grid section" aria-label="核心能力">
        <article v-for="item in capabilities" :key="item.no">
          <div class="heading">
            <span class="tag mono">{{ item.no }}</span>
            <h2>{{ item.title }}</h2>
          </div>
          <p>{{ item.body }}</p>
        </article>
      </section>
    </main>

    <footer class="footer sans">
      <span>问渠 · 软件分析与建模课程项目</span>
      <span :class="['status', `status--${connection.tone}`]">{{ connection.label }}</span>
    </footer>
  </div>
</template>

<style scoped>
.landing {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
}

.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: var(--topbar-height);
  padding: var(--space-2) var(--space-8);
  border-bottom: 1px solid var(--line);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--ink);
  font-size: 18px;
  font-weight: 500;
}

.main {
  width: 100%;
  max-width: var(--content-max);
  margin: 0 auto;
  padding: 0 var(--space-8) var(--space-16);
}

/*
 * 主视觉是下沉的一块桌面，能力介绍是压在它下沿上的分区，形成前后关系。
 * 分区用负的上边距叠上去，定位后阴影落在桌面上。
 */
.hero {
  margin-top: var(--space-8);
  padding: 80px var(--space-6) calc(72px + var(--space-10));
  border-radius: var(--radius-lg);
  text-align: center;
}

.hero h1 {
  margin-top: var(--space-5);
  font-size: clamp(38px, 6vw, 60px);
  line-height: 1.16;
  letter-spacing: -0.02em;
}

.lead {
  max-width: 640px;
  margin: var(--space-6) auto var(--space-8);
  font-size: 18px;
  line-height: 1.8;
  color: var(--ink-muted);
}

.actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: var(--space-3);
}

.grid {
  position: relative;
  z-index: var(--z-panel);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 280px), 1fr));
  margin: calc(var(--space-10) * -1) var(--space-6) 0;
  overflow: hidden;
}

/* 网格细线：每格画右边和下边，最外一圈被分区的边框盖住。 */
.grid article {
  padding: var(--space-6);
  margin: 0 -1px -1px 0;
  border-right: 1px solid var(--line);
  border-bottom: 1px solid var(--line);
}

.heading {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: var(--space-3);
}

.heading h2 {
  font-size: var(--text-h3);
}

.tag {
  padding: 3px 6px;
  font-size: var(--text-xs);
  background: var(--secondary);
  border-radius: var(--radius-sm);
}

.grid p {
  color: var(--ink-muted);
}

.footer {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: var(--space-2);
  margin-top: auto;
  padding: var(--space-6) var(--space-8);
  border-top: 1px solid var(--line);
  font-size: var(--text-label);
  color: var(--ink-muted);
}

@media (max-width: 640px) {
  .topbar,
  .footer {
    padding-right: var(--space-4);
    padding-left: var(--space-4);
  }

  .main {
    padding: 0 var(--space-4) var(--space-12);
  }

  .hero {
    margin-top: var(--space-4);
    padding: 56px var(--space-4) calc(48px + var(--space-10));
  }

  .grid {
    margin-right: var(--space-2);
    margin-left: var(--space-2);
  }
}

.status--success {
  color: var(--success);
}

.status--warning {
  color: var(--warning);
}

.status--danger {
  color: var(--danger);
}
</style>
