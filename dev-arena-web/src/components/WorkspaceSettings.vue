<script setup lang="ts">
import { computed } from 'vue'
import { ElDialog } from 'element-plus'
import { Moon, RefreshCw, Sun } from '@lucide/vue'
import { useCatalog } from '../stores/catalog'
import { usePreferences } from '../stores/preferences'
import { apiOrigin } from '../api/http'
import { bundledDemo, composeCommand, javaPractice, version } from '../content'

const visible = defineModel<boolean>({ required: true })
const catalog = useCatalog()
const prefs = usePreferences()
const endpoint = computed(() => {
  try {
    return apiOrigin() + '/api/v1'
  } catch {
    return 'VITE_API_ORIGIN 配置不合法'
  }
})
</script>

<template>
  <ElDialog v-model="visible" title="工作台设置" class="arena-dialog" width="454px" align-center>
    <div class="settings-row">
      <span>界面主题</span>
      <div class="segmented">
        <button :aria-pressed="prefs.theme === 'light'" @click="prefs.theme = 'light'">
          <Sun :size="15" />浅色
        </button>
        <button :aria-pressed="prefs.theme === 'dark'" @click="prefs.theme = 'dark'">
          <Moon :size="15" />深色
        </button>
      </div>
    </div>
    <section class="settings-section">
      <div class="settings-row">
        <h3>后端服务</h3>
        <button class="link-btn" :disabled="catalog.checking" @click="catalog.refresh()">
          <RefreshCw :size="14" :class="{ spin: catalog.checking }" />重新检测
        </button>
      </div>
      <code>{{ endpoint }}</code>
      <p v-if="catalog.checking">正在获取最新场景…</p>
      <p v-else-if="catalog.online">已连接，当前有 {{ catalog.scenarios.length }} 个训练场景。</p>
      <div v-else class="warning-text" role="status">
        {{ catalog.problem?.message }} {{ catalog.problem?.code }}
        <p v-if="bundledDemo">
          在仓库根目录运行 <code>{{ composeCommand }} ps</code> 检查服务，就绪后点「重新检测」。
        </p>
        <p v-else>请启动后端并重新检测。离线时仅展示构建时的公开场景，无法发送消息。</p>
      </div>
    </section>
    <section class="settings-section">
      <h3>本地数据</h3>
      <p v-if="javaPractice">
        Java 实战项目和评审保存在独立的练习库中。重新构建自习室应用会清空临时预约，保留验收历史。
      </p>
      <p v-else-if="bundledDemo">
        项目和评审保存在独立的 Docker 演示库中。停止服务后仍可保留，不会写入开发库。
      </p>
      <p v-if="prefs.persistent">
        收藏、最近访问和界面偏好保存在此浏览器。清除最近访问不会删除服务器上的项目或对话。
      </p>
      <p v-else>当前浏览器限制了本地存储，刷新后可能丢失偏好。</p>
      <button class="link-btn" :disabled="!prefs.recent.length" @click="prefs.recent = []">
        {{ prefs.recent.length ? '清除最近访问' : '暂无访问记录' }}
      </button>
    </section>
    <template #footer>
      <div class="settings-row">
        <span class="muted">DevArena v{{ version }}</span>
        <button class="btn primary" @click="visible = false">完成</button>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped>
.settings-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: var(--ink);
}
.settings-section {
  border-top: 1px solid var(--line);
  margin-top: 20px;
  padding-top: 19px;
}
.settings-section h3 {
  font-size: 14px;
  color: var(--ink);
  font-weight: 600;
}
.settings-section p {
  line-height: 1.7;
  margin: 9px 0;
  color: var(--muted);
}
.settings-section code {
  display: block;
  background: var(--canvas);
  color: var(--ink);
  padding: 9px 12px;
  font-size: 13px;
  border-radius: 7px;
  margin: 10px 0;
  overflow-wrap: anywhere;
}
</style>
