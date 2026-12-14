import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import path from 'path'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
    },
  },
  build: {
    // Một file CSS chung: thứ tự quy tắc giữ như cũ dù mã trang được tách gói.
    cssCodeSplit: false,
  },
  server: {
    port: 5173,
    proxy: {
      // Chi chuyen tiep /api sang Spring Boot Backend (cung nguon /api/*).
      // Cac route /auth/verify-email va /auth/reset-password thuoc ve React SPA.
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: false,
        xfwd: true,
      },
    },
  },
})
