<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef } from 'vue'
import { ChevronDown, MessagesSquare, RefreshCw } from '@lucide/vue'
import { listMessages, type SavedMessage } from '../api/projects'
import { apiError, type ApiError } from '../api/http'
import type { Scenario } from '../api/catalog'
import { localTime } from '../projects'
import { scenePresentation } from '../content'
import InterviewPanel from './InterviewPanel.vue'

const props = defineProps<{
  projectId: number
  sessionId?: string
  scene?: Scenario
  scenarioId: string
}>()
defineEmits<{
  review: [id: string]
  finished: [id: string]
  busy: [active: boolean]
  refresh: []
  back: []
}>()
const messages = shallowRef<SavedMessage[]>([])
const pending = ref(false)
const more = ref(false)
const error = shallowRef<ApiError>()
const transcript = ref<HTMLElement>()
const contact = computed(() => scenePresentation(props.scenarioId))
const controller = new AbortController()
const limit = 40
const complete = computed(
  () =>
    messages.value.length % 2 === 0 &&
    messages.value.every(
      (message, i) =>
        message.sequenceNo === i + 1 && message.role === (i % 2 === 0 ? 'USER' : 'ASSISTANT'),
    ),
)

// 父组件以会话编号为 key。切换会话时停止旧请求，每次从最后显示的序号向后加载。
async function load() {
  if (!props.sessionId || pending.value) return
  pending.value = true
  error.value = undefined
  try {
    const batch = await listMessages(
      props.projectId,
      props.sessionId,
      messages.value.at(-1)?.sequenceNo ?? 0,
      limit + 1,
      controller.signal,
    )
    if (controller.signal.aborted) return
    more.value = batch.length > limit
    messages.value = [...messages.value, ...batch.slice(0, limit)]
    await nextTick()
    if (transcript.value) transcript.value.scrollTop = transcript.value.scrollHeight
  } catch (reason) {
    if (!controller.signal.aborted) error.value = apiError(reason)
  } finally {
    if (!controller.signal.aborted) pending.value = false
  }
}
void load()
onBeforeUnmount(() => controller.abort())
</script>

<template>
  <div class="session">
    <section v-if="sessionId" class="panel history">
      <header>
        <h2><MessagesSquare :size="18" />会话记录</h2>
        <span class="muted">{{ messages.length }} 条消息</span>
      </header>
      <div
        v-if="messages.length"
        class="transcript"
        ref="transcript"
        role="region"
        aria-label="已保存的问答"
        tabindex="0"
      >
        <article v-for="message in messages" :key="message.id">
          <div class="who">
            <strong :class="{ client: message.role === 'ASSISTANT' }">{{
              message.role === 'USER' ? '我' : contact.person
            }}</strong>
            <time :datetime="message.createdAt">{{ localTime(message.createdAt) }}</time>
          </div>
          <p>{{ message.content }}</p>
        </article>
      </div>
      <div v-if="error" class="notice" role="alert">
        <span>{{ error.message }}</span>
        <button v-if="error.code === 'CONVERSATION_NOT_FOUND'" class="link-btn" @click="$emit('back')">
          回到最近会话
        </button>
        <button v-else class="link-btn" @click="load"><RefreshCw :size="15" />重新读取</button>
      </div>
      <p v-else-if="pending" class="notice" role="status">正在读取会话…</p>
      <button v-else-if="more" class="link-btn more" @click="load">
        加载后续记录<ChevronDown :size="15" />
      </button>
      <p v-else-if="!complete" class="notice warning-text">历史问答不完整。请检查记录后再继续访谈。</p>
      <p v-else-if="!messages.length" class="notice">这段会话还没有保存问答。</p>
      <details>
        <summary>会话编号</summary>
        <p>{{ sessionId }}</p>
      </details>
    </section>
    <InterviewPanel
      v-if="scene && !pending && !error && !more && complete"
      :scene="scene"
      :project="{ id: projectId, sessionId, hasHistory: messages.length > 0 }"
      @busy="$emit('busy', $event)"
      @finished="$emit('finished', $event)"
      @review="$emit('review', $event)"
      @refresh="$emit('refresh')"
    />
    <div v-else-if="!scene && !sessionId" class="panel page-message">这个项目还没有访谈记录。</div>
  </div>
</template>

<style scoped>
.session {
  display: grid;
  gap: 16px;
  min-width: 0;
  grid-template-columns: minmax(0, 1fr);
}
.history {
  padding: 21px 24px 16px;
  min-width: 0;
}
header,
h2,
.who,
.notice {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
}
header {
  justify-content: space-between;
  border-bottom: 1px solid var(--line);
  padding-bottom: 15px;
  font-size: 13px;
}
h2 {
  font-size: 16px;
}
h2 svg,
.client {
  color: var(--primary-text);
}
.transcript {
  max-height: 340px;
  overflow: auto;
  scrollbar-width: thin;
  overscroll-behavior: contain;
}
.transcript:focus-visible {
  outline: 2px solid var(--primary);
  outline-offset: 2px;
}
article {
  padding: 17px 5px 15px 0;
  overflow-wrap: anywhere;
}
article + article {
  border-top: 1px solid var(--line);
}
.who {
  font-size: 13px;
}
time,
details {
  font-size: 12px;
  color: var(--muted);
}
article p {
  white-space: pre-wrap;
  line-height: 1.8;
  margin-top: 7px;
  color: var(--text);
}
.notice,
.more {
  margin: 15px 0;
  line-height: 1.7;
}
details {
  border-top: 1px solid var(--line);
  padding-top: 12px;
  overflow-wrap: anywhere;
}
summary {
  cursor: pointer;
}
details p {
  margin-top: 7px;
}
@media (max-width: 700px) {
  .history {
    padding: 17px;
  }
  .transcript {
    max-height: 51vh;
  }
}
</style>
