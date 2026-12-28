import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: './tests/e2e',
  workers: 2,
  retries: 0,
  use: {
    baseURL: 'http://127.0.0.1:5187',
    browserName: 'chromium',
    channel: process.platform === 'win32' ? 'msedge' : undefined,
    locale: 'zh-CN',
    reducedMotion: 'reduce',
    screenshot: 'only-on-failure',
    trace: 'retain-on-failure',
  },
  webServer: {
    // 与开发服务器同时运行时，使用独立的依赖缓存和固定测试端口。
    command: 'npm run dev -- --host 127.0.0.1 --port 5187 --strictPort --bypass-lock',
    url: 'http://127.0.0.1:5187',
    env: { VITE_API_ORIGIN: '', DEVARENA_E2E: '1' },
    reuseExistingServer: false,
  },
})
