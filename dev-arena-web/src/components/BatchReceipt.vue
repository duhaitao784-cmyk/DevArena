<script setup lang="ts">
import { computed, ref } from 'vue'
import { ChevronRight, Download, GitCompareArrows } from '@lucide/vue'
import { checks } from '../api/deliveryPerformance'
import { batchLabels, itemLabels, type Batch } from '../api/regressionBatches'
import { needsCleanup } from '../api/regressions'
import { differentWindow } from '../bookingRules'
import { downloadFile } from '../download'
import { localTime } from '../projects'
import CopyCode from './CopyCode.vue'
import RegressionReceipt from './RegressionReceipt.vue'

const props = defineProps<{ batch: Batch; temporary?: boolean; historical?: boolean }>()
const compare = ref(false)
const hasPrior = computed(() => props.batch.items.some((row) => row.previous))
const running = computed(() => props.batch.status === 'RUNNING')
function download() {
  const suffix = props.temporary ? '-unconfirmed' : ''
  downloadFile(
    'regression-batch-' + props.batch.batchId + suffix + '.json',
    JSON.stringify(props.batch, null, 2),
    'application/json',
  )
}
</script>
<template>
  <section aria-label="批次回执" class="batch">
    <header class="ac-row">
      <h3>第 {{ batch.attempt }} 批 · 批次回执</h3>
      <span class="ac-tag" :class="{ BLOCKED: batch.status === 'PAUSED' }">{{
        batchLabels[batch.status]
      }}</span>
      <span v-if="historical" class="muted">历史记录</span>
      <button class="link-btn" @click="download"><Download :size="14" />下载批次回执</button>
    </header>
    <div class="muted">
      {{ localTime(batch.completedAt ?? batch.startedAt) }} · 上限 {{ batch.maxDaysAhead }} 天 · 应用
      {{ batch.applicationVersion }} · 接入 v{{ batch.integrationVersion }}
    </div>
    <CopyCode :value="batch.batchId" label="复制批次编号" />
    <div class="ac-row" role="status">
      <span class="ac-tag PASSED">通过 {{ batch.passed }} 项</span>
      <span class="ac-tag" :class="{ FAILED: batch.failed }">失败 {{ batch.failed }} 项</span>
      <span class="ac-tag" :class="{ BLOCKED: batch.blocked }">阻塞 {{ batch.blocked }} 项</span>
      <span class="ac-tag">{{ running ? '未开始' : '跳过' }} {{ batch.skipped }} 项</span>
      <button v-if="hasPrior" class="link-btn" :aria-expanded="compare" @click="compare = !compare">
        <GitCompareArrows :size="15" />对比上次批次
      </button>
    </div>
    <p v-if="batch.reason" class="ac-alert" role="alert">{{ batch.reason }}</p>
    <section v-if="compare" class="compare" aria-label="批次对比">
      <strong>批次对比</strong>
      <p class="muted">逐题对照上一次实际执行它的批次。某题被跳过时，沿用更早的有效记录。</p>
      <div v-for="row in batch.items" :key="row.runId">
        <strong>{{ checks[row.check] }} · 来信 #{{ row.taskId }}</strong>
        <p v-if="!row.previous">没有更早的批次结果。</p>
        <template v-else>
          <p v-if="differentWindow(row.previous, batch)" class="warning-text">
            规则已变化，不可直接比较。预约上限 {{ row.previous.maxDaysAhead }} →
            {{ batch.maxDaysAhead }} 天。 第 {{ row.previous.attempt }} 批{{
              itemLabels[row.previous.status]
            }}，第 {{ batch.attempt }} 批{{
              row.status === 'SKIPPED' && running ? '未开始' : itemLabels[row.status]
            }}。
          </p>
          <p v-else>
            第 {{ row.previous.attempt }} 批 → 第 {{ batch.attempt }} 批 ·
            {{ itemLabels[row.previous.status] }} →
            {{ row.status === 'SKIPPED' && running ? '未开始' : itemLabels[row.status] }}
          </p>
          <p
            v-if="
              batch.integrationVersion !== row.previous.integrationVersion ||
              batch.applicationVersion !== row.previous.applicationVersion
            "
          >
            应用 {{ row.previous.applicationVersion }}（接入 v{{ row.previous.integrationVersion }}）→
            {{ batch.applicationVersion }}（接入 v{{ batch.integrationVersion }}）
          </p>
        </template>
      </div>
    </section>
    <div v-for="(row, i) of batch.items" :key="row.runId">
      <details v-if="row.run" :open="needsCleanup(row.run)">
        <summary class="ac-row">
          <ChevronRight :size="14" />
          <strong>{{ i + 1 }}. {{ checks[row.check] }}</strong>
          <span>来信 #{{ row.taskId }}</span>
          <span v-if="needsCleanup(row.run)" class="warning-text">清理待核实</span>
          <span class="ac-tag" :class="row.status">{{ itemLabels[row.status] }}</span>
        </summary>
        <RegressionReceipt :latest="row.run" :temporary="temporary" embedded />
      </details>
      <p v-else class="ac-row skipped">
        {{ i + 1 }}. {{ checks[row.check] }} · 来信 #{{ row.taskId }}
        <span class="ac-tag">{{ running ? '未开始' : '跳过' }}</span>
      </p>
    </div>
  </section>
</template>
<style scoped>
.batch {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 7px;
  font-size: 13px;
  padding-block: 14px;
  border-top: 1px solid var(--line);
}
button,
summary .ac-tag,
.skipped .ac-tag {
  margin-left: auto;
}
.compare,
details,
.skipped {
  background: var(--canvas);
  border-radius: 9px;
  padding: 9px 12px;
}
.compare > div {
  margin-top: 7px;
  border-top: 1px solid var(--line);
  padding-top: 7px;
}
summary {
  cursor: pointer;
}
details[open] {
  background: var(--surface);
  outline: 1px solid var(--line);
  margin-block: 1px;
}
details[open] summary svg {
  transform: rotate(90deg);
}
strong {
  color: var(--ink);
}
</style>
