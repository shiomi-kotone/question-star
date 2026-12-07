import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [vue()],
  // 支持的浏览器（NFR-05）：Chrome、Edge 111 以上，Safari（含 iOS）16.4 以上，Firefox 121 以上。
  // 下限来自用到的特性：正则后行断言（Safari 16.4）、CSS color-mix（Chrome 111）、:has()（Firefox 121，只用于装饰）。
  build: {
    target: ['chrome111', 'edge111', 'safari16.4', 'firefox121'],
    // 第二个入口是答辩幻灯片，开发时访问 /presentation.html。
    rollupOptions: {
      input: {
        main: fileURLToPath(new URL('./index.html', import.meta.url)),
        presentation: fileURLToPath(new URL('./presentation.html', import.meta.url)),
      },
    },
  },
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: process.env.WENQU_API ?? 'http://127.0.0.1:8088',
        changeOrigin: true,
      },
    },
  },
  test: {
    include: ['src/**/*.spec.ts'],
  },
})
