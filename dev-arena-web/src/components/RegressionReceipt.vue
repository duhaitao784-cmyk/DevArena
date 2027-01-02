<script setup lang="ts">
import { computed, nextTick, ref, shallowRef } from 'vue'
import { ChevronLeft, ChevronRight, Download, History } from '@lucide/vue'
import { checkLabels, slotText } from '../acceptance'
import { checks } from '../api/deliveryPerformance'
import { listPracticeRuns, practiceResults, type PracticeRun } from '../api/regressions'
import { useResource } from '../composables/useResource'
import { downloadFile } from '../download'
import { outcomes } from '../practice'
import { localTime } from '../projects'
import CleanupReceipt from './CleanupReceipt.vue'
import CopyCode from './CopyCode.vue'

const props = defineProps<{ latest: PracticeRun; temporary?: boolean; embedded?: boolean }>()
const expanded = ref(false)
const cursors = ref<number[]>([])
const selected = shallowRef<PracticeRun>()
const receipt = ref<HTMLElement>()
const run = computed(() => selected.value ?? props.latest)
const result = computed(() => run.value.inspection)
const {
  data: history,
  problem,
  reload,
} = useResource(
  () => (expanded.value ? { before: cursors.value.at(-1) } : undefined),
  ({ before }, signal) => listPracticeRuns(props.latest.projectId, props.latest, before, signal),
)
const oldest = computed(() => history.value?.at(-1)?.attempt ?? 0)
function choose(row: PracticeRun) {
  selected.value = row
  nextTick(() => {
    receipt.value?.focus({ preventScroll: true })
    receipt.value?.scrollIntoView({ block: 'nearest' })
  })
}
function download() {
  const filename = 'practice-' + run.value.runId + (props.temporary ? '-unconfirmed' : '') + '.json'
  downloadFile(filename, JSON.stringify(run.value, null, 2), 'application/json')
}
</script>
<template>
  <section ref="receipt" tabindex="-1" class="practice-receipt" aria-label="练习回执" aria-live="polite">
    <header class="ac-row">
      <h3>练习回执</h3>
      <strong>第 {{ run.attempt }} 次练习</strong>
      <span class="ac-tag" :class="run.status">{{ practiceResults[run.status] }}</span>
      <span v-if="run.runId !== latest.runId" class="muted">历史记录</span>
      <button v-if="run.completedAt" class="link-btn" @click="download">
        <Download :size="14" />下载回执
      </button>
    </header>
    <p class="muted">
      {{ localTime(run.completedAt ?? run.startedAt) }} · {{ checks[run.check] }} · 上限
      {{ run.maxDaysAhead }} 天<br />
      应用 {{ run.applicationVersion }} · 接入 v{{ run.integrationVersion }} · 对应第
      {{ run.failedAttempt }} 次交付
    </p>
    <CopyCode :value="run.runId" label="复制练习编号" />
    <p v-if="run.reason" :class="{ 'warning-text': run.status === 'BLOCKED' }">{{ run.reason }}</p>
    <p v-if="run.status === 'RUNNING'">复测仍在进行，请稍后刷新错题本，不要重复提交。</p>
    <template v-if="result">
      <p v-if="run.check === 'OLD_ORDER'">
        旧单样本 · {{ result.existingOrder ? outcomes[result.existingOrder] : '未验证' }}
      </p>
      <ol v-else>
        <li v-for="step in result.checks" :key="step.id">
          <div class="ac-row">
            <strong>{{ step.title }}</strong>
            <span class="ac-tag" :class="step.status">{{ checkLabels[step.status] }}</span>
            <span class="muted">{{ slotText(step.slot) }}</span>
          </div>
          <p>预期　{{ step.expected }}</p>
          <p>
            实际　{{ step.actual }} · <code>{{ step.code }}</code>
          </p>
        </li>
      </ol>
      <CleanupReceipt :receipt="result.cleanup" label="练习清理回执" />
    </template>
    <p v-else-if="run.status === 'BLOCKED'" class="ac-alert">
      本轮没有完整检查记录。请按练习编号在原应用中核实试订和清理结果。
    </p>
    <div v-if="!temporary && !embedded" class="ac-row">
      <button class="link-btn" :aria-expanded="expanded" @click="expanded = !expanded">
        <History :size="15" />练习历史
      </button>
      <button v-if="run.runId !== latest.runId" class="link-btn" @click="choose(latest)">
        回到最近一次
      </button>
    </div>
  </section>
  <section v-if="expanded" aria-label="练习历史" class="practice-history">
    <div v-if="problem" class="ac-alert" role="alert">
      {{ problem.message }} <button class="link-btn" @click="reload">重新读取练习历史</button>
    </div>
    <template v-else-if="history">
      <button
        v-for="row in history"
        class="entry"
        :key="row.runId"
        :aria-pressed="run.runId === row.runId"
        @click="choose(row)"
      >
        <span class="ac-row">
          第 {{ row.attempt }} 次练习
          <span class="ac-tag" :class="row.status">{{ practiceResults[row.status] }}</span>
          {{ localTime(row.completedAt ?? row.startedAt) }}
        </span>
        <code>{{ row.runId }}</code>
      </button>
      <div class="ac-row" v-if="cursors.length || oldest > 1">
        <button class="link-btn" :disabled="!cursors.length" @click="cursors.pop()">
          <ChevronLeft :size="15" />较新记录
        </button>
        <button class="link-btn" :disabled="oldest <= 1" @click="cursors.push(oldest)">
          较早记录<ChevronRight :size="15" />
        </button>
      </div>
    </template>
    <p v-else role="status">正在读取练习历史…</p>
  </section>
</template>
<style scoped>
.practice-receipt,
.practice-history {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 7px;
  font-size: 13px;
}
.practice-receipt {
  border-top: 1px solid var(--line);
  padding-top: 14px;
  margin-top: 15px;
  outline: none;
}
header button {
  margin-left: auto;
}
ol {
  list-style: none;
  padding: 0;
}
li,
.entry {
  padding: 9px 12px;
  border-radius: 8px;
  background: var(--canvas);
}
li + li {
  margin-top: 6px;
}
li strong {
  color: var(--ink);
}
.entry {
  color: var(--text);
  text-align: left;
}
.entry:hover {
  background: var(--hover);
}
.entry[aria-pressed='true'] {
  background: var(--primary-soft);
  color: var(--primary-text);
}
code {
  font-size: 12px;
}
</style>
