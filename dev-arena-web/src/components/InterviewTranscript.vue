<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ArrowDown, ChevronUp, LoaderCircle } from '@lucide/vue'
import type { SavedMessage } from '../api/projects'
import InterviewMessage from './InterviewMessage.vue'

const props = defineProps<{
  scenarioId: string
  messages: SavedMessage[]
  earlier: boolean
  loading: boolean
  busy: boolean
  question: string
  answer: string
  streaming: boolean
  pendingLabel: string
}>()
defineEmits<{ older: [] }>()

const viewport = ref<HTMLElement>()
const feed = ref<HTMLElement>()
const following = ref(true)
function track() {
  const el = viewport.value
  if (el)
    following.value =
      (!props.question && !props.messages.length) ||
      el.scrollHeight - el.scrollTop - el.clientHeight < 36
}
function latest() {
  following.value = true
  if (viewport.value) viewport.value.scrollTop = viewport.value.scrollHeight
}
const resize = new ResizeObserver(() => {
  if (following.value && (props.question || props.messages.length)) latest()
})
onMounted(() => {
  if (feed.value) resize.observe(feed.value)
  if (viewport.value) resize.observe(viewport.value)
})
onBeforeUnmount(() => resize.disconnect())
watch(
  () => props.question,
  (value) => {
    if (value) latest()
  },
  { flush: 'post' },
)

// 从顶部插入更早的问答时，保持原第一条消息在视口内的位置。
watch(
  () => props.messages[0]?.id,
  async (id, previous) => {
    if (id === undefined || previous === undefined) return
    const anchor = feed.value?.querySelector<HTMLElement>(`[data-message="${previous}"]`)
    if (!anchor) return
    const top = anchor.getBoundingClientRect().top
    following.value = false
    await nextTick()
    if (!anchor.isConnected) return latest()
    if (viewport.value) viewport.value.scrollTop += anchor.getBoundingClientRect().top - top
    track()
  },
)
</script>

<template>
  <div class="viewport">
    <div
      ref="viewport"
      class="transcript"
      role="region"
      aria-label="访谈消息"
      tabindex="0"
      @scroll="track"
    >
      <div ref="feed" class="feed">
        <div v-if="earlier" class="previous">
          <button class="link-btn" :disabled="loading || busy" @click="$emit('older')">
            <LoaderCircle v-if="loading" class="spin" :size="14" /><ChevronUp v-else :size="15" />{{
              loading ? '正在读取…' : '加载更早记录'
            }}
          </button>
        </div>
        <slot v-if="!messages.length && !question"></slot>
        <InterviewMessage
          v-for="message in messages"
          :key="message.id"
          :data-message="message.id"
          :scenario-id="scenarioId"
          :role="message.role"
          :content="message.content"
          :created-at="message.createdAt"
        />
        <template v-if="question">
          <InterviewMessage
            :scenario-id="scenarioId"
            role="USER"
            :content="question"
            :status="pendingLabel"
          />
          <InterviewMessage
            v-if="answer || streaming"
            :scenario-id="scenarioId"
            role="ASSISTANT"
            :content="answer"
            :streaming="streaming"
            :status="pendingLabel"
          />
        </template>
      </div>
    </div>
    <button v-if="!following" class="jump btn" @click="latest"><ArrowDown :size="14" />回到最新</button>
  </div>
</template>

<style scoped>
.viewport {
  container-type: size;
  min-height: 0;
  position: relative;
}
.transcript {
  overflow-y: auto;
  overflow-anchor: none;
  scrollbar-width: thin;
  height: 100%;
}
.transcript:focus-visible {
  outline: 2px inset var(--primary);
  outline-offset: -3px;
}
.feed {
  padding: 12px var(--chat-pad);
  min-height: 100%;
  display: flex;
  flex-direction: column;
}
.previous {
  display: flex;
  justify-content: center;
  font-size: 13px;
  padding: 5px 0;
}
.previous button {
  min-height: 30px;
}
.jump {
  position: absolute;
  bottom: 12px;
  left: 50%;
  transform: translateX(-50%);
  padding-inline: 11px;
  min-height: 32px;
  box-shadow: var(--elevated);
  color: var(--primary-text);
  font-size: 13px;
  gap: 4px;
  border-radius: 18px;
}
</style>
