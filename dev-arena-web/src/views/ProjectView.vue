<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Archive,
  ArchiveRestore,
  ArrowLeft,
  ChevronLeft,
  ChevronRight,
  Clock3,
  MessageSquareText,
  PenLine,
  Plus,
  RefreshCw,
  Target,
  TriangleAlert,
} from '@lucide/vue'
import { ElMessage } from 'element-plus'
import {
  getProject,
  listConversations,
  projectNumber,
  type Project,
  type ProjectEdit,
} from '../api/projects'
import { scenePresentation } from '../content'
import { conversationName, localTime, projectScene } from '../projects'
import { useResource } from '../composables/useResource'
import { useCatalog } from '../stores/catalog'
import ProjectStatusTag from '../components/ProjectStatus.vue'
import ProjectProblem from '../components/ProjectProblem.vue'
import ProjectDialog from '../components/ProjectDialog.vue'
import ProjectSession from '../components/ProjectSession.vue'

const props = defineProps<{ id: string }>()
const catalog = useCatalog()
const route = useRoute()
const router = useRouter()
const edit = shallowRef<ProjectEdit>()
const busy = ref(false)
const {
  data: project,
  problem,
  pending,
  reload,
} = useResource(
  () => (catalog.online ? props.id : undefined),
  (id, signal) => getProject(projectNumber(id), signal),
)
const scene = computed(() => project.value && projectScene(project.value, catalog.scenarios))
const archived = computed(() => project.value?.status === 'ARCHIVED')
const writable = computed(() => !archived.value && scene.value !== undefined)
const projectId = computed(() => project.value?.id)
const selected = ref(typeof route.query.session === 'string' ? route.query.session : undefined)
const panel = shallowRef<{ sessionId?: string; key: number }>()
let nextKey = 0
const offset = ref(0)
const size = 8
const {
  data: conversations,
  problem: sessionProblem,
  pending: loadingSessions,
  reload: refreshList,
} = useResource(
  () => (projectId.value ? { id: projectId.value, offset: offset.value } : undefined),
  (query, signal) => listConversations(query.id, query.offset, size + 1, signal),
)
const sessions = computed(() => conversations.value?.slice(0, size) ?? [])
watch(conversations, (rows) => {
  if (!rows || panel.value) return
  selected.value ??= rows[0]?.sessionId
  panel.value = { sessionId: selected.value, key: ++nextKey }
})

watch(
  () => catalog.online,
  (online) => {
    if (!online) {
      busy.value = false
      panel.value = undefined
    }
  },
)
function remember(sessionId?: string) {
  selected.value = sessionId
  void router.replace({ query: { session: sessionId } })
}
function selectSession(sessionId?: string) {
  if (busy.value) return
  remember(sessionId)
  panel.value = { sessionId, key: ++nextKey }
}
// 更新左侧活动顺序和可刷新的链接，但保留刚完成的回答，直到用户明确继续或切换会话。
function finished(id: string) {
  remember(id)
  offset.value = 0
  refreshList()
}
function goToRecent() {
  remember()
  panel.value = undefined
  offset.value = 0
  refreshList()
}
function nextPage(direction: number) {
  remember()
  panel.value = undefined
  offset.value += direction * size
}
function review(id: string) {
  selectSession(id)
  offset.value = 0
  refreshList()
}
function refresh() {
  if (busy.value) return
  edit.value = undefined
  panel.value = undefined
  reload()
  void catalog.refresh()
}
function saved(item: Project) {
  const action = edit.value?.type
  edit.value = undefined
  project.value = item
  if (item.status === 'ARCHIVED') selectSession(selected.value ?? sessions.value[0]?.sessionId)
  ElMessage.success(
    action === 'rename' ? '项目名称已保存' : item.status === 'ACTIVE' ? '项目已恢复' : '项目已归档',
  )
}
</script>

<template>
  <RouterLink
    class="back"
    :to="archived ? { name: 'projects', query: { status: 'ARCHIVED' } } : { name: 'projects' }"
    ><ArrowLeft :size="16" />返回我的项目</RouterLink
  >
  <div v-if="!catalog.checkedAt || pending" class="panel page-message" role="status">正在读取项目…</div>
  <ProjectProblem v-else-if="problem || !project" :error="problem" page @retry="refresh" />
  <template v-else>
    <section class="panel overview">
      <div class="summary">
        <img :src="scenePresentation(project.scenarioId).cover" alt="" />
        <div class="project-copy">
          <div class="title">
            <h1>{{ project.name }}</h1>
            <ProjectStatusTag :status="project.status" />
          </div>
          <p class="muted">
            项目 #{{ project.id }} · {{ scene?.brief.name || project.scenarioId }} · 第
            {{ project.scenarioRevision }} 版
          </p>
          <p class="muted">
            <Clock3 :size="13" />创建于
            <time :datetime="project.createdAt">{{ localTime(project.createdAt) }}</time>
          </p>
        </div>
        <div class="actions">
          <button
            v-if="!archived"
            class="btn"
            :disabled="busy"
            @click="edit = { type: 'rename', project }"
          >
            <PenLine :size="15" />重命名
          </button>
          <button
            class="btn"
            :class="{ primary: archived }"
            :disabled="busy"
            @click="edit = { type: archived ? 'restore' : 'archive', project }"
          >
            <ArchiveRestore v-if="archived" :size="16" /><Archive v-else :size="16" />
            {{ archived ? '恢复项目' : '归档项目' }}
          </button>
        </div>
      </div>
      <div v-if="scene" class="mission">
        <Target :size="17" />
        <strong>本次任务</strong>
        <p>{{ scene.brief.task }}</p>
      </div>
    </section>

    <div v-if="!writable" class="readonly" role="status">
      <TriangleAlert :size="18" />
      <div>
        <p v-if="archived">项目已归档，访谈记录仍可查看。恢复项目后才能继续提问。</p>
        <p v-if="!scene">
          原场景第
          {{ project.scenarioRevision }}
          版不可用，当前只能查看记录。请恢复原版本，或使用新版场景新建项目。
        </p>
      </div>
      <button v-if="!scene" class="link-btn" @click="refresh">重新检测</button>
    </div>

    <div class="workbench">
      <section class="panel conversations">
        <header>
          <h2>项目会话</h2>
          <button
            class="icon-btn"
            title="刷新项目"
            aria-label="刷新项目"
            :disabled="busy || loadingSessions"
            @click="refresh"
          >
            <RefreshCw :size="16" />
          </button>
        </header>
        <button
          v-if="writable"
          class="btn new"
          :disabled="busy || loadingSessions || !conversations"
          @click="selectSession()"
        >
          <Plus :size="16" />新会话
        </button>
        <p v-if="loadingSessions" class="page-message" role="status">正在读取会话…</p>
        <div v-else-if="sessionProblem" class="page-message" role="alert">
          <p>{{ sessionProblem.message }}</p>
          <button class="link-btn" @click="refreshList">重新读取</button>
        </div>
        <div v-else-if="sessions.length" class="sessions" aria-label="会话列表">
          <button
            v-for="item in sessions"
            :key="item.sessionId"
            :disabled="busy"
            :class="{ active: selected === item.sessionId }"
            :aria-pressed="selected === item.sessionId"
            @click="selectSession(item.sessionId)"
            :title="item.sessionId"
          >
            <MessageSquareText :size="16" />
            <span
              >{{ conversationName(item)
              }}<time :datetime="item.updatedAt">{{ localTime(item.updatedAt) }}</time></span
            >
          </button>
        </div>
        <p v-else class="aside-hint">
          {{ writable ? '发送第一个问题后，会话将出现在这里。' : '暂无会话' }}
        </p>
        <div v-if="conversations && (offset > 0 || conversations.length > size)" class="pages">
          <button
            class="icon-btn"
            :disabled="busy || !offset"
            aria-label="上一页会话"
            @click="nextPage(-1)"
          >
            <ChevronLeft :size="16" />
          </button>
          第 {{ offset / size + 1 }} 页
          <button
            class="icon-btn"
            :disabled="busy || conversations.length <= size"
            aria-label="下一页会话"
            @click="nextPage(1)"
          >
            <ChevronRight :size="16" />
          </button>
        </div>
      </section>
      <ProjectSession
        v-if="panel"
        :key="panel.key"
        :project-id="project.id"
        :session-id="panel.sessionId"
        :scenario-id="project.scenarioId"
        :scene="writable ? scene : undefined"
        @review="review"
        @finished="finished"
        @busy="busy = $event"
        @refresh="refresh"
        @back="goToRecent"
      />
    </div>
    <ProjectDialog
      v-if="edit"
      :edit="edit"
      @saved="saved"
      @close="edit = undefined"
      @refresh="refresh"
    />
  </template>
</template>

<style scoped>
.back,
.summary,
.title,
.actions,
.mission,
.project-copy p,
.readonly,
header,
.pages {
  display: flex;
  align-items: center;
  gap: 10px;
}
.back {
  display: inline-flex;
  color: var(--muted);
  margin-bottom: 18px;
}
.back:hover {
  color: var(--primary-text);
}
.overview {
  padding: 22px 24px;
  margin-bottom: 20px;
}
.summary {
  gap: 20px;
}
.summary img {
  width: 138px;
  height: 90px;
  border-radius: 11px;
  object-fit: cover;
}
.project-copy {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}
.title,
.actions {
  flex-wrap: wrap;
}
.title h1 {
  font-size: clamp(20px, 1.8vw, 25px);
  letter-spacing: -0.4px;
  line-height: 1.4;
}
.project-copy p {
  font-size: 13px;
  line-height: 1.6;
  gap: 5px;
  margin-top: 6px;
  flex-wrap: wrap;
}
.actions {
  justify-content: flex-end;
}
.actions .btn {
  padding-inline: 13px;
}
.mission {
  border-top: 1px solid var(--line);
  margin-top: 18px;
  padding-top: 16px;
  align-items: flex-start;
  line-height: 1.75;
  color: var(--text);
}
.mission svg {
  color: var(--primary-text);
  margin-top: 4px;
}
.mission strong {
  white-space: nowrap;
  color: var(--ink);
}
.mission p {
  margin-left: 5px;
  overflow-wrap: anywhere;
}
.workbench {
  display: grid;
  grid-template-columns: minmax(248px, 28%) minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}
.readonly {
  color: var(--warning);
  background: var(--warning-soft);
  border-radius: 11px;
  padding: 13px 16px;
  margin-bottom: 18px;
  line-height: 1.7;
  flex-wrap: wrap;
}
.readonly div {
  flex: 1;
  min-width: 170px;
}
.readonly button {
  color: inherit;
  text-decoration: underline;
}
.conversations {
  padding: 15px;
  min-width: 0;
}
header,
.pages {
  justify-content: space-between;
}
header {
  margin-bottom: 8px;
  padding-left: 6px;
}
h2 {
  font-size: 16px;
}
.new {
  width: 100%;
  background: var(--primary-soft);
  border-color: transparent;
  color: var(--primary-text);
}
.sessions {
  display: grid;
  gap: 5px;
  margin-top: 10px;
}
.sessions button {
  display: flex;
  align-items: flex-start;
  text-align: left;
  padding: 13px 10px;
  gap: 8px;
  border-radius: 9px;
  line-height: 1.55;
  min-width: 0;
  font-size: 14px;
  color: var(--text);
  overflow-wrap: anywhere;
}
.sessions svg {
  margin-top: 3px;
}
.sessions button:hover {
  background: var(--hover);
}
.sessions .active {
  background: var(--primary-soft);
  color: var(--primary-text);
  font-weight: 600;
}
.sessions time {
  color: var(--muted);
  font-size: 12px;
  display: block;
  font-weight: 400;
  margin-top: 4px;
}
.pages,
.aside-hint {
  font-size: 13px;
  color: var(--muted);
}
.aside-hint {
  line-height: 1.8;
  margin: 12px 4px;
}
.pages {
  padding-top: 9px;
  margin-top: 10px;
  border-top: 1px solid var(--line);
}
@media (max-width: 1060px) {
  .summary {
    flex-wrap: wrap;
    gap: 14px;
  }
  .summary img {
    width: 114px;
    height: 82px;
  }
  .workbench {
    gap: 15px;
    grid-template-columns: 218px minmax(0, 1fr);
  }
  .overview {
    padding: 18px;
  }
  .actions {
    flex-direction: column;
    align-items: stretch;
  }
}
@media (max-width: 720px) {
  .workbench {
    grid-template-columns: minmax(0, 1fr);
  }
  .summary img {
    width: 82px;
    height: 75px;
  }
  .actions {
    flex-direction: row;
    flex-basis: 100%;
    justify-content: flex-start;
  }
  .project-copy p {
    font-size: 12px;
  }
  .overview {
    padding: 15px;
    margin-bottom: 14px;
  }
  .mission {
    display: block;
    font-size: 13px;
  }
  .mission svg {
    margin: 0 7px 0 0;
    vertical-align: middle;
  }
  .mission p {
    margin: 6px 0 0;
  }
  .conversations {
    display: grid;
    grid-template-columns: 1fr auto;
    align-items: center;
    padding: 12px 15px;
  }
  header {
    justify-content: flex-start;
    margin: 0;
    padding: 0;
  }
  .new {
    width: auto;
    height: 34px;
    min-height: 34px;
  }
  .sessions,
  .conversations p,
  .pages,
  .conversations .page-message {
    grid-column: 1/-1;
  }
  .sessions {
    display: flex;
    overflow-x: auto;
  }
  .sessions button {
    min-width: 166px;
    max-width: 200px;
    flex-shrink: 0;
    padding: 9px;
  }
  .sessions span {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .aside-hint {
    margin: 8px 2px 0;
  }
  .pages {
    justify-content: center;
    gap: 15px;
  }
}
@media (max-width: 380px) {
  .summary img {
    display: none;
  }
  .conversations {
    padding: 10px 12px;
  }
  .actions .btn {
    padding: 0 10px;
    font-size: 13px;
  }
}
</style>
