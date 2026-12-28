<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import {
  Check,
  Copy,
  LoaderCircle,
  MessageCircle,
  RefreshCw,
  SendHorizontal,
  Square,
  WifiOff,
} from '@lucide/vue'
import { ElMessage } from 'element-plus'
import { scenePresentation } from '../content'
import type { Scenario } from '../api/catalog'
import { ApiError, apiError } from '../api/http'
import { interview } from '../api/interview'
import { useCatalog } from '../stores/catalog'
import PixelAvatar from './PixelAvatar.vue'

const props = defineProps<{
  scene: Scenario
  project?: { id: number; sessionId?: string; hasHistory: boolean }
}>()
const emit = defineEmits<{
  busy: [value: boolean]
  finished: [id: string]
  review: [id: string]
  refresh: []
}>()
const catalog = useCatalog()
const contact = computed(() => scenePresentation(props.scene.id))
const question = ref('')
const prompt = ref<HTMLTextAreaElement>()
const answer = ref('')
const sessionId = ref(props.project?.sessionId ?? '')
const projectId = ref(props.project ? String(props.project.id) : '')
const executionId = ref('')
const phase = ref<'ready' | 'streaming' | 'done' | 'failed'>('ready')
const problem = shallowRef<ApiError>()
const busy = computed(() => phase.value === 'streaming')
const committed = computed(() => problem.value?.code === 'FIRST_TURN_ALREADY_COMMITTED')
const stale = computed(
  () =>
    !!props.project &&
    [
      'PROJECT_ARCHIVED',
      'PROJECT_SCENARIO_UNAVAILABLE',
      'PROJECT_NOT_FOUND',
      'WRONG_SESSION',
      'SESSION_PROJECT_MISMATCH',
    ].includes(problem.value?.code ?? ''),
)
const canRetry = computed(() => !props.project?.hasHistory && !committed.value && !stale.value)
let active: AbortController | undefined

function fillExample() {
  question.value = contact.value.question
  prompt.value?.focus()
}

function reset() {
  if (busy.value) return
  phase.value = 'ready'
  question.value = answer.value = sessionId.value = projectId.value = executionId.value = ''
  problem.value = undefined
}

function newSessionId() {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  // 非 HTTPS 的局域网开发地址可能没有 randomUUID。
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
}

async function send() {
  if (
    !question.value.trim() ||
    busy.value ||
    (phase.value === 'failed' && !canRetry.value) ||
    !catalog.online ||
    phase.value === 'done'
  )
    return
  sessionId.value ||= newSessionId()
  phase.value = 'streaming'
  emit('busy', true)
  answer.value = ''
  problem.value = undefined
  const controller = new AbortController()
  active = controller
  const timeout = window.setTimeout(() => controller.abort('timeout'), 120_000)
  try {
    const reply = await interview(
      {
        sessionId: sessionId.value,
        message: question.value.trim(),
        scenarioId: props.scene.id,
        projectId: props.project?.id,
      },
      {
        signal: controller.signal,
        hasHistory: props.project?.hasHistory,
        onHeaders(headers) {
          if (!props.project) projectId.value = headers.get('X-Project-Id') || projectId.value
          executionId.value = headers.get('X-Execution-Id') || ''
        },
        onDelta(text) {
          answer.value += text
        },
      },
    )
    answer.value = reply.content
    if (!projectId.value && reply.projectId != null) projectId.value = String(reply.projectId)
    phase.value = 'done'
    if (props.project) emit('finished', sessionId.value)
  } catch (error) {
    const expired = controller.signal.reason === 'timeout'
    problem.value = controller.signal.aborted
      ? new ApiError(
          expired ? 'TIMEOUT' : 'CANCELED',
          expired ? '等待回答超时，请核对执行记录。' : '已停止接收，回答可能尚未保存。',
        )
      : apiError(error)
    phase.value = 'failed'
  } finally {
    window.clearTimeout(timeout)
    active = undefined
    emit('busy', false)
  }
}

async function copyIds() {
  try {
    const lines = ['会话 ' + sessionId.value]
    if (projectId.value) lines.push('项目 ' + projectId.value)
    if (executionId.value) lines.push('执行 ' + executionId.value)
    await navigator.clipboard.writeText(lines.join('\n'))
    ElMessage.success('已复制编号')
  } catch {
    ElMessage.info('浏览器不允许复制，请展开编号手动复制。')
  }
}

onBeforeUnmount(() => active?.abort())
</script>

<template>
  <section class="panel trial" :aria-label="project ? '项目访谈' : '单轮试访'">
    <header>
      <PixelAvatar :kind="scene.id" />
      <div>
        <h2>{{ contact.person }}</h2>
        <span class="muted">AI 甲方 · {{ contact.role }}</span>
      </div>
      <span class="trial-label">{{
        project ? (project.hasHistory ? '继续访谈' : '首次提问') : '单轮试访'
      }}</span>
    </header>
    <div v-if="!catalog.online && phase === 'ready'" class="offline">
      <WifiOff :size="26" />
      <h3>当前为离线预览</h3>
      <p>启动 DevArena 后端，连接后即可发送问题。</p>
      <button class="btn" :disabled="catalog.checking" @click="catalog.refresh()">
        <RefreshCw :size="15" />重新连接
      </button>
    </div>
    <form v-else-if="phase === 'ready'" @submit.prevent="send">
      <label for="question">{{ project?.hasHistory ? '接下来想追问什么？' : '你想先了解什么？' }}</label>
      <button v-if="!project?.hasHistory" type="button" class="sample" @click="fillExample">
        <MessageCircle :size="16" /><span>{{ contact.question }}</span>
      </button>
      <div class="composer">
        <textarea
          id="question"
          v-model="question"
          ref="prompt"
          rows="4"
          maxlength="4000"
          placeholder="输入你想问甲方的问题…"
          @keydown.ctrl.enter.prevent="send"
          @keydown.meta.enter.prevent="send"
        ></textarea>
        <div class="send-bar">
          <span class="muted">{{ question.length }} / 4000</span>
          <button class="btn primary" :disabled="!question.trim()" type="submit">
            发送问题<SendHorizontal :size="16" />
          </button>
        </div>
      </div>
      <p v-if="project" class="hint">
        完整问答将保存在本项目中。使用真实模型会消耗额度，追问时会发送最近的对话上下文。
      </p>
      <p v-else class="hint">
        本次只试访一轮。使用真实模型会消耗额度，启用 MySQL 时还会创建练习并保存完整问答。
      </p>
    </form>
    <div v-else class="exchange">
      <div class="question">{{ question.trim() }}</div>
      <div v-if="answer || busy" class="answer" :class="{ incomplete: problem }">
        <span v-if="!answer" class="thinking"><LoaderCircle class="spin" :size="16" />正在回答…</span>
        <template v-else>{{ answer }}<span v-if="busy" class="caret"></span></template>
      </div>
      <div v-if="problem" class="error-message" role="alert">
        <strong v-if="answer">以上片段未确认完成。</strong>
        <p>{{ problem.message }}</p>
        <code>{{ problem.code }}</code>
      </div>
      <div class="trial-actions">
        <span v-if="phase === 'done'" class="complete" role="status"><Check :size="16" />已完成</span>
        <button v-if="busy" class="btn" @click="active?.abort()"><Square :size="13" />停止接收</button>
        <template v-else>
          <button
            v-if="problem && canRetry"
            class="btn primary"
            :disabled="!catalog.online"
            @click="send"
          >
            用原会话重试
          </button>
          <template v-if="project">
            <button v-if="stale" class="btn" @click="$emit('refresh')">刷新项目</button>
            <button
              v-else
              class="btn"
              :class="{ primary: !problem }"
              @click="$emit('review', sessionId)"
            >
              {{ problem ? '核对会话记录' : '继续访谈' }}
            </button>
          </template>
          <template v-else>
            <button class="btn" @click="reset">重新试访</button>
            <RouterLink
              v-if="projectId && /^[1-9][0-9]*$/.test(projectId)"
              class="btn primary"
              :to="{ name: 'project', params: { id: projectId }, query: { session: sessionId } }"
              >进入项目</RouterLink
            >
          </template>
        </template>
      </div>
      <details class="identifiers">
        <summary>{{ project ? '访谈编号' : '试访编号' }}</summary>
        <p>会话 {{ sessionId }}</p>
        <p v-if="projectId">项目 {{ projectId }}</p>
        <p v-if="executionId">执行 {{ executionId }}</p>
        <button class="link-btn" @click="copyIds"><Copy :size="14" />复制编号</button>
      </details>
      <p v-if="project && problem && !stale" class="hint">
        {{ canRetry ? '首轮重试会沿用原问题和会话编号。' : '请先核对已保存的消息，避免重复提问。' }}
      </p>
      <p class="hint" v-else-if="!project && committed">
        服务器已保存首轮回答。请用试访编号回查记录，重新试访会创建新会话。
      </p>
      <p class="hint" v-else-if="!project && problem">
        重试将沿用原问题和会话编号。重新试访会使用新编号，请先核对已保存的记录。
      </p>
    </div>
  </section>
</template>

<style scoped>
.trial {
  padding: 24px;
  min-width: 0;
}
label + .composer {
  margin-top: 14px;
}
.trial header,
.sample,
.send-bar,
.trial-actions,
.complete,
.thinking {
  display: flex;
  align-items: center;
  gap: 9px;
}
header {
  border-bottom: 1px solid var(--line);
  padding-bottom: 19px;
  margin-bottom: 24px;
}
header .avatar {
  width: 42px;
  height: 42px;
  margin-right: 3px;
}
header h2 {
  font-size: 17px;
  margin-bottom: 2px;
}
header span,
.send-bar span {
  font-size: 12px;
}
.trial-label {
  margin-left: auto;
  color: var(--primary-text);
  background: var(--primary-soft);
  padding: 5px 9px;
  border-radius: 7px;
  white-space: nowrap;
}
form label {
  display: block;
  font-weight: 600;
  font-size: 16px;
}
.sample {
  color: var(--primary-text);
  font-size: 13px;
  text-align: left;
  line-height: 1.6;
  margin: 14px 0 18px;
}
.sample:hover span {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.composer {
  padding: 14px;
  border: 1px solid var(--border);
  border-radius: 12px;
}
.composer:focus-within {
  border-color: var(--primary);
  box-shadow: 0 0 0 3px #8160ee16;
}
textarea {
  min-height: 100px;
  resize: vertical;
  border: 0;
  background: none;
  width: 100%;
  line-height: 1.65;
  outline: none;
}
textarea::placeholder {
  color: var(--subtle);
}
.send-bar {
  justify-content: space-between;
  margin-top: 10px;
}
.hint {
  color: var(--muted);
  font-size: 12px;
  margin-top: 16px;
  line-height: 1.8;
}
.offline {
  display: grid;
  justify-items: center;
  gap: 13px;
  padding: 24px 0;
  color: var(--muted);
  text-align: center;
  line-height: 1.7;
}
.offline h3 {
  color: var(--ink);
}
.question,
.answer {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  width: fit-content;
  max-width: 95%;
  padding: 13px 16px;
  line-height: 1.75;
  border-radius: 13px;
}
.question {
  margin: 0 0 18px auto;
  background: var(--primary-soft);
  border-top-right-radius: 2px;
}
.answer {
  background: var(--canvas);
  border-top-left-radius: 2px;
}
.incomplete {
  color: var(--muted);
}
.caret {
  display: inline-block;
  margin-left: 2px;
  width: 2px;
  height: 14px;
  background: var(--primary-text);
}
.thinking,
.complete {
  font-size: 13px;
  color: var(--muted);
}
.complete {
  color: var(--success);
  margin-right: auto;
}
.trial-actions {
  margin-top: 22px;
  justify-content: flex-end;
  flex-wrap: wrap;
}
.error-message {
  background: var(--warning-soft);
  color: var(--warning);
  line-height: 1.7;
  padding: 13px 16px;
  margin-top: 14px;
  border-radius: 10px;
  overflow-wrap: anywhere;
}
.error-message code {
  font-size: 12px;
}
.identifiers {
  margin-top: 20px;
  padding-top: 15px;
  border-top: 1px solid var(--line);
  color: var(--muted);
  font-size: 13px;
  line-height: 1.8;
  overflow-wrap: anywhere;
}
.identifiers summary {
  cursor: pointer;
}
.identifiers p {
  margin-top: 6px;
}
.identifiers button {
  margin-top: 11px;
}
@media (max-width: 1100px) {
  .trial {
    padding: 18px;
  }
}
</style>
