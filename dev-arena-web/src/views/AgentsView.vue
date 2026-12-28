<script setup lang="ts">
import { ref, shallowRef, watch } from 'vue'
import { ArrowRight, Bot, RefreshCw } from '@lucide/vue'
import { listAgents } from '../api'
import type { Agent } from '../api/catalog'
import { apiError } from '../api/http'
import { agentIcon, capabilityLabels } from '../content'
import { useCatalog } from '../stores/catalog'
import EmptyState from '../components/EmptyState.vue'

const catalog = useCatalog()
const agents = shallowRef<Agent[]>([])
const loading = ref(true)
const problem = ref('')

watch(
  () => catalog.checkedAt,
  async (checked, _, cleanup) => {
    if (!checked) return
    const controller = new AbortController()
    cleanup(() => controller.abort())
    loading.value = true
    problem.value = ''
    try {
      const list = catalog.online ? await listAgents(controller.signal) : []
      if (!controller.signal.aborted) agents.value = list
    } catch (error) {
      if (!controller.signal.aborted) problem.value = apiError(error).message
    } finally {
      if (!controller.signal.aborted) loading.value = false
    }
  },
  { immediate: true },
)
</script>

<template>
  <header class="page-title">
    <h1>AI 角色</h1>
    <p>查看当前后端启用的角色，以及它们在训练中负责的工作。</p>
  </header>
  <div v-if="loading" class="panel page-message" role="status">正在获取 AI 角色…</div>
  <EmptyState
    v-else-if="catalog.problem || problem || !agents.length"
    :title="catalog.problem ? '连接后查看 AI 角色' : problem || '当前没有可用的 AI 角色'"
    description="请检查后端是否已启动，以及当前运行模式。"
  >
    <template #icon><Bot /></template>
    <button class="btn" :disabled="catalog.checking" @click="catalog.refresh()">
      <RefreshCw :size="15" />重新检测
    </button>
  </EmptyState>
  <template v-else>
    <div class="agent-list">
      <article v-for="agent in agents" :key="agent.id" class="panel agent">
        <div class="agent-icon"><component :is="agentIcon(agent.id)" :size="24" /></div>
        <div>
          <h2>{{ agent.name }}</h2>
          <p>{{ agent.objective }}</p>
          <ul>
            <li v-for="item in agent.capabilities" :key="item">{{ capabilityLabels[item] || item }}</li>
          </ul>
        </div>
        <RouterLink v-if="agent.id === 'client'" class="btn" to="/scenarios"
          >选择场景<ArrowRight :size="15"
        /></RouterLink>
      </article>
    </div>
    <p class="page-message">启用 MySQL 后，后端还可提供需求分析员和项目评审员。</p>
  </template>
</template>
<style scoped>
.agent-list {
  display: grid;
  gap: 16px;
}
.agent {
  display: flex;
  align-items: flex-start;
  gap: 19px;
  padding: 25px;
  overflow-wrap: anywhere;
}
.agent-icon {
  color: var(--primary-text);
  background: var(--primary-soft);
  display: grid;
  place-items: center;
  width: 48px;
  height: 48px;
  border-radius: 14px;
  flex-shrink: 0;
}
.agent h2 {
  font-size: 18px;
}
.agent p {
  margin-top: 7px;
  color: var(--text);
  line-height: 1.7;
}
.agent ul {
  padding: 0;
  list-style: none;
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 16px;
}
.agent li {
  border-radius: 6px;
  background: var(--canvas);
  padding: 6px 10px;
  font-size: 13px;
  color: var(--text);
}
.agent .btn {
  margin-left: auto;
  align-self: center;
}
@media (max-width: 620px) {
  .agent {
    flex-direction: column;
    padding: 20px;
    gap: 14px;
  }
  .agent .btn {
    align-self: stretch;
    margin-left: 0;
  }
}
</style>
