<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ChevronLeft, ChevronRight } from '@lucide/vue'
import { getConversation, listConversations } from '../api/projects'
import { completeHistory, conversationName } from '../projects'
import { useResource } from '../composables/useResource'
import type { Proposal } from '../changes'
import ArenaSelect from './ArenaSelect.vue'

const props = defineProps<{ projectId: number; disabled: boolean }>()
const evidence = defineModel<Proposal['evidence']>()
const size = 12
const offset = ref(0)
const selected = ref('')
const cursors = ref<number[]>([])
const message = ref<number>()
const quote = ref('')
const answerInput = ref<HTMLTextAreaElement>()
const {
  data: sessions,
  problem: sessionError,
  reload: reloadSessions,
} = useResource(
  () => offset.value,
  (start, signal) => listConversations(props.projectId, start, size + 1, signal),
)
// 多读取的一条会话仅用于判断下一页，不能作为当前页的默认引用来源。
const visibleSessions = computed(() => sessions.value?.slice(0, size) ?? [])
const sessionOptions = computed(() =>
  visibleSessions.value.map((s) => ({
    value: s.sessionId,
    label: conversationName(s) + ' · ' + s.sessionId.slice(0, 8),
  })),
)
const sessionId = computed(
  () =>
    (visibleSessions.value.find((s) => s.sessionId === selected.value) ?? visibleSessions.value[0])
      ?.sessionId,
)
watch(
  sessionId,
  () => {
    cursors.value = []
  },
  { flush: 'sync' },
)
const {
  data: conversation,
  problem: messageError,
  reload: reloadMessages,
} = useResource(
  () => (sessionId.value ? { id: sessionId.value, before: cursors.value.at(-1) } : undefined),
  async (key, signal) => {
    const result = await getConversation(props.projectId, key.id, signal, key.before)
    if (!completeHistory(result.messages, result.hasEarlier)) throw new Error('会话消息有缺失')
    return result
  },
)
const answers = computed(
  () => conversation.value?.messages.filter((m) => m.role === 'ASSISTANT').reverse() ?? [],
)
const answer = computed(() => answers.value.find((m) => m.id === message.value) ?? answers.value[0])
const answerOptions = computed(() =>
  answers.value.map((a) => ({
    value: a.id,
    label:
      '第 ' +
      a.sequenceNo / 2 +
      ' 轮 · ' +
      (a.content.length > 44 ? a.content.slice(0, 44) + '…' : a.content),
  })),
)
watch(
  answer,
  (row) => {
    quote.value = row && row.content.length <= 600 ? row.content : ''
  },
  { immediate: true },
)
watch(
  [answer, quote],
  ([row, text]) => {
    evidence.value = row ? { id: row.id, answer: row.content, quote: text } : undefined
  },
  { immediate: true },
)
function earlier() {
  const first = conversation.value?.messages[0]
  if (first && conversation.value?.hasEarlier) cursors.value.push(first.sequenceNo)
}
function excerpt() {
  const field = answerInput.value
  if (field && field.selectionEnd > field.selectionStart)
    quote.value = field.value.slice(field.selectionStart, field.selectionEnd)
}
</script>
<template>
  <div class="picker">
    <div v-if="sessionError" role="alert">
      {{ sessionError.message }}
      <button type="button" class="link-btn" @click="reloadSessions">重新读取会话</button>
    </div>
    <p v-else-if="!sessions" role="status">正在读取会话…</p>
    <template v-else>
      <div class="line">
        <label for="change-session">来源会话</label>
        <div v-if="offset || sessions.length > size" class="pages">
          <button
            class="icon-btn"
            type="button"
            aria-label="上一页来源会话"
            :disabled="disabled || !offset"
            @click="offset -= size"
          >
            <ChevronLeft :size="14" />
          </button>
          第 {{ offset / size + 1 }} 页
          <button
            class="icon-btn"
            type="button"
            aria-label="下一页来源会话"
            :disabled="disabled || sessions.length <= size"
            @click="offset += size"
          >
            <ChevronRight :size="14" />
          </button>
        </div>
      </div>
      <ArenaSelect
        v-if="sessions.length"
        id="change-session"
        :model-value="sessionId"
        :options="sessionOptions"
        :disabled="disabled"
        @update:model-value="selected = $event"
      />
      <p v-if="!sessionId" class="muted">还没有可用的访谈，请取消引用。</p>
      <div v-else-if="messageError" role="alert">
        {{ messageError.message }}
        <button type="button" class="link-btn" @click="reloadMessages">重新读取回答</button>
      </div>
      <p v-else-if="!conversation" role="status">正在读取已保存的回答…</p>
      <p v-else-if="!answer" class="muted">该会话还没有回答，请选择其他会话。</p>
      <template v-else>
        <div class="line">
          <label for="change-answer">甲方回答</label>
          <div v-if="conversation.hasEarlier || cursors.length" class="pages">
            <button
              type="button"
              class="link-btn"
              :disabled="disabled || !conversation.hasEarlier"
              @click="earlier"
            >
              更早回答
            </button>
            <button
              type="button"
              class="link-btn"
              :disabled="disabled || !cursors.length"
              @click="cursors.pop()"
            >
              较新回答
            </button>
          </div>
        </div>
        <ArenaSelect
          id="change-answer"
          :model-value="answer.id"
          :options="answerOptions"
          :disabled="disabled"
          @update:model-value="message = $event"
        />
        <textarea
          ref="answerInput"
          :value="answer.content"
          rows="3"
          readonly
          aria-label="甲方回答原文"
        ></textarea>
        <div class="line">
          <label for="change-quote">引用片段</label>
          <button type="button" class="link-btn" :disabled="disabled" @click="excerpt">
            引用选中文字
          </button>
        </div>
        <textarea
          id="change-quote"
          v-model="quote"
          :readonly="disabled"
          rows="2"
          required
          placeholder="从上方回答中选择一段连续的原文"
        ></textarea>
        <p
          :class="{
            'warning-text': !quote.trim() || !answer.content.includes(quote) || quote.length > 600,
          }"
        >
          {{ quote.length }} / 600 · 只能引用所选回答中的连续原文
        </p>
      </template>
    </template>
  </div>
</template>
<style scoped>
.picker {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 8px;
  background: var(--canvas);
  border-radius: 10px;
  padding: 12px;
  font-size: 13px;
}
.line,
.pages {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  flex-wrap: wrap;
}
label {
  font-weight: 550;
  color: var(--ink);
}
textarea {
  width: 100%;
  min-width: 0;
  display: block;
  background: var(--surface);
  border: 1px solid var(--border);
  color: var(--ink);
  padding: 8px;
  border-radius: 8px;
  resize: vertical;
}
textarea:focus {
  outline: 2px solid var(--primary);
}
textarea[readonly] {
  color: var(--text);
}
</style>
