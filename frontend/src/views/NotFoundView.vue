<template>
  <main class="not-found">
    <p class="kicker">404</p>
    <h1>这条渠还没有挖到这里</h1>
    <RouterLink to="/" class="button button--ink">回到首页</RouterLink>
  </main>
</template>

<style scoped>
.not-found {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--space-4);
  min-height: 100vh;
  padding: var(--space-6);
  text-align: center;
}

h1 {
  font-size: var(--text-h2);
  line-height: 1.3;
}
</style>
