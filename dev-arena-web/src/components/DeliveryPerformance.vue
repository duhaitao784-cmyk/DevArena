<script setup lang="ts">
import { computed, shallowRef, watch } from 'vue'
import { ElDialog } from 'element-plus'
import {
  ArrowRight,
  BookOpenCheck,
  CheckCheck,
  ChevronDown,
  FileCheck2,
  History,
  Mail,
  MoveRight,
} from '@lucide/vue'
import { taskStages } from '../api/clientTasks'
import { getDelivery, deliveryLabels, type Delivery } from '../api/deliveries'
import { blockers, type DeliveryPerformance, type TaskPerformance } from '../api/deliveryPerformance'
import { useResource } from '../composables/useResource'
import type { EventType, ReviewVisit } from '../projectReview'
import DeliveryReview from './DeliveryReview.vue'

const props = defineProps<{ data: DeliveryPerformance; snapshot?: boolean; temporary?: boolean }>()
const emit = defineEmits<{ visit: [to: ReviewVisit]; events: [type: EventType] }>()
const totals = computed(() => props.data.totals)
const accepted = computed(() => totals.value.delivered - totals.value.legacy)
const percent = (value: number | null) => (value === null ? '—' : value + '%')
const last = computed(() => props.data.tasks.find((t) => t.attempts)?.taskId)
type Proof = { attempt: number; runId: string }
type Selection = Proof & { task: TaskPerformance; issue?: string; result?: 'PASSED' | 'FAILED' }
const selected = shallowRef<Selection>()
watch(
  () => props.data,
  () => {
    selected.value = undefined
  },
)
const {
  data: receipt,
  problem,
  reload,
} = useResource(
  () => selected.value,
  async (key, signal) => {
    const { task, attempt, runId } = key
    const row = await getDelivery(
      {
        projectId: props.data.projectId,
        id: task.taskId,
        requestId: task.requestId ?? undefined,
        baselineRunId: task.baselineRunId,
        fromDays: task.fromDays,
        toDays: task.toDays,
      },
      attempt,
      runId,
      signal,
    )
    if (attempt === task.attempts && row.status !== task.lastStatus && task.lastStatus !== 'REVIEWING')
      throw new Error('回执与复盘结论不一致')
    if (key.issue) {
      const item = row.inspection
      const outcome =
        key.issue === 'OLD_ORDER'
          ? item?.existingOrder
          : item?.checks.find((c) => c.id === key.issue)?.status
      if (outcome !== key.result || (row.status !== 'REWORK' && row.status !== 'PASSED'))
        throw new Error('原回执与所选检查结果不符')
    }
    return row
  },
)
function openReport(runId: Delivery['runId']) {
  selected.value = undefined
  emit('visit', { view: 'acceptance', runId })
}
</script>

<template>
  <section
    class="performance"
    :class="{ panel: !snapshot }"
    :aria-label="snapshot ? '评审时的交付表现' : '甲方交付表现'"
  >
    <header class="ac-row">
      <h2><FileCheck2 :size="19" />{{ snapshot ? '评审时的交付表现' : '甲方交付表现' }}</h2>
      <span class="muted small">独立统计 · 不计入总分</span>
      <div v-if="!snapshot" class="ac-row tools">
        <button v-if="totals.issues" class="link-btn" @click="emit('visit', { view: 'regression' })">
          <BookOpenCheck :size="15" />项目错题本
        </button>
        <button class="link-btn" @click="emit('events', 'CLIENT_TASK')">
          <Mail :size="15" />来信记录
        </button>
        <button
          v-if="totals.attempts || totals.legacy"
          class="link-btn"
          @click="emit('events', 'CLIENT_DELIVERY')"
        >
          <History :size="15" />交付时间线
        </button>
      </div>
    </header>
    <dl class="summary">
      <div>
        <dt>已交付 / 收到来信</dt>
        <dd>
          {{ totals.delivered }} <small>/ {{ totals.received }} 封</small>
        </dd>
        <span>提交 {{ totals.attempts }} 次专项验收</span>
      </div>
      <div>
        <dt>首次通过率</dt>
        <dd>{{ percent(totals.firstPassRate) }}</dd>
        <span>{{
          totals.evaluated ? totals.firstPassed + ' / ' + totals.evaluated + ' 封' : '尚无业务结论'
        }}</span>
      </div>
      <div>
        <dt>最终通过率</dt>
        <dd :class="{ success: accepted > 0 && accepted === totals.evaluated }">
          {{ percent(totals.acceptanceRate) }}
        </dd>
        <span>{{
          totals.evaluated ? accepted + ' / ' + totals.evaluated + ' 封' : '尚无业务结论'
        }}</span>
      </div>
      <div>
        <dt>已解决 / 返工问题</dt>
        <dd>
          {{ totals.resolved }} <small>/ {{ totals.issues }} 项</small>
        </dd>
        <span>累计返工 {{ totals.rework }} 次</span>
      </div>
    </dl>
    <div class="notes">
      <span v-if="totals.reviewing">验收中 {{ totals.reviewing }} 次</span>
      <span v-if="totals.blocked" class="warning-text"
        >待核实 {{ totals.blocked }} 次<span v-if="totals.cleanupReviews"
          >，含 {{ totals.cleanupReviews }} 次清理待核对</span
        ></span
      >
      <span v-if="totals.legacy">旧版凭证 {{ totals.legacy }} 封</span>
      <span v-if="totals.superseded">已被替代 {{ totals.superseded }} 封</span>
      <span v-if="accepted"
        >已通过的交付中，旧单样本通过 {{ totals.samplesPassed }} 封<span
          v-if="accepted > totals.samplesPassed"
          >，未验证 {{ accepted - totals.samplesPassed }} 封</span
        ></span
      >
    </div>
    <details class="definition">
      <summary>通过率和问题数怎么算？<ChevronDown :size="13" /></summary>
      <p>
        两项通过率都以有明确业务结论的
        {{ totals.evaluated }} 封来信为分母。首次看第一次明确结论，最终看截至{{
          snapshot ? '评审时' : '本次复盘'
        }}是否通过。待核实、验收中和旧版凭证不参与计算。
      </p>
      <p>
        同一封信的同一检查项反复失败只算一个问题。后续有明确通过证据才算解决，再次失败会重新打开。旧单只核对应用提供的隔离样本。
      </p>
    </details>
    <details
      class="letter"
      v-for="task in data.tasks"
      :key="task.taskId"
      :open="!snapshot && task.taskId === last"
    >
      <summary>
        <ChevronDown class="chevron" :size="15" />
        <strong>{{ task.title }}</strong>
        <span class="days">{{ task.fromDays }} <MoveRight :size="14" /> {{ task.toDays }} 天</span>
        <span class="count" v-if="task.attempts"
          >{{ task.attempts }} 次交付 · {{ task.rework }} 次返工</span
        >
        <span class="ac-tag" :class="task.stage === 'DELIVERED' ? 'PASSED' : task.stage">{{
          taskStages[task.stage]
        }}</span>
      </summary>
      <div class="record">
        <p v-if="task.blocker" class="warning-text">
          上次试订 · {{ blockers[task.blocker] }}。先核对原回执，再决定下一步。
        </p>
        <p v-if="task.stage === 'DELIVERED' && !task.attempts">旧版只保留交付报告，没有专项回执。</p>
        <p v-if="task.stage === 'READY' && task.attempts">已取得新的合格报告，仍需甲方复核。</p>
        <p v-for="item in task.issues" :key="item.check" class="ac-row issue">
          <strong>{{ item.title }}</strong>
          <button
            class="link-btn"
            :disabled="temporary"
            @click="selected = { task, ...item.failed, issue: item.check, result: 'FAILED' }"
          >
            第 {{ item.failed.attempt }} 次未通过
          </button>
          <ArrowRight :size="14" />
          <button
            v-if="item.fixed"
            class="link-btn success"
            :disabled="temporary"
            @click="selected = { task, ...item.fixed, issue: item.check, result: 'PASSED' }"
          >
            <CheckCheck :size="16" />第 {{ item.fixed.attempt }} 次已通过
          </button>
          <span v-else class="warning-text">尚无通过证据</span>
        </p>
        <div v-if="!temporary" class="ac-row links">
          <button
            v-if="task.lastRunId && task.lastStatus"
            class="link-btn"
            @click="selected = { task, runId: task.lastRunId, attempt: task.attempts }"
          >
            第 {{ task.attempts }} 次回执 · {{ deliveryLabels[task.lastStatus] }}
          </button>
          <button
            v-if="task.deliveryRunId && task.deliveryRunId !== task.lastRunId"
            class="link-btn"
            @click="openReport(task.deliveryRunId)"
          >
            {{ task.stage === 'READY' ? '核对待交付报告' : '核对平台报告' }}
          </button>
          <button
            v-if="task.requestId"
            class="link-btn"
            @click="emit('visit', { view: 'changes', requestId: task.requestId })"
          >
            查看变更申请
          </button>
          <button class="link-btn" @click="emit('visit', { view: 'letter', taskId: task.taskId })">
            查看来信当前进度<ArrowRight :size="14" />
          </button>
        </div>
      </div>
    </details>
    <ElDialog
      :model-value="!!selected"
      class="arena-dialog acceptance-sheet scroll-dialog"
      width="670px"
      title="核对交付回执"
      align-center
      destroy-on-close
      @update:model-value="selected = undefined"
    >
      <div v-if="problem" class="ac-alert" role="alert">
        <strong>无法核对原回执 · {{ problem.code }}</strong>
        <p>{{ problem.message }}</p>
        <button class="link-btn" @click="reload">重新读取回执</button>
      </div>
      <template v-else-if="receipt && selected">
        <h3>{{ selected.task.title }} · {{ receipt.fromDays }} → {{ receipt.toDays }} 天</h3>
        <p
          v-if="
            selected.task.lastStatus === 'REVIEWING' &&
            receipt.status !== 'REVIEWING' &&
            selected.attempt === selected.task.attempts
          "
          class="muted"
        >
          快照记录时仍在验收，以下为后续保存的回执。
        </p>
        <DeliveryReview :latest="receipt" :disabled="false" @report="openReport" />
      </template>
      <p v-else role="status">正在读取原回执…</p>
    </ElDialog>
  </section>
</template>

<style scoped>
.performance {
  font-size: 14px;
  line-height: 1.65;
  min-width: 0;
}
.tools {
  margin-left: auto;
}
.summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  border-radius: 10px;
  background: var(--canvas);
  margin: 12px 0 8px;
  padding: 14px 0;
}
.summary > div {
  padding: 0 clamp(12px, 2vw, 28px);
}
.summary > div + div {
  border-left: 1px solid var(--line);
}
dt,
.count,
.days,
.definition,
.summary span,
.notes {
  color: var(--muted);
  font-size: 13px;
}
dd {
  font-size: 23px;
  line-height: 1.45;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
  font-weight: 650;
}
dd small {
  font-size: 14px;
  font-weight: 500;
  color: var(--muted);
}
.success {
  color: var(--success);
}
.notes:not(:empty) {
  display: flex;
  flex-wrap: wrap;
  gap: 3px 15px;
  margin-top: 8px;
}
summary,
.days {
  display: flex;
  align-items: center;
  gap: 8px;
}
summary {
  list-style: none;
  cursor: pointer;
  min-height: 32px;
  flex-wrap: wrap;
}
summary::-webkit-details-marker {
  display: none;
}
.definition {
  padding-bottom: 6px;
}
.definition summary {
  width: fit-content;
  color: var(--primary-text);
}
.definition p {
  margin-bottom: 6px;
}
.letter {
  border-top: 1px solid var(--line);
}
.letter summary {
  padding: 10px 0;
  gap: 6px 12px;
}
.letter:last-of-type:not([open]) summary {
  padding-bottom: 0;
}
.letter strong {
  color: var(--ink);
}
.days {
  gap: 5px;
}
.ac-tag {
  margin-left: auto;
}
.chevron {
  transform: rotate(-90deg);
  color: var(--muted);
}
[open] > summary .chevron {
  transform: none;
}
.definition[open] svg {
  transform: rotate(180deg);
}
.record {
  padding: 0 0 10px 27px;
}
.issue,
.record p {
  font-size: 13px;
}
.issue {
  padding: 6px 12px;
  border-radius: 8px;
  background: var(--canvas);
  margin-bottom: 6px;
}
.links.ac-row {
  column-gap: 18px;
}
@media (max-width: 1060px) {
  .summary > div {
    padding: 0 12px;
  }
  .summary span,
  dt {
    font-size: 12px;
  }
}
@media (max-width: 800px) {
  .summary {
    grid-template-columns: 1fr 1fr;
    row-gap: 14px;
  }
  .summary > div:nth-child(3) {
    border-left: 0;
  }
  .tools {
    margin-left: 0;
  }
  .count {
    display: none;
  }
  .record {
    padding-left: 0;
  }
  .issue strong {
    width: 100%;
  }
}
@media (max-width: 520px) {
  .letter summary {
    gap: 5px;
  }
  .days {
    width: 100%;
    order: 2;
    padding-left: 20px;
  }
  .issue {
    padding: 5px 8px;
  }
  .tools {
    width: 100%;
  }
  dd {
    font-size: 21px;
  }
  .summary > div {
    padding: 0 9px;
  }
}
</style>
