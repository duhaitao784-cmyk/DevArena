<script setup lang="ts">
import { computed, shallowRef } from 'vue'
import { ElDialog } from 'element-plus'
import {
  Activity,
  ArrowRight,
  BadgeCheck,
  Bot,
  ChevronRight,
  ClipboardCheck,
  GitPullRequest,
  ListChecks,
  ListTodo,
  MessagesSquare,
} from '@lucide/vue'
import { duration } from '../acceptance'
import { getTurn } from '../api/eventEvidence'
import type { Finding, ProjectReview } from '../api/projectReview'
import { useResource } from '../composables/useResource'
import { eventLabels, type EventType, type ReviewVisit, type TurnRef } from '../projectReview'
import ProjectVerification from './ProjectVerification.vue'
import ReviewExchange from './ReviewExchange.vue'

const props = defineProps<{ review: ProjectReview }>()
const emit = defineEmits<{ visit: [to: ReviewVisit]; events: [type?: EventType] }>()
const stats = computed(() => {
  const { interviews: i, requirements: r, changes: c, history: h } = props.review
  return [
    {
      icon: MessagesSquare,
      title: '访谈轮次',
      value: i.turns,
      info: `${i.conversations} 个会话 · ${i.pending} 待分析`,
      type: 'INTERVIEW_TURN',
    },
    {
      icon: ListChecks,
      title: '已确认需求',
      value: r.confirmed,
      info: `${r.drafts} 草稿 · ${r.rejected} 驳回`,
      type: 'REQUIREMENT_VERSION',
    },
    {
      icon: GitPullRequest,
      title: '变更申请',
      value: c.total,
      info: `${c.approved} 批准 · ${c.pending} 待审`,
      type: 'CHANGE_REQUESTED',
    },
    {
      icon: ClipboardCheck,
      title: '验收报告',
      value: h.acceptanceRuns,
      info: `${h.acceptanceCleanupReviews} 份清理警告`,
      type: 'ACCEPTANCE_RUN',
    },
    {
      icon: Activity,
      title: '演练报告',
      value: h.incidentRuns,
      info: `${h.incidentCleanupReviews} 份清理警告`,
      type: 'INCIDENT_RUN',
    },
  ] as const
})
const agent = computed(() => props.review.executions)
const pendingTurn = shallowRef<TurnRef>()
const {
  data: turn,
  problem,
  reload,
} = useResource(
  () => pendingTurn.value,
  (ref, signal) => getTurn(props.review.project.id, ref, signal),
)
function follow(finding: Finding) {
  const { to } = finding
  if (to.view === 'turn') pendingTurn.value = to.turn
  else if (to.view === 'timeline') emit('events', to.type)
  else emit('visit', to)
}
</script>
<template>
  <section class="panel metrics" aria-label="项目累计记录">
    <button
      v-for="stat in stats"
      :key="stat.type"
      :class="stat.type"
      :title="'从时间线查看' + eventLabels[stat.type] + '事件'"
      @click="emit('events', stat.type)"
    >
      <span class="name"
        ><component :is="stat.icon" :size="17" />{{ stat.title }}<ChevronRight :size="14"
      /></span>
      <strong>{{ stat.value }}</strong>
      <span class="muted small">{{ stat.info }}</span>
    </button>
  </section>
  <div class="overview-grid">
    <ProjectVerification
      :checks="review.verification"
      @visit="emit('visit', $event)"
      @events="emit('events', $event)"
    />
    <div class="side">
      <section class="panel findings" aria-label="待核对项">
        <h2>
          <ListTodo :size="19" />待核对项<span class="count">{{ review.findings.length }}</span>
        </h2>
        <ol v-if="review.findings.length">
          <li
            v-for="(item, index) in review.findings"
            :key="item.code"
            :class="{ warning: item.code.endsWith('_CLEANUP') }"
          >
            <span class="number" aria-hidden="true">{{ index + 1 }}</span>
            <div>
              <p>{{ item.message }}</p>
              <button class="link-btn" @click="follow(item)">
                {{ item.label }}<ArrowRight :size="14" />
              </button>
            </div>
          </li>
        </ol>
        <p v-else class="clear"><BadgeCheck :size="18" />本次检查未发现待核对项。</p>
      </section>
      <section class="panel agent" aria-label="Agent 执行概况">
        <div class="ac-row">
          <h2><Bot :size="19" />Agent 执行</h2>
          <button class="link-btn" @click="emit('events', 'AGENT_EXECUTION')">
            查看执行记录<ArrowRight :size="14" />
          </button>
        </div>
        <dl class="totals">
          <div>
            <dt>执行次数</dt>
            <dd>{{ agent.executionCount }}</dd>
          </div>
          <div>
            <dt>模型调用</dt>
            <dd>{{ agent.modelCalls }}</dd>
          </div>
          <div>
            <dt>工具调用</dt>
            <dd>{{ agent.toolCalls }}</dd>
          </div>
        </dl>
        <details>
          <summary><ChevronRight :size="15" />执行结果与用量</summary>
          <p>
            成功 {{ agent.succeededCount }} · 失败 {{ agent.failedCount }} · 部分完成
            {{ agent.partialCount }} · 跳过 {{ agent.skippedCount }} · 取消 {{ agent.cancelledCount }}
          </p>
          <p>
            累计耗时 {{ duration(agent.durationMs) }}。<template v-if="agent.totalTokens === null">{{
              agent.modelCalls ? '模型未上报用量。' : '暂无模型调用。'
            }}</template>
          </p>
          <p v-if="agent.totalTokens !== null">
            已上报 {{ agent.reportedCalls }} / {{ agent.modelCalls }} 次调用的用量，输入
            {{ agent.inputTokens }}、输出 {{ agent.outputTokens }}，共 {{ agent.totalTokens }} Token。
          </p>
        </details>
      </section>
    </div>
  </div>
  <details class="panel scope">
    <summary><ChevronRight :size="15" />统计说明与项目记录</summary>
    <p>
      累计记录只计算已保存的数据。共有 {{ review.interviews.analyzed }} 轮问答已分析。重试或单独提取计入
      Agent 执行次数，不增加访谈轮数。
    </p>
    <p>
      共 {{ review.requirements.total }} 条需求，其中
      {{ review.requirements.confirmedWithSource }} 条已确认需求保留了访谈引文。变更中有
      {{ review.changes.rejected }} 份被驳回，提交与处理在时间线上分别展示。
    </p>
    <p>
      历史清理警告在重跑通过后仍保留。当前验证只使用与本次接入和版本匹配的最近一轮验收。覆盖率表示已关联用例的需求比例。
    </p>
  </details>
  <ElDialog
    v-if="pendingTurn"
    :model-value="true"
    class="arena-dialog acceptance-sheet scroll-dialog"
    width="640px"
    title="最早待分析的问答"
    align-center
    @close="pendingTurn = undefined"
  >
    <div v-if="problem" role="alert" class="ac-alert">
      {{ problem.message }} <button class="link-btn" @click="reload">重新读取问答</button>
    </div>
    <ReviewExchange v-else-if="turn" :turn="turn" />
    <p v-else role="status">正在读取问答…</p>
    <template #footer>
      <div class="ac-row">
        <button class="btn" @click="pendingTurn = undefined">返回概览</button>
        <button
          v-if="turn"
          class="btn primary"
          @click="emit('visit', { view: 'interview', sessionId: turn.sessionId })"
        >
          打开原会话
        </button>
      </div>
    </template>
  </ElDialog>
</template>
<style scoped>
.metrics.panel {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  padding: 0;
  overflow: hidden;
}
.metrics button {
  background: transparent;
  border: 0;
  display: grid;
  text-align: left;
  justify-items: start;
  align-content: start;
  gap: 4px;
  padding: 17px clamp(12px, 1.5vw, 26px);
  color: var(--text);
  font: inherit;
  position: relative;
}
.metrics button:hover {
  background: var(--hover);
}
.metrics button:focus-visible {
  outline-offset: -4px;
}
.metrics button + button::before {
  content: '';
  position: absolute;
  inset: 20px auto 20px 0;
  border-left: 1px solid var(--line);
}
.metrics .name {
  display: flex;
  align-items: center;
  gap: 7px;
  width: 100%;
  font-weight: 550;
  font-size: 13px;
}
.name svg:first-child {
  color: var(--primary-text);
}
.name svg:last-child {
  margin-left: auto;
  color: var(--muted);
}
.metrics strong {
  font-size: 27px;
  font-weight: 680;
  line-height: 1.4;
  font-variant-numeric: tabular-nums;
  color: var(--ink);
}
.overview-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.4fr) minmax(330px, 1fr);
  gap: 16px;
  align-items: start;
}
.side {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
}
.agent .ac-row {
  justify-content: space-between;
}
.count,
.number {
  color: var(--primary-text);
  background: var(--primary-soft);
  border-radius: 7px;
  min-width: 24px;
  text-align: center;
  font-size: 13px;
  font-weight: 650;
  line-height: 24px;
}
.count {
  margin-left: auto;
  padding-inline: 6px;
}
ol {
  margin: 14px 0 0;
  padding: 0;
  display: grid;
  gap: 9px;
  list-style: none;
}
li {
  display: flex;
  align-items: flex-start;
  gap: 11px;
  border-radius: 10px;
  padding: 12px 14px 8px;
  background: var(--canvas);
}
li .link-btn {
  margin-top: 3px;
}
.warning {
  background: var(--warning-soft);
  color: var(--warning);
}
.warning .link-btn {
  color: inherit;
}
.warning .number {
  background: var(--surface);
  color: inherit;
}
.clear {
  margin-top: 12px;
  display: flex;
  gap: 8px;
  color: var(--success);
  align-items: center;
}
.totals {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  padding: 13px 0;
  margin: 7px 0 10px;
  background: var(--canvas);
  border-radius: 10px;
  text-align: center;
}
.totals div + div {
  border-left: 1px solid var(--border);
}
dt {
  font-size: 12px;
  color: var(--muted);
}
dd {
  font-size: 19px;
  font-weight: 650;
  color: var(--ink);
}
details {
  font-size: 13px;
}
summary {
  list-style: none;
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 30px;
  cursor: pointer;
  color: var(--primary-text);
  font-weight: 550;
}
details[open] svg {
  transform: rotate(90deg);
}
details p {
  margin-top: 6px;
}
.panel.scope {
  padding-block: 11px;
}
@media (max-width: 1010px) {
  .overview-grid {
    grid-template-columns: minmax(0, 1fr) minmax(304px, 0.9fr);
  }
  .metrics button {
    padding-inline: 12px;
  }
}
@media (max-width: 800px) {
  .overview-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}
@media (max-width: 710px) {
  .metrics.panel {
    grid-template-columns: repeat(6, minmax(0, 1fr));
  }
  .metrics button {
    grid-column: span 2;
    padding: 12px;
    gap: 2px;
  }
  .metrics button:nth-child(n + 4) {
    grid-column: span 3;
    border-top: 1px solid var(--line);
  }
  .metrics button:nth-child(4)::before,
  .name svg:last-child {
    display: none;
  }
  .metrics strong {
    font-size: 23px;
  }
  .overview-grid,
  .side {
    gap: 12px;
  }
}
@media (max-width: 465px) {
  .metrics button {
    padding: 10px;
  }
  .metrics .small,
  .metrics .name {
    font-size: 12px;
  }
  .metrics .name {
    gap: 4px;
  }
  .metrics .name svg {
    width: 14px;
  }
  li {
    padding: 10px 11px 7px;
    font-size: 13px;
  }
}
</style>
