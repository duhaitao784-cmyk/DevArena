<script setup lang="ts">
import { Database, FileQuestion, RefreshCw, WifiOff } from '@lucide/vue'
import { computed } from 'vue'
import { useCatalog } from '../stores/catalog'
import { projectsDisabled } from '../api/projects'
import type { ApiError } from '../api/http'
import { repository } from '../content'
import EmptyState from './EmptyState.vue'

const props = defineProps<{ error?: ApiError; page?: boolean }>()
defineEmits<{ retry: [] }>()
const catalog = useCatalog()
const missing = computed(() => props.error?.code === 'PROJECT_NOT_FOUND')
</script>

<template>
  <EmptyState
    v-if="!catalog.online"
    :page="page"
    title="连接后端后查看项目"
    description="项目和访谈记录保存在服务端。离线时可以先浏览场景简介。"
  >
    <template #icon><WifiOff /></template>
    <button class="btn" :disabled="catalog.checking" @click="catalog.refresh()">
      <RefreshCw :size="16" />重新连接
    </button>
  </EmptyState>
  <EmptyState
    v-else-if="projectsDisabled(error)"
    :page="page"
    title="项目管理需要 MySQL"
    description="请先启动数据库，用 demo,mysql 启动后端，再重新检测。只想试问一句，可以直接进入场景。"
  >
    <template #icon><Database /></template>
    <div class="actions">
      <a
        class="link-btn"
        :href="repository + '/blob/main/docs/database.md'"
        target="_blank"
        rel="noreferrer"
        >数据库指南</a
      >
      <RouterLink class="btn" to="/scenarios">浏览场景</RouterLink>
      <button class="btn primary" @click="$emit('retry')"><RefreshCw :size="15" />重新检测</button>
    </div>
  </EmptyState>
  <EmptyState
    v-else
    :page="page"
    :title="missing ? '未找到项目' : '项目加载失败'"
    :description="error?.message || '暂时无法读取项目。'"
  >
    <template #icon><FileQuestion /></template>
    <button v-if="!missing" class="btn" @click="$emit('retry')">重新加载</button>
    <RouterLink v-else class="btn" to="/projects">查看我的项目</RouterLink>
  </EmptyState>
</template>
<style scoped>
.actions {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 16px;
  flex-wrap: wrap;
}
</style>
