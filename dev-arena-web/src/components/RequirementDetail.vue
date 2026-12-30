<script setup lang="ts">
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import {
  ArrowUpRight,
  Check,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  History,
  GitCompareArrows,
  GitPullRequest,
  ChartPie,
  PenLine,
  Quote,
  RotateCcw,
  X,
} from '@lucide/vue'
import { getRequirement, originalExchange, requirementHistory } from '../api/requirements'
import { useResource } from '../composables/useResource'
import { localTime } from '../projects'
import {
  changeLabels,
  kindLabels,
  requirementCode,
  statusLabels,
  type Requirement,
  type RequirementAction,
} from '../requirements'
import RequirementState from './RequirementState.vue'
import RequirementDialog from './RequirementDialog.vue'
import { listChanges } from '../api/changes'
import { requestCode, type ChangeTarget } from '../changes'
const ChangeProposal = defineAsyncComponent(() => import('./ChangeProposal.vue'))
const VersionCompare = defineAsyncComponent(() => import('./VersionCompare.vue'))

type Summary = Pick<Requirement, 'projectId' | 'id'> & Partial<Pick<Requirement, 'version' | 'status'>>
const props = defineProps<{
  row: Summary
  writable: boolean
  busy: boolean
  supportsCoverage: boolean
}>()
defineEmits<{
  interview: [sessionId: string]
  saved: [row: Requirement]
  reload: []
  refresh: []
  changes: [target: ChangeTarget]
  coverage: [id: number]
}>()
const proposing = ref(false)
const comparing = ref(false)
const action = ref<RequirementAction>()
const showOriginal = ref(false)
const showHistory = ref(false)
const offset = ref(0)
const size = 5
const { data: item, problem } = useResource(
  () => props.row.id,
  (id, signal) => getRequirement(props.row.projectId, id, signal),
)
const {
  data: pendingChanges,
  problem: pendingError,
  reload: checkChanges,
} = useResource(
  () =>
    item.value?.status === 'CONFIRMED'
      ? {
          projectId: item.value.projectId,
          requirementId: item.value.id,
          status: 'PENDING' as const,
          limit: 1,
          offset: 0,
        }
      : undefined,
  listChanges,
)
const currentRequest = computed(() => pendingChanges.value?.[0])
const {
  data: source,
  pending: loading,
  problem: sourceError,
  reload: retrySource,
} = useResource(() => (showOriginal.value ? item.value : undefined), originalExchange)
const {
  data: history,
  problem: historyError,
  reload: retryHistory,
} = useResource(
  () => (showHistory.value && item.value ? { item: item.value, offset: offset.value } : undefined),
  (key, signal) => requirementHistory(key.item, key.offset, size + 1, signal),
)
// 发现更新后，即使折叠版本记录也要重新读取，不能回到旧版本继续审核。
const newer = ref(false)
watch(history, (records) => {
  if (item.value && records?.[0] && records[0].version > item.value.version) newer.value = true
})
const stale = computed(
  () =>
    item.value &&
    ((props.row.version !== undefined && item.value.version !== props.row.version) ||
      (props.row.status !== undefined && item.value.status !== props.row.status) ||
      (currentRequest.value && currentRequest.value.baseVersion !== item.value.version) ||
      newer.value),
)
function toggleHistory() {
  offset.value = 0
  showHistory.value = !showHistory.value
}
</script>
<template>
  <div v-if="problem" class="page-message" role="alert">
    <p>{{ problem.message }}</p>
    <button class="link-btn" @click="$emit('reload')">重新读取需求</button>
  </div>
  <div v-else-if="!item" class="page-message" role="status">正在核对最新版本…</div>
  <article v-else class="requirement" aria-label="需求详情">
    <header>
      <strong>{{ requirementCode(item.id) }}</strong>
      <RequirementState :status="item.status" />
      <span class="kind">{{ kindLabels[item.kind] }}</span>
      <span class="modified"
        >v{{ item.version }} · 更新于
        <time :datetime="item.updatedAt">{{ localTime(item.updatedAt) }}</time></span
      >
    </header>
    <h2>{{ item.title }}</h2>
    <p class="description">{{ item.description }}</p>
    <section class="evidence" aria-label="需求依据">
      <div class="source-line">
        <h3><Quote :size="16" />甲方原话</h3>
        <span v-if="item.sourceSequenceNo && !(item.sourceSequenceNo % 2)"
          >第 {{ item.sourceSequenceNo / 2 }} 轮 · 消息 #{{ item.sourceMessageId }}</span
        >
      </div>
      <p class="quote">{{ item.sourceQuote ?? '该历史版本没有保留引文。' }}</p>
      <div v-if="item.sourceSessionId" class="links">
        <button
          v-if="item.sourceMessageId && item.sourceSequenceNo && item.sourceQuote"
          class="link-btn"
          :aria-expanded="showOriginal"
          @click="showOriginal = !showOriginal"
        >
          {{ showOriginal ? '收起问答' : '核对问答' }}
          <ChevronDown :class="{ flipped: showOriginal }" :size="14" />
        </button>
        <button
          class="link-btn"
          :title="item.sourceSessionId"
          :disabled="busy"
          @click="$emit('interview', item.sourceSessionId)"
        >
          打开来源会话<ArrowUpRight :size="14" />
        </button>
      </div>
      <div v-if="showOriginal" class="exchange">
        <p v-if="loading" role="status">正在核对原话…</p>
        <p v-else-if="sourceError" role="alert" class="warning-text">
          {{ sourceError.message }}
          <button class="link-btn" @click="retrySource">重新核对</button>
        </p>
        <template v-else-if="source">
          <span>我的提问</span>
          <p>{{ source.question }}</p>
          <span>甲方回答</span>
          <p>
            {{ source.before }}<mark>{{ source.quote }}</mark
            >{{ source.after }}
          </p>
        </template>
      </div>
    </section>
    <div v-if="stale" class="alert warning-text" role="alert">
      清单与最新版本不一致，请刷新后再审核。
      <button class="link-btn" @click="$emit('reload')">刷新清单</button>
    </div>
    <div v-else-if="item.status === 'CONFIRMED'" class="controls">
      <p v-if="pendingError" role="alert" class="warning-text">
        未能核对待审申请。<button class="link-btn" @click="checkChanges">重新核对申请</button>
      </p>
      <p v-else-if="!pendingChanges" role="status">正在核对待审申请…</p>
      <template v-else-if="currentRequest">
        <button
          class="btn primary"
          :disabled="busy"
          @click="$emit('changes', { requirementId: item.id, requestId: currentRequest.id })"
        >
          <GitPullRequest :size="16" />查看待审申请
        </button>
        <p class="muted">
          {{ requestCode(currentRequest.id) }} 待审核，当前仍使用 v{{ item.version }}。
        </p>
      </template>
      <template v-else-if="writable">
        <button class="btn primary" :disabled="busy" @click="proposing = true">
          <GitPullRequest :size="16" />申请变更
        </button>
        <button class="btn" :disabled="busy" @click="action = 'reopen'">
          <RotateCcw :size="15" />重新打开
        </button>
        <p class="muted">变更批准前，已确认版本继续生效。</p>
      </template>
    </div>
    <div v-else-if="writable" class="controls">
      <template v-if="item.status === 'DRAFT'">
        <button class="btn primary" :disabled="busy" @click="action = 'confirm'">
          <Check :size="16" />确认需求
        </button>
        <button class="btn" :disabled="busy" @click="action = 'edit'">
          <PenLine :size="15" />编辑草稿
        </button>
        <button class="btn" :disabled="busy" @click="action = 'reject'"><X :size="16" />驳回需求</button>
      </template>
      <template v-else>
        <button class="btn" :disabled="busy" @click="action = 'reopen'">
          <RotateCcw :size="15" />重新打开
        </button>
        <p class="muted">已从导出清单排除。重新打开后可编辑。</p>
      </template>
    </div>
    <div
      v-if="item.version > 1 || (supportsCoverage && item.status === 'CONFIRMED')"
      class="trace-tools"
    >
      <button
        v-if="supportsCoverage && item.status === 'CONFIRMED' && !stale"
        class="link-btn"
        :disabled="busy"
        @click="$emit('coverage', item.id)"
      >
        <ChartPie :size="16" />查看需求覆盖
      </button>
      <button v-if="item.version > 1" class="link-btn" :disabled="busy" @click="comparing = true">
        <GitCompareArrows :size="16" />版本对比
      </button>
      <button class="link-btn" :disabled="busy" @click="$emit('changes', { requirementId: item.id })">
        <GitPullRequest :size="15" />本条变更记录
      </button>
    </div>
    <section class="history">
      <h3>
        <button :aria-expanded="showHistory" @click="toggleHistory">
          <History :size="17" />版本记录 <span>共 {{ item.version }} 版</span>
          <ChevronDown :class="{ flipped: showHistory }" :size="16" />
        </button>
      </h3>
      <template v-if="showHistory">
        <p v-if="historyError" role="alert">
          {{ historyError.message }} <button class="link-btn" @click="retryHistory">重新读取记录</button>
        </p>
        <p v-else-if="!history" role="status">正在读取历史…</p>
        <template v-else>
          <p v-if="!history.length" class="muted">暂无版本记录。</p>
          <details v-for="record in history.slice(0, size)" :key="record.version">
            <summary>
              v{{ record.version }} · {{ changeLabels[record.type] }}
              <time :datetime="record.createdAt">{{ localTime(record.createdAt) }}</time>
            </summary>
            <div class="snapshot">
              <strong>{{ record.title }}</strong>
              <p>{{ statusLabels[record.status] }} · {{ kindLabels[record.kind] }}</p>
              <p>{{ record.description }}</p>
              <p class="muted">操作原因　{{ record.reason || '未填写' }}</p>
              <button
                v-if="record.changeRequestId"
                class="link-btn"
                :disabled="busy"
                @click="$emit('changes', { requirementId: item.id, requestId: record.changeRequestId })"
              >
                查看申请 {{ requestCode(record.changeRequestId) }}<ArrowUpRight :size="14" />
              </button>
            </div>
          </details>
          <div v-if="offset || history.length > size" class="pager">
            <button class="icon-btn" :disabled="!offset" aria-label="上一页版本" @click="offset -= size">
              <ChevronLeft :size="16" />
            </button>
            第 {{ offset / size + 1 }} 页
            <button
              class="icon-btn"
              :disabled="history.length <= size"
              aria-label="下一页版本"
              @click="offset += size"
            >
              <ChevronRight :size="16" />
            </button>
          </div>
        </template>
      </template>
    </section>
    <ChangeProposal
      v-if="proposing"
      :item="item"
      :supports-coverage="supportsCoverage"
      @close="proposing = false"
      @reload="$emit('reload')"
      @refresh="$emit('refresh')"
      @changes="$emit('changes', $event)"
    />
    <VersionCompare
      v-if="comparing"
      :project-id="item.projectId"
      :requirement-id="item.id"
      :latest="item.version"
      @close="comparing = false"
      @trace="$emit('changes', $event)"
    />
    <RequirementDialog
      v-if="action"
      :action="action"
      :item="item"
      @close="action = undefined"
      @saved="$emit('saved', $event)"
      @reload="$emit('reload')"
      @refresh="$emit('refresh')"
    />
  </article>
</template>
<style scoped>
.trace-tools {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 20px;
  margin: 0 0 16px;
}
.snapshot .link-btn {
  font-size: 13px;
  margin-top: 8px;
  color: var(--primary-text);
}
.requirement {
  padding: 24px 26px 16px;
  overflow-wrap: anywhere;
  color: var(--text);
}
header,
.source-line,
.links,
h3,
.controls,
.history button,
.pager {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 9px;
}
header,
.source-line,
.history span,
time {
  font-size: 12px;
  color: var(--muted);
}
header strong {
  font-size: 13px;
  color: var(--primary-text);
  letter-spacing: 0.3px;
}
.modified {
  margin-left: auto;
}
.kind {
  padding: 3px 8px;
  border-radius: 7px;
  background: var(--hover);
  color: var(--text);
}
h2 {
  font-size: clamp(19px, 1.56vw, 23px);
  color: var(--ink);
  line-height: 1.45;
  margin: 17px 0 9px;
}
.description,
.quote,
.exchange p,
.snapshot p {
  white-space: pre-wrap;
  line-height: 1.85;
}
.description {
  font-size: 15px;
}
.evidence {
  margin: 20px 0;
  background: var(--canvas);
  padding: 16px 18px;
  border-radius: 12px;
}
.source-line {
  justify-content: space-between;
  gap: 4px 10px;
}
h3,
.history button {
  font-size: 14px;
  font-weight: 600;
  color: var(--ink);
  gap: 6px;
}
h3 svg {
  color: var(--primary-text);
}
.quote {
  margin: 9px 0 0;
  color: var(--ink);
}
.links {
  gap: 8px 20px;
  margin-top: 13px;
}
.link-btn {
  font-size: 13px;
  gap: 4px;
}
.exchange {
  margin-top: 14px;
  border-top: 1px solid var(--border);
  font-size: 14px;
  padding-top: 8px;
}
.exchange span {
  display: block;
  margin: 8px 0 3px;
  color: var(--muted);
  font-weight: 600;
  font-size: 13px;
}
mark {
  color: var(--primary-text);
  background: var(--primary-soft);
  padding: 2px 0;
}
.controls,
.alert {
  margin-bottom: 21px;
  gap: 10px;
}
.controls p {
  font-size: 13px;
  line-height: 1.6;
}
.history {
  border-top: 1px solid var(--line);
  font-size: 13px;
}
.history h3 button {
  width: 100%;
  padding: 16px 0 5px;
}
.history span,
time {
  font-weight: 400;
  margin-left: 6px;
}
.history h3 svg:last-child {
  margin-left: auto;
  color: var(--muted);
}
.flipped {
  transform: rotate(180deg);
}
.history > p {
  margin: 13px 0;
}
details {
  padding: 11px 0;
  border-bottom: 1px solid var(--line);
}
details:last-child {
  border-bottom: 0;
  padding-bottom: 2px;
}
summary {
  cursor: pointer;
  font-weight: 550;
  line-height: 1.7;
}
.snapshot {
  padding: 10px 14px;
  margin-top: 7px;
  border-radius: 10px;
  background: var(--canvas);
}
.snapshot strong {
  color: var(--ink);
}
.snapshot p {
  margin-top: 4px;
}
.pager {
  justify-content: center;
  margin-top: 10px;
}
@media (max-width: 1130px) {
  .requirement {
    padding: 18px 18px 14px;
  }
  .controls .btn {
    padding: 0 10px;
    gap: 5px;
  }
  .modified {
    flex-basis: 100%;
  }
}
@media (max-width: 560px) {
  .requirement {
    padding: 16px 14px 12px;
  }
  .controls {
    gap: 7px;
  }
  .controls .btn {
    flex: 1;
    font-size: 13px;
    padding: 0 6px;
  }
  .controls p {
    flex-basis: 100%;
  }
  .evidence {
    padding: 13px;
  }
}
@media (max-width: 400px) {
  .controls .btn svg {
    display: none;
  }
}
</style>
