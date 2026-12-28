import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { readPublicScenarios } from './scripts/scenarios.ts'

const localPath = (file: string) => fileURLToPath(new URL(file, import.meta.url))
const version = JSON.parse(readFileSync(localPath('./package.json'), 'utf8')).version
const port = Number(process.env.DEVARENA_BACKEND_PORT || 8080)
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('DEVARENA_BACKEND_PORT 不合法')

export default defineConfig({
  plugins: [vue()],
  cacheDir: process.env.DEVARENA_E2E === '1' ? 'node_modules/.vite-e2e' : 'node_modules/.vite',
  define: {
    __APP_VERSION__: JSON.stringify(version),
    __PUBLIC_SCENARIOS__: JSON.stringify(readPublicScenarios(localPath('../dev-arena-scenarios'))),
  },
  server: {
    port: 5173,
    strictPort: true,
    fs: {
      allow: [localPath('.'), localPath('../dev-arena-examples/web-client/chat.mjs')],
    },
    proxy: {
      '/api/v1/': { target: 'http://127.0.0.1:' + port },
    },
  },
  preview: { port: 4173, strictPort: true },
})
