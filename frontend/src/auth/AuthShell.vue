<script setup lang="ts">
import BrandMark from '@/components/BrandMark.vue'
import ThemeToggle from '@/components/ThemeToggle.vue'

/** 登录页和初始化页共用的外框：顶栏只有品牌和主题切换，正文是居中的一张浮起卡片。 */
defineProps<{ title: string; lead?: string }>()
</script>

<template>
  <div class="shell">
    <header class="topbar">
      <RouterLink to="/" class="brand">
        <BrandMark />
        <span>问渠</span>
      </RouterLink>
      <ThemeToggle />
    </header>
    <main class="main">
      <section class="card raised" :aria-labelledby="'auth-title'">
        <h1 id="auth-title">{{ title }}</h1>
        <p v-if="lead" class="lead sans">{{ lead }}</p>
        <slot />
      </section>
      <p class="foot sans"><slot name="foot" /></p>
    </main>
  </div>
</template>

<style scoped>
.shell {
  display: flex;
  flex-direction: column;
  min-height: 100vh;
  background: var(--bg);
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
  display: flex;
  flex: 1;
  flex-direction: column;
  align-items: center;
  gap: var(--space-4);
  padding: var(--space-10) var(--space-4);
}

.card {
  display: flex;
  flex-direction: column;
  gap: var(--space-5);
  width: min(100%, 26rem);
  padding: var(--space-8);
}

h1 {
  font-size: var(--text-h2);
  line-height: 1.3;
}

.lead {
  margin-top: calc(-1 * var(--space-3));
  font-size: var(--text-sm);
  line-height: 1.7;
  color: var(--ink-muted);
}

.foot {
  font-size: var(--text-label);
  color: var(--ink-muted);
}

@media (max-width: 640px) {
  .topbar {
    padding: var(--space-2) var(--space-4);
  }

  .main {
    padding: var(--space-6) var(--space-4);
  }

  .card {
    padding: var(--space-6) var(--space-5);
  }
}
</style>
