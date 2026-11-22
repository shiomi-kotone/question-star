import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [vue()],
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
