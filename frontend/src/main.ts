import '@fontsource-variable/lora/wght.css'
import '@fontsource-variable/public-sans/wght.css'
import '@fontsource/noto-serif-sc/400.css'
import '@fontsource/noto-serif-sc/500.css'
import '@/styles/tokens.css'
import '@/styles/fill-themes.css'
import '@/styles/base.css'

import { createPinia } from 'pinia'
import { createApp } from 'vue'
import { onUnauthenticated } from '@/api/http'
import App from '@/App.vue'
import router from '@/router'
import { useAuthStore } from '@/stores/auth'
import { initTheme } from '@/theme'

initTheme()
const pinia = createPinia()
createApp(App).use(pinia).use(router).mount('#app')

// 会话过期或在别处退出后，任何管理接口返回 401 都回到登录页，登录后回到原来的页面（ACC-01）。
onUnauthenticated(() => {
  useAuthStore(pinia).forget()
  const current = router.currentRoute.value
  if (current.matched.some((record) => record.meta.requiresAuth)) void router.push({ path: '/login', query: { next: current.fullPath } })
})
