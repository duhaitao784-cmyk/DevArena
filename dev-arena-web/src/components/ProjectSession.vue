<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import {
  CheckCheck,
  Copy,
  Hash,
  LoaderCircle,
  MessageCircle,
  PenLine,
  ScanSearch,
  SendHorizontal,
  Square,
} from '@lucide/vue'
import { ElDialog, ElMessage } from 'element-plus'
import type { Conversation } from '../api/projects'
import type { Scenario } from '../api/catalog'
import { useProjectInterview } from '../composables/useProjectInterview'
import { conversationName } from '../projects'
import { bundledDemo, javaPractice, scenePresentation } from '../content'
import ConversationDialog from './ConversationDialog.vue'
import InterviewTranscript from './InterviewTranscript.vue'
import PixelAvatar from './PixelAvatar.vue'
import type { ClientTask } from '../api/clientTasks'

const props = defineProps<{
  projectId: number
  scenarioId: string
  sessionId?: string
  listed?: Conversation
  letter?: ClientTask
  scene?: Scenario
}>()
const emit = defineEmits<{
  finished: [id: string]
  busy: [active: boolean]
  refresh: []
  back: []
  requirements: []
}>()
const draft = defineModel<string>('draft', { required: true })
const {
  sessionId,
  current,
  messages,
  hasEarlier,
  loading,
  historyError,
  complete,
  last,
  load,
  named,
  submitted,
  answer,
  executionId,
  streaming,
  checking,
  busy,
  ready,
  error,
  stale,
  canRetry,
  notice,
  confirmed,
  recoverable,
  send,
  stop,
  verify,
} = useProjectInterview(props, (id) => emit('finished', id))
const contact = computed(() => scenePresentation(props.scenarioId))
const sampleQuestion = computed(() =>
  props.letter?.lastDelivery
    ? '上次交付验收的结果如何？请说说你的反馈。'
    : props.letter
      ? '目前最多可以提前几天预约？这次想改到几天，之前订好的座位怎么办？'
      : contact.value.question,
)
const editing = ref(false)
const showIds = ref(false)
const prompt = ref<HTMLTextAreaElement>()
// 直接打开历史链接时，会话可能不在当前页。改名响应也比旧列表更新。
const item = computed(() => current.value ?? props.listed)
watch(
  () => props.listed,
  (row) => {
    if (row?.sessionId === sessionId.value) current.value = row
  },
)
const title = computed(() =>
  item.value ? conversationName(item.value) : sessionId.value ? '访谈记录' : '新会话',
)
const pendingLabel = computed(() =>
  streaming.value ? '' : checking.value ? '正在核对' : error.value ? '未确认' : '未保存',
)
const status = computed(() => {
  if (streaming.value) return '正在回答…'
  if (checking.value) return '正在核对记录…'
  if (confirmed.value && draft.value) return '上一轮已保存'
  return notice.value
})
const ids = computed(() =>
  [
    `项目 ${props.projectId}`,
    `会话 ${sessionId.value}`,
    ...(executionId.value ? [`执行 ${executionId.value}`] : []),
  ].join('\n'),
)

watch(busy, (active) => emit('busy', active))
async function submit(event?: KeyboardEvent) {
  if (
    event?.isComposing ||
    !ready.value ||
    !props.scene ||
    !draft.value.trim() ||
    draft.value.length > 4000
  )
    return
  const question = draft.value
  draft.value = ''
  await send(question)
  await nextTick()
  if (ready.value) prompt.value?.focus({ preventScroll: true })
}
function sample() {
  draft.value = sampleQuestion.value
  prompt.value?.focus()
}
function recoverQuestion() {
  draft.value = recoverable.value
  recoverable.value = ''
  prompt.value?.focus()
}
function saved(conversation: Conversation) {
  editing.value = false
  named(conversation)
  ElMessage.success('会话名称已保存')
}
async function copyIds() {
  try {
    await navigator.clipboard.writeText(ids.value)
    ElMessage.success('已复制编号')
  } catch {
    ElMessage.info('无法访问剪贴板，请选中编号手动复制。')
  }
}
</script>

<template>
  <section class="panel session" aria-label="项目访谈">
    <header>
      <PixelAvatar :kind="scenarioId" />
      <div class="heading">
        <div class="name">
          <h2 :title="title">{{ title }}</h2>
          <button
            v-if="scene && !historyError && !error"
            class="icon-btn"
            :aria-label="sessionId ? '重命名会话' : '命名会话'"
            :title="sessionId ? '重命名会话' : '命名会话'"
            :disabled="busy || loading"
            @click="editing = true"
          >
            <PenLine :size="15" />
          </button>
        </div>
        <p class="muted">
          {{ contact.person }} · {{ contact.role
          }}<span v-if="last && complete"> · 共 {{ last / 2 }} 轮</span>
        </p>
      </div>
      <button
        v-if="sessionId && last && ready && scene"
        class="link-btn analyze"
        aria-label="分析需求"
        title="分析需求"
        @click="$emit('requirements')"
      >
        <ScanSearch :size="17" /><span>分析需求</span>
      </button>
      <button
        v-if="sessionId && !historyError"
        class="icon-btn"
        title="访谈编号"
        aria-label="访谈编号"
        @click="showIds = true"
      >
        <Hash :size="17" />
      </button>
    </header>

    <InterviewTranscript
      :scenario-id="scenarioId"
      :messages="messages"
      :earlier="hasEarlier"
      :loading="loading"
      :busy="busy"
      :question="submitted"
      :answer="answer"
      :streaming="streaming"
      :pending-label="pendingLabel"
      @older="load"
    >
      <div v-if="loading" class="page-message" role="status">正在读取会话…</div>
      <div v-else-if="!historyError && scene" class="welcome">
        <div class="portrait"><PixelAvatar :kind="scenarioId" /></div>
        <h3 v-if="letter">王经理 · {{ letter.title }}</h3>
        <h3 v-else>和{{ contact.person }}开始访谈</h3>
        <p v-if="letter">{{ letter.message }}</p>
        <p v-else>
          {{
            sessionId
              ? '这段会话还没有保存问答。'
              : '直接提问会用第一个问题自动命名，也可以先点标题旁的铅笔。'
          }}
        </p>
        <button class="sample" :disabled="!!draft.trim()" @click="sample">
          <MessageCircle :size="16" />{{ sampleQuestion }}
        </button>
      </div>
      <div v-else-if="!historyError" class="page-message">
        {{ sessionId ? '这段会话还没有保存问答。' : '这个项目还没有访谈记录。' }}
      </div>
    </InterviewTranscript>

    <div v-if="historyError" class="issue" role="alert">
      <p>{{ historyError.message }}</p>
      <button
        v-if="historyError.code === 'CONVERSATION_NOT_FOUND'"
        class="link-btn"
        @click="$emit('back')"
      >
        回到最近会话
      </button>
      <button v-else class="link-btn" @click="load">重新读取</button>
    </div>
    <div v-else-if="!complete" class="issue" role="alert">历史问答不完整。请检查记录后再继续访谈。</div>
    <div v-else-if="error && !busy" class="issue" role="alert">
      <p>
        {{ error.message }} <code>{{ error.code }}</code>
      </p>
      <p v-if="!canRetry && !stale">请先核对已保存的消息，避免重复提问。</p>
      <div class="recovery">
        <button v-if="stale" class="btn" @click="$emit('refresh')">刷新项目</button>
        <template v-else>
          <button class="btn" @click="verify">核对会话记录</button>
          <button v-if="canRetry" class="btn primary" @click="send(submitted)">用原会话重试</button>
        </template>
      </div>
    </div>
    <form v-else-if="scene && (!loading || messages.length)" @submit.prevent="submit()">
      <div v-if="status" role="status" class="status" :class="{ confirmed }">
        <LoaderCircle v-if="busy" class="spin" :size="14" /><CheckCheck
          v-else-if="confirmed"
          :size="15"
        />{{ status }}
        <button v-if="recoverable && !draft" type="button" class="link-btn" @click="recoverQuestion">
          取回问题
        </button>
      </div>
      <div class="composer">
        <textarea
          id="question"
          ref="prompt"
          v-model="draft"
          rows="2"
          maxlength="4000"
          aria-label="访谈问题"
          :placeholder="`向${contact.person}提问…`"
          :readonly="!ready"
          @keydown.ctrl.enter.prevent="submit"
          @keydown.meta.enter.prevent="submit"
        ></textarea>
        <div class="send-bar">
          <span class="keys">Ctrl / ⌘ + Enter 发送</span>
          <span class="count">{{ draft.length }} / 4000</span>
          <button v-if="streaming" class="btn" type="button" @click="stop">
            <Square :size="13" />停止接收
          </button>
          <button v-else class="btn primary" :disabled="!ready || !draft.trim()" type="submit">
            {{ checking ? '正在核对' : '发送问题' }}<SendHorizontal :size="16" />
          </button>
        </div>
      </div>
      <p class="hint">
        追问会携带最近 10 轮问答。{{
          javaPractice && scenarioId === 'study-room'
            ? '王经理使用本地演示模型回答，验收使用你的 Java 应用。'
            : bundledDemo
              ? '当前使用本地演示模型。'
              : '使用真实模型会消耗额度。'
        }}
      </p>
    </form>
    <ConversationDialog
      v-if="editing"
      :project-id="projectId"
      :session-id="sessionId || undefined"
      :title="item?.title"
      @saved="saved"
      @close="editing = false"
      @refresh="$emit('refresh')"
    />
    <ElDialog v-model="showIds" title="访谈编号" class="arena-dialog" width="460px" align-center>
      <p class="ids">{{ ids }}</p>
      <template #footer
        ><button class="btn" @click="copyIds"><Copy :size="15" />复制编号</button></template
      >
    </ElDialog>
  </section>
</template>

<style scoped>
.session {
  --chat-pad: 22px;
  min-height: 0;
  min-width: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  grid-template-rows: auto minmax(0, 1fr) auto;
}
header,
.name,
.send-bar,
.status,
.recovery,
.sample,
.portrait {
  display: flex;
  align-items: center;
  gap: 9px;
}
header {
  border-bottom: 1px solid var(--line);
  padding: 12px var(--chat-pad);
  gap: 12px;
}
header .avatar {
  width: 40px;
  height: 40px;
}
.heading {
  flex: 1;
  min-width: 0;
}
.name {
  gap: 5px;
}
.name button {
  height: 28px;
  width: 28px;
  color: var(--muted);
}
h2 {
  font-size: 17px;
  text-overflow: ellipsis;
  white-space: nowrap;
  overflow: hidden;
  line-height: 1.5;
}
.heading p {
  font-size: 12px;
  margin-top: 1px;
  line-height: 1.6;
}
.analyze {
  font-size: 13px;
  padding: 8px 4px;
}
@media (max-width: 545px) {
  .analyze span {
    display: none;
  }
}
.welcome {
  text-align: center;
  margin: auto;
  color: var(--muted);
  padding-block: 20px;
  line-height: 1.8;
  font-size: 13px;
}
.portrait {
  margin: 0 auto 12px;
  background: var(--primary-soft);
  padding: 7px;
  width: fit-content;
  border-radius: 50%;
}
.portrait .avatar {
  width: 55px;
  height: 55px;
}
h3 {
  font-size: 18px;
  color: var(--ink);
  margin-bottom: 5px;
}
.sample {
  color: var(--primary-text);
  border: 1px solid var(--border);
  border-radius: 12px;
  max-width: 100%;
  padding: 10px 14px;
  text-align: left;
  line-height: 1.6;
  margin: 17px auto 0;
  font-size: 14px;
}
.sample:hover:not(:disabled) {
  border-color: var(--primary);
  background: var(--primary-soft);
}
form {
  padding: 6px var(--chat-pad) 13px;
}
.status {
  font-size: 12px;
  color: var(--muted);
  gap: 6px;
  margin: 0 0 7px;
  line-height: 1.5;
}
.confirmed {
  color: var(--success);
}
.composer {
  border: 1px solid var(--border);
  padding: 11px 12px 10px 15px;
  border-radius: 13px;
}
.composer:focus-within {
  border-color: var(--primary);
  box-shadow: var(--focus-ring);
}
textarea {
  display: block;
  width: 100%;
  min-height: 48px;
  max-height: 120px;
  field-sizing: content;
  line-height: 1.6;
  outline: none;
  resize: none;
  padding: 0;
  border: 0;
  background: none;
  font-size: 15px;
}
textarea::placeholder {
  color: var(--subtle);
}
.send-bar,
.hint {
  font-size: 12px;
  color: var(--muted);
  line-height: 1.6;
}
.send-bar {
  margin-top: 6px;
  gap: 13px;
}
.send-bar button {
  min-height: 36px;
  padding-inline: 14px;
}
.count {
  margin-left: auto;
}
.hint {
  margin-top: 8px;
  text-align: center;
}
.issue {
  margin: 12px var(--chat-pad) 18px;
  background: var(--warning-soft);
  color: var(--warning);
  border-radius: 10px;
  padding: 12px 15px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.issue button.link-btn {
  margin-top: 5px;
  color: inherit;
  text-decoration: underline;
}
.recovery {
  margin-top: 8px;
  flex-wrap: wrap;
}
.ids {
  line-height: 2;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  color: var(--text);
}
@container (height < 300px) {
  .welcome {
    padding-block: 6px;
  }
  .portrait {
    display: none;
  }
  .sample {
    margin-top: 12px;
  }
}
@media (max-width: 1100px) {
  .session {
    --chat-pad: 16px;
  }
}
@media (max-width: 1000px) {
  .keys {
    display: none;
  }
}
@media (max-width: 720px) {
  .session {
    --chat-pad: 12px;
  }
  header {
    padding-block: 10px;
    gap: 8px;
  }
  h2 {
    font-size: 16px;
  }
  .welcome {
    padding-inline: 8px;
  }
  .hint,
  .count {
    font-size: 11px;
  }
  textarea {
    font-size: 16px;
  }
  .composer {
    padding: 10px;
  }
  .send-bar {
    justify-content: space-between;
  }
  .count {
    margin: 0;
  }
  .send-bar button {
    padding-inline: 12px;
    font-size: 13px;
  }
}
</style>
