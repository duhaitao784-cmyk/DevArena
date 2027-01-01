<script setup lang="ts">
import { FileSearch, ArrowRight } from '@lucide/vue'
import { computed, defineAsyncComponent } from 'vue'
import { eventEvidence } from '../api/eventEvidence'
import type { Project } from '../api/projects'
import type { ProjectEvent } from '../api/projectEvents'
import { differences } from '../changes'
import { useResource } from '../composables/useResource'
import { eventDay, eventLabels, eventTime, eventStatusLabel, type ReviewVisit } from '../projectReview'
import { changeLabels, kindLabels } from '../requirements'
import ChangeDiff from './ChangeDiff.vue'
import ExecutionEvidence from './ExecutionEvidence.vue'
import ProjectStatus from './ProjectStatus.vue'
import ReviewExchange from './ReviewExchange.vue'
const IncidentReportView = defineAsyncComponent(() => import('./IncidentReportView.vue'))
const RunReport = defineAsyncComponent(() => import('./RunReport.vue'))
const DeliveryReview = defineAsyncComponent(() => import('./DeliveryReview.vue'))
const props = defineProps<{ project: Project; event: ProjectEvent }>()
const emit = defineEmits<{ visit: [target: ReviewVisit] }>()
const {
  data: detail,
  problem,
  reload,
} = useResource(
  () => props.event,
  (event, signal) => eventEvidence(props.project, event, signal),
)
const completedSinceLoad = computed(() => {
  const entry = detail.value
  return (
    props.event.status === 'REVIEWING' &&
    entry?.type === 'CLIENT_DELIVERY' &&
    entry.receipt &&
    entry.receipt.status !== 'REVIEWING'
  )
})
</script>
<template>
  <header>
    <div class="ac-row">
      <h2><FileSearch :size="19" />{{ event.title }}</h2>
      <span v-if="event.status && !completedSinceLoad" class="ac-tag" :class="event.status">{{
        eventStatusLabel(event)
      }}</span>
    </div>
    <p class="muted small">
      {{ eventLabels[event.type] }} ·
      <time :datetime="event.occurredAt"
        >{{ eventDay(event.occurredAt) }} {{ eventTime(event.occurredAt, true) }}</time
      >
      · {{ event.eventId }}
    </p>
  </header>
  <div v-if="problem" role="alert" class="ac-alert">
    <strong>无法读取原记录 · {{ problem.code }}</strong>
    <p>{{ problem.message }}</p>
    <button class="link-btn" @click="reload">重新读取原记录</button>
  </div>
  <p v-else-if="!detail" class="page-message" role="status">正在读取原记录…</p>
  <div v-else-if="detail.type === 'PROJECT_CREATED'" class="content-block">
    <div class="ac-row">
      <h3>{{ detail.project.name }}</h3>
      <ProjectStatus :status="detail.project.status" />
    </div>
    <dl>
      <dt>项目编号</dt>
      <dd>#{{ detail.project.id }}</dd>
      <dt>创建时场景</dt>
      <dd>{{ detail.project.scenarioId }} · 第 {{ detail.project.scenarioRevision }} 版</dd>
    </dl>
    <p class="muted small">
      项目名称和归档状态以当前信息为准。改名、归档、接入和用例关联没有完整的操作记录。
    </p>
  </div>
  <ExecutionEvidence
    v-else-if="detail.type === 'AGENT_EXECUTION'"
    :project-id="project.id"
    :item="detail.execution"
    @report="emit('visit', { view: 'review', feedback: '1', reportId: $event })"
  />
  <template v-else-if="detail.type === 'INTERVIEW_TURN'">
    <ReviewExchange :turn="detail.turn" />
    <footer>
      <button
        class="link-btn"
        @click="emit('visit', { view: 'interview', sessionId: detail.turn.sessionId })"
      >
        打开原会话<ArrowRight :size="14" />
      </button>
    </footer>
  </template>
  <template v-else-if="detail.type === 'REQUIREMENT_VERSION'">
    <div class="content-block">
      <div class="ac-row">
        <span class="ac-tag">{{ changeLabels[detail.version.type] }}</span>
        <span class="ac-tag">{{ kindLabels[detail.version.kind] }}</span>
        <span class="muted">第 {{ detail.version.version }} 版快照</span>
      </div>
      <h3>{{ detail.version.title }}</h3>
      <p class="prose">{{ detail.version.description }}</p>
      <div v-if="detail.version.reason" class="note">
        <strong>变动原因</strong>
        <p class="prose">{{ detail.version.reason }}</p>
      </div>
      <div v-if="detail.version.sourceQuote" class="quote">
        <strong>初次访谈引文 · 回答 #{{ detail.version.sourceMessageId }}</strong>
        <p class="prose">{{ detail.version.sourceQuote }}</p>
      </div>
      <p v-if="detail.version.changeRequestId" class="small muted">
        此版由变更申请 #{{ detail.version.changeRequestId }} 批准生效，修改依据见变更申请。
      </p>
    </div>
    <footer class="ac-row">
      <button
        v-if="detail.version.changeRequestId"
        class="link-btn"
        @click="emit('visit', { view: 'changes', requestId: detail.version.changeRequestId })"
      >
        查看关联变更<ArrowRight :size="14" />
      </button>
      <button
        class="link-btn"
        @click="emit('visit', { view: 'requirements', requirementId: detail.version.id })"
      >
        查看当前需求<ArrowRight :size="14" />
      </button>
      <button
        v-if="detail.version.sourceSessionId"
        class="link-btn"
        @click="emit('visit', { view: 'interview', sessionId: detail.version.sourceSessionId })"
      >
        打开原会话<ArrowRight :size="14" />
      </button>
    </footer>
  </template>
  <template v-else-if="detail.type === 'CHANGE_REQUESTED' || detail.type === 'CHANGE_DECIDED'">
    <div class="content-block">
      <p>
        <strong
          >需求 #{{ detail.change.requirementId }} · 提交时第 {{ detail.change.baseVersion }} 版</strong
        >
      </p>
      <p v-if="detail.type === 'CHANGE_REQUESTED'" class="muted">
        提交时申请待审核，原版本仍生效。审批结果另列为事件。
      </p>
      <p v-else-if="detail.change.appliedVersion" class="decision">
        已批准，第 {{ detail.change.appliedVersion }} 版生效。
      </p>
      <p v-else>已驳回，保留第 {{ detail.change.baseVersion }} 版。</p>
      <ChangeDiff
        :rows="differences(detail.change.before, detail.change.proposed)"
        from="提交前"
        :to="detail.type === 'CHANGE_DECIDED' && detail.change.appliedVersion ? '批准后' : '申请方案'"
      />
      <dl>
        <dt>变更原因</dt>
        <dd>{{ detail.change.reason }}</dd>
        <dt>影响范围</dt>
        <dd>{{ detail.change.impact }}</dd>
        <template v-if="detail.type === 'CHANGE_DECIDED' && detail.change.decisionReason">
          <dt>审批意见</dt>
          <dd>{{ detail.change.decisionReason }}</dd>
        </template>
      </dl>
      <div v-if="detail.change.sourceQuote" class="quote">
        <strong>协商依据 · 回答 #{{ detail.change.sourceMessageId }}</strong>
        <p class="prose">{{ detail.change.sourceQuote }}</p>
      </div>
    </div>
    <footer class="ac-row">
      <button class="link-btn" @click="emit('visit', { view: 'changes', requestId: detail.change.id })">
        查看变更申请<ArrowRight :size="14" />
      </button>
      <button
        class="link-btn"
        @click="emit('visit', { view: 'requirements', requirementId: detail.change.requirementId })"
      >
        查看当前需求<ArrowRight :size="14" />
      </button>
    </footer>
  </template>
  <template v-else-if="detail.type === 'CLIENT_TASK' || detail.type === 'CLIENT_DELIVERY'">
    <div class="content-block">
      <strong>预约上限 {{ detail.task.fromDays }} → {{ detail.task.toDays }} 天</strong>
      <p v-if="completedSinceLoad" class="muted small">
        加载时间线时还在验收，以下是随后保存的回执。刷新时间线可更新列表状态。
      </p>
      <p v-if="detail.type === 'CLIENT_TASK'" class="prose">{{ detail.task.message }}</p>
      <DeliveryReview
        v-else-if="detail.receipt"
        :latest="detail.receipt"
        :disabled="false"
        @report="emit('visit', { view: 'acceptance', runId: $event })"
      />
      <p v-else>旧版交付仅保留平台报告，未保存专项试订回执。</p>
    </div>
    <footer class="ac-row">
      <button
        v-if="detail.type === 'CLIENT_TASK'"
        class="link-btn"
        @click="emit('visit', { view: 'acceptance', runId: detail.task.baselineRunId })"
      >
        查看触发来信的验收报告<ArrowRight :size="14" />
      </button>
      <button
        v-else-if="!detail.receipt"
        class="link-btn"
        @click="emit('visit', { view: 'acceptance', runId: detail.runId })"
      >
        查看原交付报告<ArrowRight :size="14" />
      </button>
      <button class="link-btn" @click="emit('visit', { view: 'letter', taskId: detail.task.id })">
        查看来信当前进度<ArrowRight :size="14" />
      </button>
    </footer>
  </template>
  <template v-else-if="detail.type === 'ACCEPTANCE_RUN'">
    <RunReport
      :report="detail.run"
      :disabled="false"
      :temporary="false"
      in-timeline
      @coverage="emit('visit', { view: 'coverage', runId: detail.run.runId })"
    />
    <footer>
      <button class="link-btn" @click="emit('visit', { view: 'acceptance', runId: detail.run.runId })">
        前往验收历史<ArrowRight :size="14" />
      </button>
    </footer>
  </template>
  <template v-else-if="detail.type === 'INCIDENT_RUN'">
    <IncidentReportView
      class="embedded"
      :report="detail.incident"
      @acceptance="emit('visit', { view: 'acceptance', runId: $event })"
      @review="emit('visit', { view: 'incidents', review: '1', asOfRunId: $event })"
    />
    <footer>
      <button
        class="link-btn"
        @click="emit('visit', { view: 'incidents', runId: detail.incident.runId })"
      >
        前往演练历史<ArrowRight :size="14" />
      </button>
    </footer>
  </template>
</template>
<style scoped>
header {
  border-bottom: 1px solid var(--line);
  margin-bottom: 16px;
  padding-bottom: 14px;
}
header .muted {
  margin-top: 6px;
  font-size: 12px;
}
header svg {
  flex: none;
}
.ac-tag:is(.SUCCEEDED, .CONFIRMED, .APPROVED) {
  background: var(--success-soft);
  color: var(--success);
}
.ac-tag:is(.PARTIAL, .PENDING) {
  background: var(--warning-soft);
  color: var(--warning);
}
.ac-tag.REJECTED {
  background: var(--fail-soft);
  color: var(--fail-text);
}
.content-block {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
}
h3 {
  font-size: 17px;
}
dl {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 6px 15px;
  padding: 14px;
  background: var(--canvas);
  border-radius: 10px;
}
dt {
  color: var(--muted);
}
dd,
.prose {
  white-space: pre-wrap;
  line-height: 1.8;
}
strong {
  color: var(--ink);
}
.quote,
.note {
  background: var(--canvas);
  padding: 12px 15px;
  border-radius: 11px;
}
.quote {
  background: var(--primary-soft);
}
.quote strong,
.note strong {
  display: block;
  font-size: 13px;
  margin-bottom: 4px;
}
.quote strong {
  color: var(--primary-text);
}
.decision {
  color: var(--success);
}
footer {
  padding-top: 12px;
  margin-top: 16px;
  border-top: 1px solid var(--line);
}
footer.ac-row {
  column-gap: 18px;
}
.panel.embedded {
  padding: 0;
  border: none;
  box-shadow: none;
}
@media (max-width: 500px) {
  dl {
    grid-template-columns: minmax(0, 1fr);
    gap: 4px;
  }
  dd + dt {
    margin-top: 5px;
  }
}
</style>
