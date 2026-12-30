<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import {
  ArrowRight,
  Check,
  ChevronRight,
  LoaderCircle,
  RefreshCw,
  ScanSearch,
  Sparkles,
} from '@lucide/vue'
import { apiError, type ApiError } from '../api/http'
import { extractRequirements, type requirementSummary } from '../api/requirements'
import { batchFor } from '../requirements'
import { bundledDemo } from '../content'
import { conversationName, projectUnavailable } from '../projects'

const props = defineProps<{
  projectId: number
  summary?: Awaited<ReturnType<typeof requirementSummary>>
  problem?: ApiError
  writable: boolean
}>()
const emit = defineEmits<{
  busy: [value: boolean]
  extracted: [newestId?: number]
  refresh: []
  interview: []
  reload: []
}>()
const session = computed(() => props.summary?.session)
const batch = computed(
  () => session.value && props.summary && batchFor(session.value, props.summary.batchRounds),
)
const working = ref(false)
const outcome = shallowRef<Awaited<ReturnType<typeof extractRequirements>>>()
const failure = shallowRef<ApiError>()
const canExtract = computed(
  () => props.writable && !!batch.value?.next && !working.value && !failure.value,
)
const nextBatch = computed(() => batch.value && batch.value.pending > batch.value.next)
let active = true
onBeforeUnmount(() => {
  active = false
})

async function extract() {
  if (!canExtract.value || !session.value) return
  working.value = true
  outcome.value = undefined
  emit('busy', true)
  try {
    const result = await extractRequirements(props.projectId, session.value.sessionId)
    if (!active) return
    outcome.value = result
    emit('extracted', result.created.at(-1)?.id)
  } catch (error) {
    if (active) failure.value = apiError(error)
  } finally {
    working.value = false
    if (active) emit('busy', false)
  }
}
function check() {
  failure.value = undefined
  emit('reload')
}
</script>
<template>
  <section class="panel analyst" aria-label="AI 需求分析员">
    <div class="main">
      <div class="emblem"><ScanSearch :size="26" /></div>
      <div class="info">
        <div class="line">
          <h2>AI 需求分析员</h2>
          <button
            v-if="session"
            class="conversation"
            :disabled="working"
            :title="session.sessionId"
            @click="$emit('interview')"
          >
            <span>{{ conversationName(session) }}</span><ChevronRight :size="14" />
          </button>
        </div>
        <div v-if="problem" class="error" role="alert">
          {{ problem.message }}
          <button class="link-btn" @click="$emit('reload')">重新读取</button>
        </div>
        <p v-else-if="!summary" role="status">正在读取分析进度…</p>
        <p v-else-if="!session || batch?.total === 0">
          {{
            writable
              ? '先在访谈中保存一轮问答，再从甲方回答中提取需求。'
              : '当前会话还没有已保存的问答。'
          }}
        </p>
        <p v-else-if="!batch" class="error" role="alert">问答记录与分析进度不一致，请刷新后核对会话。</p>
        <div v-else class="progress">
          <span>已分析 {{ batch.analyzed }} / {{ batch.total }} 轮</span>
          <span class="track" aria-hidden="true"
            ><span :style="{ width: (batch.analyzed / batch.total) * 100 + '%' }"></span
          ></span>
          <span v-if="batch.pending"
            >待分析 {{ batch.pending }} 轮<span v-if="nextBatch"> · 本次 {{ batch.next }} 轮</span></span
          >
          <span v-else class="done"><Check :size="15" />已全部分析</span>
        </div>
      </div>
      <div v-if="writable" class="controls">
        <template v-if="batch?.pending">
          <p>
            仅分析本会话已保存的问答<br />{{
              bundledDemo ? '由本地演示模型提取' : '使用真实模型会消耗额度'
            }}
          </p>
          <button class="btn primary" :disabled="!canExtract" @click="extract">
            <LoaderCircle v-if="working" class="spin" :size="17" /><Sparkles v-else :size="17" />
            {{ working ? '分析中…' : outcome?.hasMore ? '继续提取' : '提取需求' }}
          </button>
        </template>
        <button v-else-if="summary && (batch || !session)" class="btn" @click="$emit('interview')">
          {{ batch?.total ? '继续访谈' : '前往访谈' }}<ArrowRight :size="16" />
        </button>
      </div>
      <span v-else class="muted">仅可查看</span>
    </div>
    <div v-if="failure" class="notice error" role="alert">
      <p>
        {{ failure.message }}（{{ failure.code }}）<br />请先核对进度和需求清单，避免重复提取。
        <span v-if="failure.executionId">执行编号 {{ failure.executionId }}</span>
      </p>
      <button v-if="projectUnavailable(failure.code)" class="link-btn" @click="$emit('refresh')">
        刷新项目
      </button>
      <button v-else class="link-btn" @click="check"><RefreshCw :size="14" />刷新并核对</button>
    </div>
    <div v-else-if="outcome" class="notice" role="status">
      <p>
        本次分析 {{ outcome.processed }} 轮 · 新增 {{ outcome.created.length }} 条草稿 · 跳过
        {{ outcome.duplicates }} 条重复需求<span v-if="outcome.hasMore"
          >。还有问答待分析，请手动继续提取。</span
        ><span v-else-if="!outcome.processed">。没有待处理的新问答。</span
        ><span v-else-if="!outcome.created.length && !outcome.duplicates"
          >。本批未发现可提取的需求。</span
        >
      </p>
      <details v-if="outcome.executionId">
        <summary>执行编号</summary>
        {{ outcome.executionId }}
      </details>
    </div>
  </section>
</template>
<style scoped>
.analyst {
  padding: 18px 22px;
  background: linear-gradient(
    105deg,
    color-mix(in srgb, var(--primary-soft) 55%, var(--surface)),
    var(--surface) 72%
  );
}
.main,
.line,
.progress,
.controls,
.conversation,
.done,
.notice {
  display: flex;
  align-items: center;
  gap: 14px;
}
.emblem {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: var(--primary);
  color: white;
  display: grid;
  place-items: center;
  flex: none;
}
.info {
  flex: 1;
  min-width: 0;
}
h2 {
  font-size: 17px;
  white-space: nowrap;
}
.line {
  gap: 10px;
}
.conversation {
  color: var(--primary-text);
  font-size: 13px;
  min-width: 0;
  gap: 3px;
}
.conversation span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.conversation:hover span {
  text-decoration: underline;
  text-underline-offset: 3px;
}
.info p,
.info .error,
.progress {
  margin-top: 6px;
}
.progress,
.info p,
.notice,
.error {
  font-size: 13px;
  line-height: 1.6;
  color: var(--text);
  overflow-wrap: anywhere;
}
.progress,
.notice {
  flex-wrap: wrap;
  gap: 5px 12px;
}
.track {
  height: 5px;
  width: clamp(62px, 8vw, 135px);
  background: var(--border);
  border-radius: 4px;
}
.track span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--primary);
}
.done {
  gap: 3px;
  color: var(--success);
}
.controls p {
  font-size: 12px;
  line-height: 1.65;
  color: var(--muted);
  text-align: right;
}
.notice {
  margin-top: 14px;
  border-top: 1px solid var(--line);
  padding-top: 12px;
  justify-content: space-between;
}
.notice p {
  flex: 1 1 275px;
}
details {
  color: var(--muted);
  font-size: 12px;
}
summary {
  cursor: pointer;
}
.error,
.info .error {
  color: var(--warning);
}
@media (max-width: 1130px) {
  .track {
    display: none;
  }
  .line {
    flex-wrap: wrap;
    gap: 3px 9px;
  }
  .analyst {
    padding: 16px;
  }
}
@media (max-width: 720px) {
  .main {
    flex-wrap: wrap;
    gap: 12px;
  }
  .emblem {
    width: 38px;
    height: 38px;
    border-radius: 11px;
  }
  .info {
    flex-basis: calc(100% - 52px);
  }
  .progress {
    gap: 2px 8px;
    font-size: 12px;
  }
  .controls {
    flex: 1 1 100%;
    justify-content: space-between;
    gap: 6px;
  }
  .controls p {
    text-align: left;
  }
  .controls .btn:only-child {
    width: 100%;
  }
  .controls .btn {
    padding-inline: 11px;
  }
  .controls:empty {
    display: none;
  }
}
</style>
