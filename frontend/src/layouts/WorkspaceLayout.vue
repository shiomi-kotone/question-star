<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import AccountMenu from '@/auth/AccountMenu.vue'
import BrandMark from '@/components/BrandMark.vue'
import ThemeToggle from '@/components/ThemeToggle.vue'

/** 页面滚动后顶栏出现阴影，表示内容从它下面经过。工作区页面只有整页滚动。 */
const lifted = ref(false)

function onScroll() {
  lifted.value = window.scrollY > 0
}

onMounted(() => {
  window.addEventListener('scroll', onScroll, { passive: true })
  onScroll()
})

onBeforeUnmount(() => window.removeEventListener('scroll', onScroll))
</script>

<template>
  <div class="workspace">
    <header class="topbar" :class="{ 'is-lifted': lifted }">
      <RouterLink to="/" class="brand">
        <BrandMark />
        <span>问渠</span>
      </RouterLink>
      <nav class="sans" aria-label="工作区导航">
        <RouterLink to="/app" exact-active-class="is-active">工作台</RouterLink>
        <RouterLink to="/app/templates" exact-active-class="is-active">模板</RouterLink>
        <RouterLink to="/app/library" exact-active-class="is-active">量表库</RouterLink>
        <RouterLink to="/app/trash" exact-active-class="is-active">回收站</RouterLink>
        <ThemeToggle class="toggle" />
        <AccountMenu class="account" />
      </nav>
    </header>
    <main class="content">
      <RouterView />
    </main>
  </div>
</template>

<style scoped>
/* 吸顶，盖在页面内容之上。 */
.topbar {
  position: sticky;
  top: 0;
  z-index: var(--z-sticky);
  display: flex;
  flex-wrap: wrap;
  align-items: stretch;
  justify-content: space-between;
  gap: var(--space-4);
  min-height: var(--topbar-height);
  padding: var(--space-2) var(--space-8);
  background: var(--bg);
  border-bottom: 1px solid var(--line);
  transition: box-shadow var(--dur) var(--ease-out);
}

.topbar.is-lifted {
  box-shadow: var(--elev-3);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--ink);
  font-size: 18px;
  font-weight: 500;
}

nav {
  display: flex;
  align-items: stretch;
  font-size: var(--text-label);
  font-weight: 500;
}

nav a {
  display: flex;
  align-items: center;
  padding: 0 14px;
  white-space: nowrap;
  color: var(--ink-muted);
  border-bottom: 2px solid transparent;
  transition:
    border-color var(--dur) var(--ease-out),
    color var(--dur-fast) var(--ease-out);
}

nav a:hover {
  color: var(--ink);
}

nav a.is-active {
  color: var(--ink);
  border-bottom-color: var(--clay);
}

.toggle {
  align-self: center;
  margin-left: var(--space-2);
}

.account {
  margin-left: var(--space-2);
}

.content {
  max-width: var(--content-max);
  margin: 0 auto;
  padding: var(--space-10) var(--space-8);
}

@media (max-width: 640px) {
  .topbar {
    padding: var(--space-2) var(--space-4);
  }

  nav a {
    padding: 0 var(--space-2);
  }

  /* 四个链接加主题和账号在 375px 下差几像素放不下：收紧间距，再放不下就换行，不能撑出横向滚动。 */
  nav {
    flex-wrap: wrap;
    row-gap: var(--space-2);
    max-width: 100%;
  }

  .toggle,
  .account {
    margin-left: var(--space-1);
  }

  .content {
    padding: var(--space-6) var(--space-4);
  }
}

@media (max-width: 400px) {
  nav a {
    padding: 0 var(--space-1);
  }
}
</style>
