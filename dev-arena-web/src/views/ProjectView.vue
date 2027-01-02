<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import {
  onBeforeRouteLeave,
  onBeforeRouteUpdate,
  useRoute,
  useRouter,
  type LocationQueryRaw,
} from 'vue-router'
import {
  Archive,
  ArchiveRestore,
  ArrowLeft,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Clock3,
  GitPullRequest,
  ClipboardCheck,
  ChartPie,
  ListChecks,
  MessageSquareText,
  PenLine,
  Plus,
  Activity,
  BookOpenCheck,
  RefreshCw,
  Target,
  TriangleAlert,
} from '@lucide/vue'
import { ElMessage } from 'element-plus'
import {
  getProject,
  listConversations,
  projectNumber,
  type Conversation,
  type Project,
  type ProjectEdit,
} from '../api/projects'
import { javaPractice, practiceGoal, scenePresentation } from '../content'
import { conversationName, localTime, projectScene } from '../projects'
import { useResource } from '../composables/useResource'
import { provideConfirmation } from '../composables/useConfirmation'
import { useCatalog } from '../stores/catalog'
import ArenaConfirm from '../components/ArenaConfirm.vue'
import ProjectStatusTag from '../components/ProjectStatus.vue'
import ProjectProblem from '../components/ProjectProblem.vue'
import ProjectDialog from '../components/ProjectDialog.vue'
import ProjectSession from '../components/ProjectSession.vue'
import { listClientTasks, type ClientTask } from '../api/clientTasks'
import ClientMailbox from '../components/ClientMailbox.vue'
import RequirementBoard from '../components/RequirementBoard.vue'
import type { ChangeTarget } from '../changes'
import type { CoverageTarget } from '../coverage'
import type { IncidentTarget } from '../incidents'
import type { ReviewPreset, ReviewRoute, ReviewVisit } from '../projectReview'
const ChangeBoard = defineAsyncComponent(() => import('../components/ChangeBoard.vue'))
const AcceptanceBoard = defineAsyncComponent(() => import('../components/AcceptanceBoard.vue'))
const PracticeTask = defineAsyncComponent(() => import('../components/PracticeTask.vue'))
const CoverageBoard = defineAsyncComponent(() => import('../components/CoverageBoard.vue'))
const IncidentBoard = defineAsyncComponent(() => import('../components/IncidentBoard.vue'))
const ProjectReviewBoard = defineAsyncComponent(() => import('../components/ProjectReviewBoard.vue'))
const RegressionNotebook = defineAsyncComponent(() => import('../components/RegressionNotebook.vue'))

const props = defineProps<{ id: string }>()
const catalog = useCatalog()
const route = useRoute()
const router = useRouter()
const { confirmation, ask } = provideConfirmation()
const edit = shallowRef<ProjectEdit>()
const expanded = ref(false)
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
const presentation = computed(() => scenePresentation(project.value?.scenarioId ?? ''))
const archived = computed(() => project.value?.status === 'ARCHIVED')
const writable = computed(() => !archived.value && scene.value !== undefined)
const projectId = computed(() => project.value?.id)
const addressSession = computed(() =>
  typeof route.query.session === 'string' ? route.query.session : undefined,
)
const selected = ref(addressSession.value)
// 只有主动点了「新会话」才应在后退时打开空白会话。普通项目地址仍默认进入最近访谈。
const newSession = computed(() => route.query.newSession === '1' && !addressSession.value)
type View = 'interview' | 'requirements' | 'changes' | 'acceptance' | 'coverage' | 'incidents' | 'review'
const preset = computed(() => route.query.preset)
const supportsCoverage = computed(() => project.value?.scenarioId === 'study-room')
const practiceRevision = ref(0)
const changeRevision = ref(0)
const uncertain = ref(false)
const revealed = ref(0)
const view = computed<View>(() =>
  route.query.view === 'requirements' ||
  route.query.view === 'changes' ||
  route.query.view === 'acceptance' ||
  route.query.view === 'incidents' ||
  route.query.view === 'review' ||
  route.query.view === 'coverage'
    ? route.query.view
    : 'interview',
)
function addressId(value: unknown) {
  if (value === undefined) return undefined
  return typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value))
    ? Number(value)
    : 0
}
const requirementId = computed(() => addressId(route.query.requirementId))
const requestId = computed(() => addressId(route.query.requestId))
const panel = shallowRef<{ sessionId?: string; key: number }>()
const mailbox = ref<InstanceType<typeof ClientMailbox>>()
const notebook = shallowRef<Extract<ReviewVisit, { view: 'regression' }> & { returnTo?: number }>()
function closeNotebook() {
  const id = notebook.value?.returnTo
  notebook.value = undefined
  if (id) mailbox.value?.open(id)
}
const letters = shallowRef<ClientTask[]>([])
const {
  data: mail,
  problem: mailError,
  pending: loadingMail,
  reload: refreshMail,
} = useResource(() => (supportsCoverage.value ? projectId.value : undefined), listClientTasks)
// 刷新时保留已打开的来信和当前会话。跨项目切换时立即丢弃旧记录。
watch(projectId, () => {
  letters.value = []
  notebook.value = undefined
})
watch(mail, (rows) => {
  if (rows) letters.value = rows
})
watch(busy, (active, wasActive) => {
  if (wasActive && !active && (view.value === 'acceptance' || view.value === 'coverage')) refreshMail()
})
watch(practiceRevision, refreshMail)
const sessionLetter = computed(() =>
  letters.value.find((row) => row.sessionId && row.sessionId === panel.value?.sessionId),
)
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
// 草稿随项目页面销毁，不把访谈正文放进浏览器存储。
const drafts = reactive(new Map<string, string>())
const draft = computed({
  get: () => drafts.get(selected.value ?? '') ?? '',
  set(value: string) {
    const key = selected.value ?? ''
    if (value) drafts.set(key, value)
    else drafts.delete(key)
  },
})
const sessions = shallowRef<Conversation[]>([])
const listed = computed(() => sessions.value.find((row) => row.sessionId === selected.value))
watch(conversations, (rows) => {
  if (!rows) return
  sessions.value = rows.slice(0, size)
  if (panel.value) return
  if (!newSession.value) selected.value ??= rows[0]?.sessionId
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
// 后退会先切换浏览器历史条目。取消后退时，等原条目恢复再补写会话或报告编号。
const historyEvents = new AbortController()
onBeforeUnmount(() => historyEvents.abort())
function replaceQuery(query: LocationQueryRaw) {
  const current = route.fullPath
  const history = router.options.history
  if (!confirmation.value || history.location === current) {
    void router.replace({ query })
    return
  }
  function restore() {
    if (route.fullPath === current && history.location !== current) return
    window.removeEventListener('popstate', restore)
    if (route.fullPath === current) void router.replace({ query })
  }
  window.addEventListener('popstate', restore, { signal: historyEvents.signal })
  confirmation.value.finish(false)
}
function remember(sessionId?: string, fresh = false) {
  selected.value = sessionId
  replaceQuery({ ...route.query, session: sessionId, newSession: fresh ? '1' : undefined })
}
// 访谈和提取可能已写入数据库。验收、演练和评审由 useRunExecution 保护。
function canLeaveSession() {
  const current = view.value
  if (!busy.value || (current !== 'interview' && current !== 'requirements')) return true
  return ask(
    current === 'interview'
      ? {
          title: '离开当前访谈？',
          message: '这轮访谈还未核对完成。返回后请先查看会话记录，避免重复提问。',
        }
      : {
          title: '离开需求管理？',
          message: '需求提取可能仍在执行。返回后请先核对分析进度和需求清单。',
        },
    () => busy.value && view.value === current,
  )
}
onBeforeRouteLeave(canLeaveSession)
onBeforeRouteUpdate((to, from) => {
  if (to.path !== from.path || to.query.view !== from.query.view) return canLeaveSession()
})
// 仅在导航成功后切换会话和解除旧面板的锁。取消后退时保留正在编辑的内容。
watch(view, (next) => {
  expanded.value = false
  notebook.value = undefined
  busy.value = false
  uncertain.value = false
  edit.value = undefined
  selected.value = newSession.value ? undefined : (addressSession.value ?? sessions.value[0]?.sessionId)
  if (next === 'interview' && panel.value) panel.value = { sessionId: selected.value, key: ++nextKey }
  window.scrollTo(0, 0)
})
function reviewPage(target: object) {
  if (Object.hasOwn(target, 'type')) return 'timeline'
  return ['timeline', 'score', 'feedback', 'compare'].find((key) => Object.hasOwn(target, key))
}
function focusRequirement(requirementId?: number) {
  // 提取结果返回时分析员仍持有工作台锁，同页定位不能被跨页导航的保护拦下。
  replaceQuery({ ...route.query, requirementId, preset: undefined })
}
function switchView(
  next: View,
  target: ChangeTarget | CoverageTarget | IncidentTarget | ReviewRoute = {},
  sessionId = selected.value,
  initialFilter?: ReviewPreset,
) {
  if (busy.value) return
  const changed = view.value !== next
  if (!changed && next === 'interview') return
  // 跨工作台或复盘页保留来路。同页选记录、筛选和自动补齐报告编号不增加后退次数。
  const push = changed || (next === 'review' && reviewPage(target) !== reviewPage(route.query))
  const query = {
    session: sessionId,
    newSession: !sessionId && newSession.value ? '1' : undefined,
    view: next === 'interview' ? undefined : next,
    ...target,
    preset: initialFilter,
  }
  if (push) void router.push({ query })
  else replaceQuery(query)
}
// 复盘只预选目标工作台第一次展示的筛选条件，后续筛选由各工作台自行管理。
function visit(destination: ReviewVisit) {
  if (destination.view === 'regression') {
    notebook.value = destination
    return
  }
  if (destination.view === 'letter') return mailbox.value?.open(destination.taskId)
  if (destination.view === 'interview') return switchView('interview', {}, destination.sessionId)
  if ('preset' in destination) {
    const { view, preset, ...query } = destination
    return switchView(view, query, selected.value, preset)
  }
  const { view, ...query } = destination
  switchView(view, query)
}
function suggestQuestion() {
  if (!writable.value || busy.value || draft.value || !project.value) return
  draft.value = presentation.value.followUp
  switchView('interview')
}
function selectSession(sessionId?: string) {
  if (busy.value) return
  expanded.value = false
  if (sessionId && panel.value && selected.value === sessionId) return
  remember(sessionId, !sessionId)
  panel.value = { sessionId, key: ++nextKey }
}
function contact(sessionId: string) {
  offset.value = 0
  refreshList()
  if (view.value === 'interview') selectSession(sessionId)
  else switchView('interview', {}, sessionId)
}
function openChange(target: ChangeTarget) {
  if (view.value === 'changes') changeRevision.value++
  refreshMail()
  switchView('changes', target)
}
// 保存命名或完成一轮后保留同一个聊天组件，更新列表和可刷新的地址。
function finished(id: string) {
  if (letters.value.some((task) => task.sessionId === id && !task.hasReply)) refreshMail()
  if (!selected.value && draft.value) {
    drafts.set(id, draft.value)
    drafts.delete('')
  }
  remember(id)
  if (panel.value) panel.value = { ...panel.value, sessionId: id }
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
  sessions.value = []
  offset.value += direction * size
}
function refresh() {
  if (busy.value) return
  if (edit.value?.type === 'create') {
    void router.push({ name: 'projects' })
    return
  }
  edit.value = undefined
  panel.value = undefined
  reload()
  void catalog.refresh()
}
function saved(item: Project) {
  const action = edit.value?.type
  edit.value = undefined
  if (action === 'create') {
    ElMessage.success('重练项目已创建，原项目和成绩已保留')
    void router.push({ name: 'project', params: { id: item.id } })
    return
  }
  project.value = item
  if (item.status === 'ARCHIVED') {
    panel.value = undefined
    selectSession(selected.value ?? sessions.value[0]?.sessionId)
  }
  ElMessage.success(
    action === 'rename' ? '项目名称已保存' : item.status === 'ACTIVE' ? '项目已恢复' : '项目已归档',
  )
}
</script>

<template>
  <div v-if="!catalog.checkedAt || pending" class="panel page-message" role="status">正在读取项目…</div>
  <ProjectProblem v-else-if="problem || !project" :error="problem" page @retry="refresh" />
  <template v-else>
    <section class="panel overview">
      <div class="summary">
        <RouterLink
          class="back icon-btn"
          aria-label="返回我的项目"
          title="返回我的项目"
          :to="archived ? { name: 'projects', query: { status: 'ARCHIVED' } } : { name: 'projects' }"
          ><ArrowLeft :size="19"
        /></RouterLink>
        <img :src="presentation.cover" alt="" />
        <div class="project-copy">
          <div class="title">
            <h1>{{ project.name }}</h1>
            <ProjectStatusTag :status="project.status" />
          </div>
          <p class="muted">
            项目 #{{ project.id }} · {{ scene?.brief.name || project.scenarioId }} · 第
            {{ project.scenarioRevision }} 版
            <span class="created"
              ><Clock3 :size="13" />创建于
              <time :datetime="project.createdAt">{{ localTime(project.createdAt) }}</time></span
            >
          </p>
        </div>
        <div class="segmented views" role="group" aria-label="项目工作台">
          <button :aria-pressed="view === 'interview'" :disabled="busy" @click="switchView('interview')">
            <MessageSquareText :size="16" />访谈
          </button>
          <button
            :aria-pressed="view === 'requirements'"
            :disabled="busy"
            @click="switchView('requirements')"
          >
            <ListChecks :size="17" />需求管理
          </button>
          <button :aria-pressed="view === 'changes'" :disabled="busy" @click="switchView('changes')">
            <GitPullRequest :size="16" />变更申请
          </button>
          <button
            :aria-pressed="view === 'acceptance'"
            :disabled="busy"
            @click="switchView('acceptance')"
          >
            <ClipboardCheck :size="16" />接入验收
          </button>
          <button
            v-if="supportsCoverage"
            :aria-pressed="view === 'coverage'"
            :disabled="busy"
            @click="switchView('coverage')"
          >
            <ChartPie :size="16" />需求覆盖
          </button>
          <button
            v-if="project.scenarioId === 'study-room'"
            :aria-pressed="view === 'incidents'"
            :disabled="busy"
            @click="switchView('incidents')"
          >
            <Activity :size="16" />故障演练
          </button>
          <button :aria-pressed="view === 'review'" :disabled="busy" @click="switchView('review')">
            <BookOpenCheck :size="16" />项目复盘
          </button>
        </div>
        <div class="actions">
          <button
            v-if="!archived"
            class="btn"
            aria-label="重命名"
            title="重命名"
            :disabled="busy"
            @click="edit = { type: 'rename', project }"
          >
            <PenLine :size="15" /><span>重命名</span>
          </button>
          <button
            class="btn"
            :class="{ primary: archived }"
            :aria-label="archived ? '恢复项目' : '归档项目'"
            :title="archived ? '恢复项目' : '归档项目'"
            :disabled="busy"
            @click="edit = { type: archived ? 'restore' : 'archive', project }"
          >
            <ArchiveRestore v-if="archived" :size="16" /><Archive v-else :size="16" />
            <span>{{ archived ? '恢复项目' : '归档项目' }}</span>
          </button>
        </div>
      </div>
    </section>

    <ClientMailbox
      v-if="supportsCoverage"
      :key="projectId"
      ref="mailbox"
      :letters="letters"
      :writable="writable"
      :busy="busy || uncertain"
      :pending="loadingMail"
      :error="mailError?.message"
      @reload="refreshMail"
      @refresh="refresh"
      @contact="contact"
      @changes="openChange"
      @coverage="switchView('coverage', { requirementId: $event })"
      @acceptance="switchView('acceptance', { runId: $event })"
      @practice="notebook = { view: 'regression', ...$event, returnTo: $event.taskId }"
      @requirements="switchView('requirements')"
    />
    <RegressionNotebook
      v-if="notebook && supportsCoverage"
      :project-id="project.id"
      :initial="notebook"
      :writable="writable && !busy && !uncertain"
      @close="closeNotebook"
    />
    <PracticeTask
      v-if="
        javaPractice && supportsCoverage && writable && (view === 'interview' || view === 'acceptance')
      "
      v-model:revealed="revealed"
      :letter="letters[0]"
      :project="project"
      :acceptance="view === 'acceptance'"
      :busy="busy"
      :uncertain="uncertain"
      :revision="practiceRevision"
      @visit="switchView('acceptance')"
      @restart="edit = { type: 'create', scenarioId: project.scenarioId, restartFrom: project.id }"
    />
    <div v-if="!writable" class="readonly" role="status">
      <TriangleAlert :size="18" />
      <div>
        <p v-if="archived">
          项目已归档，已有记录仍可查看。恢复项目后才能继续访谈、审核需求、处理变更、关联用例、发起验收或演练。
        </p>
        <p v-if="!scene">
          原场景第
          {{ project.scenarioRevision }}
          版不可用，当前只能查看记录。请恢复原版本，或使用新版场景新建项目。
        </p>
      </div>
      <button v-if="!scene" class="link-btn" @click="refresh">重新检测</button>
    </div>

    <ProjectReviewBoard
      v-if="view === 'review'"
      :project="project"
      :timeline="route.query.timeline"
      :score="route.query.score"
      :feedback="route.query.feedback"
      :report-id="route.query.reportId"
      :compare="route.query.compare"
      :from-report-id="route.query.fromReportId"
      :to-report-id="route.query.toReportId"
      :event-type="route.query.type"
      @busy="busy = $event"
      @target="switchView('review', $event)"
      @visit="visit"
      @refresh="refresh"
    />
    <AcceptanceBoard
      v-else-if="view === 'acceptance'"
      :letters="letters"
      @letter="mailbox?.open($event)"
      :project="project"
      :available="!!scene"
      :cleanup-only="preset === 'REVIEW_REQUIRED'"
      :run-id="route.query.runId"
      @report="switchView('acceptance', { runId: $event })"
      @change="switchView('changes', { requestId: $event })"
      @coverage="switchView('coverage', { runId: $event })"
      @current-coverage="switchView('coverage', { requirementId: $event })"
      @incidents="switchView('incidents')"
      @uncertain="uncertain = $event"
      @refresh-progress="practiceRevision++"
      @busy="busy = $event"
      @refresh="refresh"
    />
    <IncidentBoard
      v-else-if="view === 'incidents'"
      :cleanup-only="preset === 'REVIEW_REQUIRED'"
      :project="project"
      :available="!!scene"
      :run-id="route.query.runId"
      :incident-id="route.query.incidentId"
      :history="route.query.history === '1'"
      :review="route.query.review === '1' || route.query.asOfRunId !== undefined"
      :as-of-run-id="route.query.asOfRunId"
      @target="switchView('incidents', $event)"
      @acceptance="switchView('acceptance', { runId: $event })"
      @busy="busy = $event"
      @refresh="refresh"
    />
    <div
      v-else-if="view !== 'interview' && (requirementId === 0 || requestId === 0)"
      class="panel page-message"
      role="alert"
    >
      需求或申请编号无效。<button class="link-btn" @click="switchView(view)">返回列表</button>
    </div>
    <CoverageBoard
      v-else-if="view === 'coverage'"
      :initial-status="preset === 'UNCOVERED' || preset === 'NOT_RUN' ? preset : undefined"
      :project="project"
      :writable="writable"
      :run-id="route.query.runId"
      :requirement-id="requirementId"
      @target="switchView('coverage', $event)"
      @acceptance="switchView('acceptance', { runId: $event })"
      @requirement="switchView('requirements', { requirementId: $event })"
      @busy="busy = $event"
      @refresh="refresh"
    />
    <ChangeBoard
      v-else-if="view === 'changes'"
      @letter="mailbox?.open($event)"
      @changed="refreshMail"
      :supports-coverage="supportsCoverage"
      :initial-status="preset === 'PENDING' ? preset : undefined"
      :key="(requirementId ?? 0) + '-' + changeRevision"
      :project-id="project.id"
      :requirement-id="requirementId"
      :request-id="requestId"
      :writable="writable"
      @target="switchView('changes', $event)"
      @coverage="switchView('coverage', { requirementId: $event })"
      @requirement="switchView('requirements', { requirementId: $event })"
      @interview="switchView('interview', {}, $event)"
      @refresh="refresh"
    />
    <template v-else-if="view === 'requirements'">
      <RequirementBoard
        v-if="panel || sessionProblem"
        :initial-status="preset === 'DRAFT' || preset === 'CONFIRMED' ? preset : undefined"
        :project-id="project.id"
        :session-id="selected"
        :writable="writable"
        :follow-up="presentation.followUp"
        :has-draft="!!draft"
        :focus-id="requirementId"
        :supports-coverage="supportsCoverage"
        @coverage="switchView('coverage', { requirementId: $event })"
        @changes="openChange"
        @focus-requirement="focusRequirement"
        @suggest="suggestQuestion"
        @interview="switchView('interview', {}, $event)"
        @busy="busy = $event"
        @refresh="refresh"
      />
      <div v-else class="panel page-message" role="status">正在读取会话…</div>
    </template>
    <div
      v-else
      class="workbench"
      :class="{ practice: javaPractice && supportsCoverage && writable, 'has-mail': letters.length }"
    >
      <section class="panel conversations" :class="{ expanded }">
        <header>
          <h2>
            <span>项目会话</span>
            <button class="toggle" :aria-expanded="expanded" @click="expanded = !expanded">
              项目会话<ChevronDown :size="16" />
            </button>
          </h2>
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
        <p v-if="loadingSessions && !sessions.length" class="page-message" role="status">
          正在读取会话…
        </p>
        <div v-else-if="sessionProblem" class="page-message" role="alert">
          <p>{{ sessionProblem.message }}</p>
          <button class="link-btn" @click="refreshList">重新读取</button>
        </div>
        <div v-else-if="sessions.length" class="sessions" role="group" aria-label="会话列表">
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
            <span>
              <span class="session-name">{{ conversationName(item) }}</span>
              <time :datetime="item.updatedAt"
                >{{ localTime(item.updatedAt) }}<em v-if="drafts.has(item.sessionId)"> · 草稿</em></time
              >
            </span>
          </button>
        </div>
        <p v-else class="aside-hint">
          {{ writable ? '命名或提问后，会话将出现在这里。' : '暂无会话' }}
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
        <div v-if="scene" class="mission">
          <strong><Target :size="16" />本次任务</strong>
          <p>{{ javaPractice && supportsCoverage ? practiceGoal : scene.brief.task }}</p>
        </div>
      </section>
      <ProjectSession
        v-if="panel"
        :key="panel.key"
        v-model:draft="draft"
        :project-id="project.id"
        :listed="listed"
        :letter="sessionLetter"
        :session-id="panel.sessionId"
        :scenario-id="project.scenarioId"
        :scene="writable ? scene : undefined"
        @finished="finished"
        @requirements="switchView('requirements')"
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
  <ArenaConfirm v-if="confirmation" :question="confirmation" @answer="confirmation.finish" />
</template>

<style scoped>
:global(.content:has(> .workbench)) {
  padding-bottom: 20px;
}
.toggle {
  display: none;
}
.summary,
.title,
.actions,
.mission strong,
.project-copy p,
.created,
.readonly,
header,
.pages {
  display: flex;
  align-items: center;
  gap: 10px;
}
.back {
  margin-left: -5px;
  color: var(--muted);
}
.overview {
  padding: 16px 20px 16px 16px;
  margin-bottom: 16px;
}
.summary {
  flex-wrap: wrap;
  gap: 16px;
}
.summary img {
  width: 92px;
  height: 61px;
  object-fit: cover;
  border-radius: 10px;
}
.project-copy {
  min-width: 0;
  flex: 1;
  overflow-wrap: anywhere;
}
.title,
.actions {
  flex-wrap: wrap;
}
.title h1 {
  font-size: clamp(19px, 1.55vw, 23px);
  line-height: 1.38;
  letter-spacing: -0.3px;
}
.project-copy p {
  font-size: 13px;
  gap: 7px;
  line-height: 1.6;
  flex-wrap: wrap;
  margin-top: 4px;
}
.created {
  gap: 4px;
  margin-left: 6px;
}
.actions {
  justify-content: flex-end;
}
.actions .btn {
  padding-inline: 13px;
}
.views {
  order: 1;
  width: 100%;
}
.views button {
  flex: 1;
  padding-inline: 10px;
  font-weight: 550;
}
.workbench {
  display: grid;
  grid-template-columns: clamp(238px, 24%, 304px) minmax(0, 1fr);
  grid-auto-rows: clamp(
    486px,
    calc(100dvh - var(--bar) - var(--overhead, 216px) - var(--notice, 0px) - var(--mail, 0px)),
    980px
  );
  gap: 18px;
}
.readonly + .workbench {
  --notice: 70px;
}
.workbench.practice {
  --notice: 96px;
}
.workbench.has-mail {
  --mail: 86px;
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
  display: flex;
  flex-direction: column;
  padding: 15px;
  min-width: 0;
  min-height: 0;
  overflow: auto;
  scrollbar-width: thin;
}
header,
.pages {
  justify-content: space-between;
}
header {
  padding-left: 5px;
  margin-bottom: 10px;
}
h2 {
  font-size: 16px;
}
.new {
  width: 100%;
  background: var(--primary-soft);
  color: var(--primary-text);
  border-color: transparent;
}
.sessions {
  display: grid;
  align-content: start;
  gap: 5px;
  margin: 12px -3px 0;
  padding: 3px;
  overflow-y: auto;
  scrollbar-width: thin;
  min-height: 98px;
}
.sessions button {
  display: flex;
  align-items: flex-start;
  text-align: left;
  padding: 12px 10px;
  gap: 9px;
  border-radius: 10px;
  line-height: 1.55;
  min-width: 0;
  font-size: 14px;
  color: var(--text);
  overflow-wrap: anywhere;
}
.sessions svg {
  margin-top: 3px;
}
.sessions button > span {
  min-width: 0;
}
.session-name {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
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
.sessions em {
  color: var(--primary-text);
  font-style: normal;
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
  padding-block: 8px;
  border-top: 1px solid var(--line);
}
.mission {
  margin-top: auto;
  padding: 15px 8px 4px;
  font-size: 13px;
  line-height: 1.75;
  color: var(--text);
}
.mission strong {
  border-top: 1px solid var(--line);
  padding-top: 14px;
  gap: 7px;
  color: var(--ink);
}
.mission svg {
  color: var(--primary-text);
}
.mission p {
  margin-top: 6px;
  overflow-wrap: anywhere;
}
@media (min-width: 1560px) {
  .workbench {
    --overhead: 240px;
  }
}
@media (max-width: 1510px) {
  .created {
    display: none;
  }
}
@media (max-width: 1060px) {
  .views button {
    padding-inline: 7px;
  }
  .summary {
    gap: 11px;
  }
  .summary img {
    width: 72px;
    height: 54px;
  }
  .overview {
    padding: 14px;
  }
  .actions {
    gap: 7px;
  }
  .actions .btn {
    padding-inline: 10px;
  }
  .workbench {
    grid-template-columns: 210px minmax(0, 1fr);
    gap: 14px;
  }
  .conversations {
    padding: 12px;
  }
  .sessions button {
    padding: 10px 7px;
    gap: 7px;
  }
  .mission {
    padding-inline: 4px;
  }
}
@media (max-width: 940px) {
  .summary {
    gap: 8px;
  }
}
@media (max-width: 720px) {
  .views button {
    white-space: nowrap;
    padding-inline: 4px;
  }
  .workbench {
    grid-template-columns: minmax(0, 1fr);
    grid-template-rows: auto clamp(450px, calc(100dvh - 292px), 750px);
    gap: 12px;
  }
  .overview {
    padding: 12px 14px;
    margin-bottom: 12px;
  }
  .summary {
    gap: 10px;
  }
  .summary img {
    width: 58px;
    height: 48px;
  }
  .actions {
    gap: 8px;
  }
  .actions .btn {
    min-height: 32px;
    font-size: 13px;
    padding-inline: 10px;
  }
  .title h1 {
    font-size: 18px;
  }
  .project-copy p {
    font-size: 12px;
  }
  .conversations {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    padding: 10px 14px;
  }
  h2 span,
  .conversations:not(.expanded) :is(.sessions, .aside-hint, .pages, .mission) {
    display: none;
  }
  .toggle {
    display: flex;
    align-items: center;
    gap: 4px;
    min-height: 34px;
  }
  .toggle[aria-expanded='true'] svg {
    transform: rotate(180deg);
  }
  header {
    justify-content: flex-start;
    margin: 0;
    padding: 0;
  }
  .new {
    width: auto;
    min-height: 34px;
  }
  .sessions,
  .conversations p,
  .pages,
  .conversations .page-message,
  .mission {
    grid-column: 1/-1;
  }
  .sessions {
    display: flex;
    overflow-x: auto;
    min-height: 0;
    margin-top: 6px;
  }
  .sessions button {
    flex: none;
    min-width: 145px;
    max-width: 195px;
    padding: 8px;
  }
  .sessions time {
    font-size: 11px;
    margin-top: 2px;
  }
  .session-name {
    display: block;
    white-space: nowrap;
    text-overflow: ellipsis;
  }
  .aside-hint {
    margin: 5px 0;
  }
  .pages {
    justify-content: center;
    gap: 14px;
    padding: 2px 0;
  }
  .mission {
    display: flex;
    align-items: baseline;
    gap: 8px;
    font-size: 12px;
    padding: 6px 0 0;
  }
  .mission strong {
    white-space: nowrap;
    padding: 0;
    border: 0;
    gap: 4px;
  }
  .mission p {
    margin: 0;
  }
}
@media (max-width: 585px) {
  .actions {
    flex-basis: 100%;
    justify-content: center;
  }
  .actions .btn {
    flex: 1;
  }
  .title {
    gap: 6px;
  }
  .actions .btn {
    font-size: 12px;
  }
}
@media (max-width: 835px) {
  .views:has(:nth-child(7)) button svg {
    display: none;
  }
  .views button {
    padding-inline: 4px;
  }
}
@media (max-width: 640px) {
  .views button svg {
    display: none;
  }
  .views button {
    flex: 1 1 auto;
    font-size: 13px;
  }
}
@media (max-width: 550px) {
  .views:has(:nth-child(7)) {
    display: grid;
    grid-template-columns: repeat(12, minmax(0, 1fr));
  }
  .views:has(:nth-child(7)) button {
    grid-column: span 3;
  }
  .views:has(:nth-child(7)) button:nth-child(n + 5) {
    grid-column: span 4;
  }
}
@media (max-width: 390px) {
  .views:not(:has(:nth-child(7))) {
    display: grid;
    grid-template-columns: repeat(6, minmax(0, 1fr));
  }
  .views:not(:has(:nth-child(7))) button {
    grid-column: span 2;
  }
  .views:not(:has(:nth-child(7))) button:nth-child(n + 4) {
    grid-column: span 3;
  }
}
@media (max-width: 410px) {
  .views button {
    padding-inline: 1px;
    font-size: 12px;
  }
  .summary img {
    display: none;
  }
  .mission strong {
    display: none;
  }
  .conversations {
    padding-inline: 12px;
  }
}
</style>
