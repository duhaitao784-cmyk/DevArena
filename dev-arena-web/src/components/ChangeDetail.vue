<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowUpRight, Check, ChevronDown, GitCompareArrows, Link2, Quote, X } from '@lucide/vue'
import { getChange } from '../api/changes'
import { getRequirement, originalExchange } from '../api/requirements'
import {
  differences,
  requestCode,
  type ChangeRequest,
  type ChangeTarget,
  type Decision,
} from '../changes'
import { kindLabels, requirementCode, statusLabels } from '../requirements'
import { localTime } from '../projects'
import { useResource } from '../composables/useResource'
import ChangeState from './ChangeState.vue'
import ChangeDiff from './ChangeDiff.vue'
import ChangeDecision from './ChangeDecision.vue'
import BookingWindowDelta from './BookingWindowDelta.vue'
import VersionCompare from './VersionCompare.vue'

const props = defineProps<{
  projectId: number
  id: number
  requirementId?: number
  writable: boolean
  supportsCoverage: boolean
}>()
const emit = defineEmits<{
  letter: [id: number]
  interview: [id: string]
  requirement: [id: number]
  coverage: [id: number]
  trace: [target: ChangeTarget]
  saved: [row: ChangeRequest]
  reload: []
  refresh: []
  clear: []
}>()
const decision = ref<Decision>()
const showSource = ref(false)
const comparing = ref(false)
const { data: item, problem } = useResource(
  () => props.id,
  (id, signal) => getChange(props.projectId, id, signal, props.requirementId),
)
const { data: current, problem: currentError } = useResource(
  () => item.value?.requirementId,
  (id, signal) => getRequirement(props.projectId, id, signal),
)
const {
  data: exchange,
  problem: sourceError,
  reload: retry,
} = useResource(() => (showSource.value ? item.value : undefined), originalExchange)
const canDecide = computed(
  () =>
    item.value &&
    item.value.status === 'PENDING' &&
    current.value?.status === 'CONFIRMED' &&
    current.value.version === item.value.baseVersion &&
    !differences(current.value, item.value.before).length,
)
function trace(target: ChangeTarget) {
  comparing.value = false
  if (target.requestId !== props.id) emit('trace', target)
}
</script>
<template>
  <div v-if="problem" class="page-message" role="alert">
    <p>{{ problem.message }}</p>
    <button class="link-btn" @click="$emit('reload')">重新读取申请</button>
    <button class="link-btn return" @click="$emit('clear')">返回申请列表</button>
  </div>
  <div v-else-if="!item" class="page-message" role="status">正在读取变更方案…</div>
  <article v-else class="application">
    <header>
      <strong>{{ requestCode(item.id) }}</strong><ChangeState :status="item.status" />
      <button v-if="item.clientTaskId" class="link-btn" @click="$emit('letter', item.clientTaskId)">
        王经理来信<ArrowUpRight :size="14" />
      </button>
      <button class="link-btn" @click="$emit('requirement', item.requirementId)">
        {{ requirementCode(item.requirementId) }}<ArrowUpRight :size="14" />
      </button>
      <time :datetime="item.createdAt">{{ localTime(item.createdAt) }} 提交</time>
    </header>
    <h2>{{ item.proposed.title }}</h2>
    <p class="muted intro" v-if="item.status === 'PENDING'">
      批准后将生成 v{{ item.baseVersion + 1 }}，并更新已确认清单。
    </p>
    <p class="muted intro" v-else-if="item.status === 'APPROVED'">
      本次变更已生成 v{{ item.appliedVersion }}，下方保留当时的方案。
    </p>
    <p class="muted intro" v-else>本次申请未生效，未生成新的需求版本。</p>
    <BookingWindowDelta
      v-if="item.bookingWindowChange"
      :change="item.bookingWindowChange"
      :status="item.status"
    />
    <p class="muted intro" v-else-if="supportsCoverage">
      本次申请只更新需求内容，不调整自动验收的预约上限。
    </p>
    <div
      v-if="
        supportsCoverage &&
        item.status === 'APPROVED' &&
        current?.status === 'CONFIRMED' &&
        current.version === item.appliedVersion
      "
      class="version-coverage"
    >
      <span>v{{ current.version }} 需单独关联用例并验收，旧版本的结果仅供回查。</span>
      <button class="link-btn" @click="$emit('coverage', item.requirementId)">
        <Link2 :size="15" />核对新版覆盖
      </button>
    </div>
    <p
      v-if="
        current &&
        item.status !== 'PENDING' &&
        current.version !== (item.appliedVersion ?? item.baseVersion)
      "
      class="muted intro"
    >
      当前需求已更新至 v{{ current.version }}（{{ statusLabels[current.status] }}）。
    </p>
    <ChangeDiff
      :rows="differences(item.before, item.proposed)"
      :from="'原版本 · v' + item.baseVersion"
      :to="item.appliedVersion ? '已生效 · v' + item.appliedVersion : '拟议方案'"
    />
    <details class="full">
      <summary>查看两份完整内容</summary>
      <div v-for="(value, index) in [item.before, item.proposed]" :key="index">
        <strong
          >{{ index ? '拟议方案' : '原版本' }} · {{ kindLabels[value.kind] }} · {{ value.title }}</strong
        >
        <p>{{ value.description }}</p>
      </div>
    </details>
    <div class="note">
      <h3>变更原因</h3>
      <p>{{ item.reason }}</p>
    </div>
    <div class="note">
      <h3>影响分析</h3>
      <p>{{ item.impact }}</p>
    </div>
    <div v-if="item.sourceQuote && item.sourceSessionId" class="citation">
      <h3>
        <Quote :size="15" />协商依据<span v-if="item.sourceSequenceNo"
          >第 {{ item.sourceSequenceNo / 2 }} 轮 · 消息 #{{ item.sourceMessageId }}</span
        >
      </h3>
      <p>{{ item.sourceQuote }}</p>
      <div class="actions">
        <button class="link-btn" :aria-expanded="showSource" @click="showSource = !showSource">
          {{ showSource ? '收起问答' : '核对问答'
          }}<ChevronDown :size="14" :class="{ up: showSource }" />
        </button>
        <button class="link-btn" @click="$emit('interview', item.sourceSessionId)">
          打开来源会话<ArrowUpRight :size="14" />
        </button>
      </div>
      <div class="exchange" v-if="showSource">
        <p v-if="sourceError" role="alert" class="warning-text">
          {{ sourceError.message }} <button class="link-btn" @click="retry">重新核对</button>
        </p>
        <p v-else-if="!exchange" role="status">正在核对访谈记录…</p>
        <template v-else>
          <h4>我的提问</h4>
          <p>{{ exchange.question }}</p>
          <h4>甲方回答</h4>
          <p>
            {{ exchange.before }}<mark>{{ exchange.quote }}</mark
            >{{ exchange.after }}
          </p>
        </template>
      </div>
    </div>
    <section class="result" v-if="item.status !== 'PENDING'">
      <h3>
        {{ item.status === 'APPROVED' ? '批准意见' : '驳回原因'
        }}<time v-if="item.decidedAt" :datetime="item.decidedAt">{{ localTime(item.decidedAt) }}</time>
      </h3>
      <p>{{ item.decisionReason || '本次批准未填写意见。' }}</p>
      <button v-if="item.appliedVersion" class="link-btn" @click="comparing = true">
        <GitCompareArrows :size="16" />对比生效版本
      </button>
    </section>
    <section v-else class="result">
      <p v-if="currentError" role="alert" class="warning-text">
        {{ currentError.message }} <button class="link-btn" @click="$emit('reload')">刷新后核对</button>
      </p>
      <p v-else-if="!current" role="status">正在核对生效版本…</p>
      <p v-else-if="!canDecide" role="alert" class="warning-text">
        申请与当前需求不一致，请先核对最新状态。
        <button class="link-btn" @click="$emit('reload')">刷新后核对</button>
      </p>
      <div v-else-if="writable" class="actions">
        <button class="btn primary" @click="decision = 'approve'"><Check :size="16" />批准变更</button>
        <button class="btn" @click="decision = 'reject'"><X :size="16" />驳回变更</button>
        <span class="muted">当前仍使用 v{{ item.baseVersion }}</span>
      </div>
      <p v-else class="muted">项目只读，暂时不能处理申请。</p>
    </section>
    <ChangeDecision
      v-if="decision"
      :item="item"
      :decision="decision"
      @close="decision = undefined"
      @saved="$emit('saved', $event)"
      @reload="$emit('reload')"
      @refresh="$emit('refresh')"
    />
    <VersionCompare
      v-if="comparing && item.appliedVersion"
      :project-id="item.projectId"
      :requirement-id="item.requirementId"
      :latest="current?.version ?? item.appliedVersion"
      :from="item.baseVersion"
      :to="item.appliedVersion"
      @trace="trace"
      @close="comparing = false"
    />
  </article>
</template>
<style scoped>
.version-coverage {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 12px;
  margin-bottom: 14px;
  border-radius: 10px;
  padding: 10px 13px;
  font-size: 13px;
  background: var(--primary-soft);
}
.application {
  padding: 23px 26px;
  overflow-wrap: anywhere;
  color: var(--text);
}
header,
h3,
.actions {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
}
header,
time,
h3 span,
.actions span {
  font-size: 12px;
  color: var(--muted);
  font-weight: 400;
}
header strong,
.link-btn {
  color: var(--primary-text);
  font-size: 13px;
}
header .link-btn {
  gap: 3px;
}
time,
h3 span {
  margin-left: auto;
}
h2 {
  font-size: clamp(18px, 1.52vw, 23px);
  margin: 14px 0 6px;
  color: var(--ink);
  line-height: 1.45;
}
.intro {
  font-size: 13px;
  margin-bottom: 17px;
  line-height: 1.6;
}
.note,
.citation,
.result {
  margin-top: 17px;
}
.note p,
.citation p,
.result p,
.full p {
  white-space: pre-wrap;
  line-height: 1.8;
}
h3 {
  font-size: 14px;
  color: var(--ink);
  margin-bottom: 5px;
}
h3 svg {
  color: var(--primary-text);
}
.full {
  margin-top: 10px;
  font-size: 13px;
}
summary {
  cursor: pointer;
  color: var(--primary-text);
  width: fit-content;
}
.full div {
  margin-top: 8px;
  border-left: 2px solid var(--border);
  padding: 2px 12px;
}
.citation {
  padding: 14px 17px;
  background: var(--canvas);
  border-radius: 11px;
}
.citation .actions,
.result > .link-btn {
  margin-top: 11px;
  gap: 12px;
}
.up {
  transform: rotate(180deg);
}
.exchange {
  margin-top: 12px;
  border-top: 1px solid var(--line);
}
h4 {
  margin: 10px 0 4px;
  font-size: 13px;
  color: var(--muted);
}
mark {
  padding-block: 2px;
  color: var(--primary-text);
  background: var(--primary-soft);
}
.result {
  border-top: 1px solid var(--line);
  padding-top: 17px;
}
.return {
  margin-left: 15px;
}
@media (max-width: 1130px) {
  .application {
    padding: 18px;
  }
}
@media (max-width: 620px) {
  .application {
    padding: 16px 14px;
  }
  time {
    flex-basis: 100%;
  }
  .citation {
    padding: 12px;
  }
  .actions .btn {
    flex: 1;
    font-size: 13px;
    padding-inline: 9px;
    gap: 5px;
  }
  .actions span {
    flex-basis: 100%;
  }
}
</style>
