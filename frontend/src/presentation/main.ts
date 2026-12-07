// 答辩幻灯片的入口（frontend/presentation.html）。和系统共用字体、设计变量和公共组件，不加载路由和接口。
import '@fontsource-variable/lora/wght.css'
import '@fontsource-variable/public-sans/wght.css'
import '@fontsource/noto-serif-sc/400.css'
import '@fontsource/noto-serif-sc/500.css'
import '@/styles/tokens.css'
import '@/styles/base.css'
import './deck.css'
import './diagrams/uml.css'

import { createApp } from 'vue'
import { initTheme } from '@/theme'
import DeckApp from './DeckApp.vue'

initTheme()
createApp(DeckApp).mount('#deck')
