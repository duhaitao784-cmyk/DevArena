<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { ArrowLeft, ArrowRight, CircleAlert, FolderPlus, Target } from '@lucide/vue'
import { getScenario } from '../api'
import type { Scenario } from '../api/catalog'
import { apiError, type ApiError } from '../api/http'
import { useCatalog } from '../stores/catalog'
import { usePreferences } from '../stores/preferences'
import { javaPractice, practiceGoal, scenePresentation } from '../content'
import DifficultyTag from '../components/DifficultyTag.vue'
import EmptyState from '../components/EmptyState.vue'
import FavoriteButton from '../components/FavoriteButton.vue'
import InterviewPanel from '../components/InterviewPanel.vue'

const props = defineProps<{ id: string }>()
const catalog = useCatalog()
const prefs = usePreferences()
const scene = shallowRef<Scenario>()
const failure = shallowRef<ApiError>()
const loading = ref(true)
const presentation = computed(() => scenePresentation(props.id))

watch(
  () => catalog.checkedAt,
  async (checked, _, cleanup) => {
    if (!checked) return
    const controller = new AbortController()
    cleanup(() => controller.abort())
    loading.value = true
    failure.value = undefined
    try {
      const item = catalog.online
        ? await getScenario(props.id, controller.signal)
        : catalog.scenarios.find((entry) => entry.id === props.id)
      if (controller.signal.aborted) return
      scene.value = item
      if (item) prefs.visit(item.id)
    } catch (error) {
      if (!controller.signal.aborted) failure.value = apiError(error)
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  },
  { immediate: true },
)
</script>

<template>
  <RouterLink class="back-link" to="/scenarios"><ArrowLeft :size="16" />返回场景大厅</RouterLink>
  <div v-if="loading && !scene" role="status" class="panel page-message">正在加载场景…</div>
  <EmptyState
    v-else-if="!scene || failure"
    page
    :title="failure?.message || '没有找到这个场景'"
    :description="failure?.code || '这个场景可能已下架，或尚未包含在离线预览中。'"
  >
    <template #icon><CircleAlert /></template>
    <button v-if="failure && failure.status !== 404" class="btn" @click="catalog.refresh()">重试</button>
    <RouterLink v-else class="btn primary" to="/scenarios">浏览场景</RouterLink>
  </EmptyState>
  <div v-else class="detail-layout">
    <article class="panel brief">
      <img :src="presentation.cover" alt="" class="brief-cover" />
      <FavoriteButton :scene="scene" />
      <div class="brief-copy">
        <div class="brief-title">
          <h1>{{ scene.brief.name }}</h1>
          <DifficultyTag :level="scene.brief.difficulty" />
        </div>
        <p>{{ scene.brief.summary }}</p>
        <section class="mission">
          <h2><Target :size="18" />本次任务</h2>
          <p>{{ javaPractice && scene.id === 'study-room' ? practiceGoal : scene.brief.task }}</p>
        </section>
        <footer>
          <span>场景版本 · 第 {{ scene.revision }} 版</span>
          <RouterLink
            v-if="catalog.online"
            class="btn primary"
            :to="{ name: 'projects', query: { create: scene.id } }"
          >
            <FolderPlus :size="16" />新建项目
          </RouterLink>
          <RouterLink v-else class="link-btn" to="/guide">使用指南 <ArrowRight :size="15" /></RouterLink>
        </footer>
      </div>
    </article>
    <InterviewPanel :scene="scene" />
  </div>
</template>

<style scoped>
.back-link {
  display: inline-flex;
  gap: 7px;
  align-items: center;
  color: var(--muted);
  margin: 0 0 20px;
}
.back-link:hover {
  color: var(--primary-text);
}
.detail-layout {
  display: grid;
  grid-template-columns: minmax(0, 0.95fr) minmax(0, 1.15fr);
  gap: 24px;
  align-items: start;
}
.brief {
  overflow: hidden;
  position: relative;
}
.brief-cover {
  width: 100%;
  aspect-ratio: 2.2;
  object-fit: cover;
}
.brief .favorite-button {
  position: absolute;
  top: 16px;
  right: 16px;
}
.brief-copy {
  padding: 24px;
}
.brief-title,
.mission h2,
footer {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.brief-title h1 {
  font-size: 23px;
  letter-spacing: -0.6px;
  overflow-wrap: anywhere;
}
.brief-copy p {
  margin-top: 10px;
  color: var(--text);
  line-height: 1.8;
  overflow-wrap: anywhere;
}
.mission {
  border-top: 1px solid var(--line);
  margin-top: 18px;
  padding-top: 19px;
}
.mission h2 {
  font-size: 16px;
}
.mission svg {
  color: var(--primary-text);
}
footer {
  margin-top: 28px;
  font-size: 13px;
  justify-content: space-between;
  color: var(--muted);
}
@media (max-width: 1100px) {
  .brief-copy {
    padding: 18px;
  }
  .detail-layout {
    gap: 16px;
  }
  .brief-title h1 {
    font-size: 20px;
  }
}
@media (max-width: 980px) {
  .detail-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .brief-cover {
    max-height: 230px;
  }
  footer {
    margin-top: 18px;
  }
}
</style>
