<script setup lang="ts">
import { shallowRef } from 'vue'
import { ElDialog } from 'element-plus'
import { ArrowRight, BadgeCheck, ListTodo } from '@lucide/vue'
import { getTurn } from '../api/eventEvidence'
import type { Finding } from '../api/projectReview'
import { useResource } from '../composables/useResource'
import type { EventType, ReviewVisit, TurnRef } from '../projectReview'
import ReviewExchange from './ReviewExchange.vue'

const props = defineProps<{
  projectId: number
  findings: Finding[]
  wide?: boolean
  backLabel?: string
}>()
const emit = defineEmits<{ visit: [to: ReviewVisit]; events: [type?: EventType] }>()
const pendingTurn = shallowRef<TurnRef>()
const {
  data: turn,
  problem,
  reload,
} = useResource(
  () => pendingTurn.value,
  (ref, signal) => getTurn(props.projectId, ref, signal),
)
function follow(finding: Finding) {
  const { to } = finding
  if (to.view === 'turn') pendingTurn.value = to.turn
  else if (to.view === 'timeline') emit('events', to.type)
  else emit('visit', to)
}
</script>
<template>
  <section class="panel findings" :class="{ wide }" aria-label="待核对项">
    <h2>
      <ListTodo :size="19" />待核对项<span class="count">{{ findings.length }}</span>
    </h2>
    <ol v-if="findings.length">
      <li
        v-for="(item, index) in findings"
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
        <button class="btn" @click="pendingTurn = undefined">
          {{ backLabel ?? (wide ? '返回评分' : '返回概览') }}
        </button>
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

@media (min-width: 900px) {
  .wide ol:has(li + li) {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
@media (max-width: 465px) {
  li {
    padding: 10px 11px 7px;
    font-size: 13px;
  }
}
</style>
