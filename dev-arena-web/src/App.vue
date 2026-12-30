<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { Menu, Moon, PanelLeft, Sun, X } from '@lucide/vue'
import { ElDrawer } from 'element-plus'
import { pageTitle, navigation } from './router'
import { arenaMark, bundledDemo, environmentLabel } from './content'
import { useCatalog } from './stores/catalog'
import { usePreferences } from './stores/preferences'
import ArenaWordmark from './components/ArenaWordmark.vue'
import SidebarNav from './components/SidebarNav.vue'
import WorkspaceSettings from './components/WorkspaceSettings.vue'

const route = useRoute()
const catalog = useCatalog()
const prefs = usePreferences()
const mobileOpen = ref(false)
const settingsOpen = ref(false)
const status = computed(() => (catalog.checking ? '连接中' : catalog.online ? '服务已连接' : '离线预览'))
const statusLabel = computed(() =>
  bundledDemo && catalog.online && !catalog.checking ? environmentLabel : status.value,
)
const parent = computed(() => {
  if (route.name === 'detail') return 'scenarios'
  if (route.name === 'project') return 'projects'
})
const section = computed(
  () =>
    navigation.find((group) => group.links.some((item) => item.name === route.name))?.title ?? '工作台',
)
const mobile = window.matchMedia('(max-width: 820px)')

watch(
  () => prefs.theme,
  (theme) => document.documentElement.classList.toggle('dark', theme === 'dark'),
  { immediate: true },
)
watch(
  () => route.path,
  () => {
    mobileOpen.value = false
  },
)
function closeMenu() {
  mobileOpen.value = false
}
function settings() {
  closeMenu()
  settingsOpen.value = true
}
onMounted(() => {
  void catalog.refresh()
  mobile.addEventListener('change', closeMenu)
})
onUnmounted(() => mobile.removeEventListener('change', closeMenu))
</script>

<template>
  <a class="skip-link" href="#content">跳到主要内容</a>
  <div class="app-shell" :class="{ collapsed: prefs.collapsed }">
    <aside class="sidebar">
      <SidebarNav :compact="prefs.collapsed" @settings="settings" />
    </aside>
    <div class="workspace">
      <header class="topbar" aria-label="顶部工具栏">
        <div class="breadcrumbs">
          <button
            class="icon-btn toggle-sidebar"
            :aria-label="prefs.collapsed ? '展开侧栏' : '收起侧栏'"
            :title="prefs.collapsed ? '展开侧栏' : '收起侧栏'"
            @click="prefs.collapsed = !prefs.collapsed"
          >
            <PanelLeft :size="19" />
          </button>
          <button
            class="icon-btn toggle-mobile"
            aria-label="打开导航"
            :aria-expanded="mobileOpen"
            @click="mobileOpen = true"
          >
            <Menu :size="21" />
          </button>
          <RouterLink class="mobile-brand" to="/scenarios" aria-label="DevArena 场景大厅">
            <img :src="arenaMark" width="26" height="26" alt="" />
            <ArenaWordmark />
          </RouterLink>
          <RouterLink v-if="parent" :to="{ name: parent }" class="crumb-parent">{{
            pageTitle(parent)
          }}</RouterLink>
          <span v-else class="crumb-parent">{{ section }}</span>
          <span class="crumb-arrow" aria-hidden="true">/</span>
          <span class="crumb-active">{{ pageTitle(route.name, route.query.view) }}</span>
        </div>
        <div class="top-actions">
          <button
            class="status-button"
            :data-status="catalog.checking ? 'checking' : catalog.online ? 'online' : 'offline'"
            :aria-label="statusLabel + '，查看服务状态'"
            :title="bundledDemo ? environmentLabel + ' · ' + status : '查看服务状态'"
            @click="settings"
          >
            <span class="status-dot"></span><span aria-live="polite">{{ statusLabel }}</span>
          </button>
          <span class="short-divider"></span>
          <button
            class="icon-btn"
            :aria-label="prefs.theme === 'dark' ? '切换浅色' : '切换深色'"
            :title="prefs.theme === 'dark' ? '切换浅色' : '切换深色'"
            @click="prefs.theme = prefs.theme === 'dark' ? 'light' : 'dark'"
          >
            <Sun v-if="prefs.theme === 'dark'" :size="19" /><Moon v-else :size="19" />
          </button>
          <button class="profile-btn" aria-label="本地学员，打开设置" title="本地学员" @click="settings">
            <span aria-hidden="true">D</span>
          </button>
        </div>
      </header>
      <main id="content" class="content" tabindex="-1">
        <RouterView :key="route.path" />
      </main>
    </div>
  </div>
  <ElDrawer
    v-model="mobileOpen"
    direction="ltr"
    size="min(286px, 86vw)"
    title="导航"
    :with-header="false"
    class="mobile-drawer"
    destroy-on-close
  >
    <button class="icon-btn close-menu" aria-label="关闭导航" @click="closeMenu">
      <X :size="20" />
    </button>
    <SidebarNav @close="closeMenu" @settings="settings" />
  </ElDrawer>
  <section>
    <WorkspaceSettings v-model="settingsOpen" />
  </section>
</template>

<style src="./styles/shell.css"></style>
