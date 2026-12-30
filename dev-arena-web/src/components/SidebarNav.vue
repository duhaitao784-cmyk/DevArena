<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { Settings, ArrowUpRight, CodeXml } from '@lucide/vue'
import { navigation } from '../router'
import { arenaMark, version, repository } from '../content'
import { usePreferences } from '../stores/preferences'
import ArenaWordmark from './ArenaWordmark.vue'

defineProps<{ compact?: boolean }>()
defineEmits<{ close: []; settings: [] }>()
const route = useRoute()
const current = computed(() => {
  if (route.name === 'detail') return 'scenarios'
  if (route.name === 'project') return 'projects'
  return route.name
})
const prefs = usePreferences()
</script>

<template>
  <div class="side-inner" :class="{ compact }">
    <RouterLink class="wordmark" to="/scenarios" aria-label="DevArena 场景大厅" @click="$emit('close')">
      <img :src="arenaMark" width="34" height="34" alt="" />
      <ArenaWordmark v-if="!compact" />
    </RouterLink>
    <nav class="side-nav" aria-label="主导航">
      <section v-for="group in navigation" :key="group.title" :aria-label="group.title">
        <h2 v-if="!compact">{{ group.title }}</h2>
        <RouterLink
          v-for="item in group.links"
          :key="item.name"
          :to="{ name: item.name }"
          class="nav-link"
          :class="{ selected: current === item.name }"
          :aria-label="compact ? item.label : undefined"
          :title="compact ? item.label : undefined"
          @click="$emit('close')"
        >
          <component :is="item.icon" :size="18" />
          <span v-if="!compact">{{ item.label }}</span>
          <span
            v-if="item.name === 'favorites' && prefs.favorites.length && !compact"
            aria-hidden="true"
            class="nav-count"
            >{{ prefs.favorites.length }}</span
          >
        </RouterLink>
      </section>
    </nav>
    <div class="side-bottom">
      <a
        class="nav-link"
        :href="repository"
        aria-label="GitHub 仓库"
        title="GitHub 仓库"
        target="_blank"
        rel="noreferrer"
      >
        <CodeXml :size="18" /><span v-if="!compact">GitHub 仓库</span>
        <ArrowUpRight v-if="!compact" class="out-icon" :size="15" />
      </a>
      <button
        type="button"
        class="nav-link"
        :aria-label="compact ? '工作台设置' : undefined"
        title="工作台设置"
        @click="$emit('settings')"
      >
        <Settings :size="18" /><span v-if="!compact">工作台设置</span>
        <small v-if="!compact" class="version">v{{ version }}</small>
      </button>
    </div>
  </div>
</template>
