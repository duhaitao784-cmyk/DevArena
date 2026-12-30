<script setup lang="ts">
import { computed, ref } from 'vue'
import { ElDialog } from 'element-plus'
import type { Project } from '../api/projects'
import { compareRuns } from '../api/acceptanceComparison'
import { useResource } from '../composables/useResource'
import { localTime } from '../projects'
import { runLabels, checkLabels, deltaLabels, duration, type Report } from '../acceptance'
import CleanupReceipt from './CleanupReceipt.vue'
import { windowPassed, caseIds, windowCases, outcomes, outcome, windowDays } from '../practice'
import { requestCode } from '../changes'
import { differentWindow } from '../bookingRules'
const props = defineProps<{ project: Project; from: Report; to: Report }>()
defineEmits<{ close: [] }>()
const open = ref(true)
const selfTestChanges = computed(() => {
  const before = props.from.bookingWindow
  const after = props.to.bookingWindow
  if (!before || !after || windowDays(before) !== windowDays(after)) return
  const labels = windowCases(windowDays(before))
  return caseIds
    .filter((id) => outcome(before, id) !== outcome(after, id))
    .map((id) => ({
      title: labels[id][0],
      before: outcomes[outcome(before, id)],
      after: outcomes[outcome(after, id)],
    }))
})
const {
  data: result,
  problem,
  reload,
} = useResource(
  () => [props.from, props.to] as const,
  ([a, b], signal) => compareRuns(props.project, a, b, signal),
)
function sign(value: number) {
  return value > 0 ? '+' : value < 0 ? '−' : ''
}
</script>
<template>
  <ElDialog
    class="arena-dialog acceptance-sheet"
    title="验收对比"
    width="780px"
    align-center
    v-model="open"
    @closed="$emit('close')"
  >
    <div class="comparison" tabindex="0" role="region" aria-label="对比结果">
      <div class="pair">
        <div class="tile" v-for="(record, index) in [from, to]" :key="record.runId">
          <div class="ac-row">
            <strong>{{ index ? '本次' : '基准' }} · {{ record.runId.slice(0, 8) }}</strong>
            <span class="ac-tag" :class="record.status">{{ runLabels[record.status] }}</span>
          </div>
          <p>
            通过 {{ record.passed }} / {{ record.total }} · 应用 {{ record.applicationVersion }} · 接入
            v{{ record.integrationVersion }}
          </p>
          <p v-if="record.maxDaysAhead">
            预约上限 {{ record.maxDaysAhead }} 天 ·
            {{ record.ruleChangeId ? requestCode(record.ruleChangeId) : '场景默认' }}
          </p>
          <p v-else>预约上限未记录</p>
          <p v-if="from.bookingWindow || to.bookingWindow">
            Java 自测
            <template v-if="record.bookingWindow"
              >{{ windowPassed(record.bookingWindow) }} / {{ caseIds.length }} ·
              {{ windowDays(record.bookingWindow) }} 天</template
            >
            <template v-else>未记录</template>
          </p>
          <time :datetime="record.startedAt">{{ localTime(record.startedAt) }}</time>
        </div>
      </div>
      <div v-if="problem" role="alert" class="ac-alert">
        {{ problem.status === 400 ? '请选择先保存的报告作为基准，再打开较晚的报告。' : problem.message }}
        <button v-if="!problem.status || problem.status >= 500" class="link-btn" @click="reload">
          重新读取对比
        </button>
      </div>
      <p v-else-if="!result" role="status">正在核对报告…</p>
      <template v-else>
        <div class="summary ac-row">
          <strong>修复 {{ result.fixed }} 项</strong><strong>退化 {{ result.regressed }} 项</strong>
          <span>不变 {{ result.unchanged }} 项</span
          ><span>通过数 {{ sign(result.passedDelta) }}{{ Math.abs(result.passedDelta) }}</span>
          <span
            >耗时 {{ sign(result.durationDeltaMs)
            }}{{ duration(Math.abs(result.durationDeltaMs)) }}</span
          >
        </div>
        <p v-if="differentWindow(from, to)" class="ac-alert notice">
          两轮的预约规则不同。窗口末日和超出窗口两项单独列出，不计入修复或退化。
        </p>
        <p v-if="from.bookingWindow && to.bookingWindow && !selfTestChanges" class="muted small">
          Java 自测目标不同，分别展示当轮成绩。
        </p>
        <details v-if="selfTestChanges?.length" class="test-diff">
          <summary>Java 自测变化 · {{ selfTestChanges.length }} 项</summary>
          <p v-for="change in selfTestChanges" :key="change.title">
            <span>{{ change.title }}</span><span>{{ change.before }} → {{ change.after }}</span>
          </p>
        </details>
        <h3>{{ selfTestChanges ? '平台用例差异' : '用例差异' }}</h3>
        <p v-if="!result.differences.length">两轮检查的状态和结果码相同。</p>
        <p v-else class="muted small">从阻塞或跳过恢复执行的用例单独标记，只有失败变通过才计为修复。</p>
        <div v-for="entry in result.differences" :key="entry.id" class="difference">
          <div class="ac-row">
            <strong>{{ entry.after.title }}</strong><span class="ac-tag" :class="entry.change">{{
              deltaLabels[entry.change]
            }}</span>
            <code>{{ entry.id }}</code>
          </div>
          <p v-if="entry.change !== 'RULE_CHANGED'">预期 · {{ entry.after.expected }}</p>
          <div class="pair">
            <div v-for="(check, i) in [entry.before, entry.after]" :key="i" class="tile">
              <strong
                >{{ i ? '本次' : '基准' }} · {{ checkLabels[check.status] }} · {{ check.code }}</strong
              >
              <p v-if="entry.change === 'RULE_CHANGED'">{{ check.slot.date }} · {{ check.expected }}</p>
              <p>{{ check.actual }}</p>
            </div>
          </div>
        </div>
        <h3>清理结果{{ result.cleanupChanged ? '有变化' : '相同' }}</h3>
        <div class="pair">
          <div v-for="(record, i) in [from, to]" :key="record.runId">
            <p>{{ i ? '本次' : '基准' }}</p>
            <CleanupReceipt :receipt="record.cleanup" :label="i ? '本次清理回执' : '基准清理回执'" />
          </div>
        </div>
      </template>
    </div>
  </ElDialog>
</template>
<style scoped>
.comparison {
  max-height: calc(100dvh - 178px);
  overflow: auto;
  padding: 3px;
  font-size: 13px;
  scrollbar-width: thin;
}
.pair {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}
.tile {
  background: var(--canvas);
  padding: 10px 12px;
  border-radius: 10px;
}
time,
code {
  font-size: 12px;
  color: var(--muted);
}
p {
  margin-block: 5px;
}
.ac-alert,
.summary {
  margin-top: 12px;
}
.summary {
  gap: 6px 16px;
  background: var(--primary-soft);
  color: var(--primary-text);
  padding: 10px 12px;
  border-radius: 9px;
}
.difference {
  border-top: 1px solid var(--line);
  padding: 12px 0;
}
.test-diff {
  margin-top: 12px;
}
.test-diff summary {
  color: var(--primary-text);
  font-weight: 600;
  cursor: pointer;
}
.test-diff p {
  display: flex;
  justify-content: space-between;
  gap: 10px;
  align-items: center;
  padding: 5px 10px;
  background: var(--canvas);
  border-radius: 6px;
}
h3 {
  margin: 18px 0 5px;
}
@media (max-width: 600px) {
  .pair {
    grid-template-columns: minmax(0, 1fr);
    gap: 5px;
  }
}
</style>
