<script setup lang="ts">
import { computed } from 'vue'
import {
  Activity,
  ChartNoAxesColumn,
  ClipboardCheck,
  FileSearch,
  ScanSearch,
  ShieldQuestion,
} from '@lucide/vue'
import { runLabels } from '../acceptance'
import type { ProjectReview } from '../api/projectReview'
import { reasons } from '../coverage'
import { reviewLabels } from '../incidentReview'
import { verificationLabels, type EventType, type ReviewVisit } from '../projectReview'
import { localTime } from '../projects'

const props = defineProps<{ checks: ProjectReview['verification'] }>()
defineEmits<{ visit: [to: ReviewVisit]; events: [type?: EventType] }>()
const run = computed(() => props.checks.acceptance)
const coverage = computed(() => props.checks.coverage)
const drills = computed(() => props.checks.incidents)
</script>
<template>
  <section class="panel verification" aria-label="当前验证">
    <div class="ac-row heading">
      <h2><ScanSearch :size="19" />当前验证</h2>
      <span class="ac-tag" :class="checks.state">{{ verificationLabels[checks.state] }}</span>
    </div>
    <div v-if="!coverage || !drills" class="unavailable">
      <ShieldQuestion :size="30" />
      <h3>{{ checks.state === 'NO_SUITE' ? '此场景暂无自动验收套件' : '项目原场景版本不可用' }}</h3>
      <p>
        {{
          checks.state === 'NO_SUITE'
            ? '可以继续复盘访谈问答、需求版本和变更申请。'
            : '仍可通过时间线查看保存的问答、版本和历史报告。'
        }}
      </p>
      <button class="btn" @click="$emit('events')">查看事件时间线</button>
    </div>
    <template v-else>
      <article aria-label="整轮验收">
        <header class="ac-row">
          <h3><ClipboardCheck :size="17" />整轮验收</h3>
          <span v-if="run" class="ac-tag" :class="run.status">{{ runLabels[run.status] }}</span>
          <button
            class="link-btn"
            @click="$emit('visit', { view: 'acceptance', runId: checks.latestRunId ?? undefined })"
          >
            <FileSearch :size="15" />{{
              run ? '查看验收报告' : checks.latestRunId ? '查看旧报告' : '接入验收'
            }}
          </button>
        </header>
        <template v-if="run">
          <p class="stat">
            <strong>{{ run.passed }}</strong> / {{ run.total }} 项通过
          </p>
          <div class="meter" aria-hidden="true">
            <i :style="{ flex: run.passed }"></i><i class="failed" :style="{ flex: run.failed }"></i
            ><i class="blocked" :style="{ flex: run.blocked }"></i
            ><i class="other" :style="{ flex: run.skipped }"></i>
          </div>
          <p>失败 {{ run.failed }} · 阻塞 {{ run.blocked }} · 跳过 {{ run.skipped }}</p>
          <p class="muted">
            <time :datetime="run.startedAt">{{ localTime(run.startedAt) }}</time> · 接入 v{{
              run.integrationVersion
            }}
            · 应用 {{ run.applicationVersion }} · 用例 v{{ run.suiteVersion }}
            <template v-if="run.maxDaysAhead"> · 预约上限 {{ run.maxDaysAhead }} 天</template>
          </p>
          <p v-if="run.cleanupStatus === 'REVIEW_REQUIRED'" class="warning-text">
            本轮验收的预约清理待核对。
          </p>
        </template>
        <p v-else-if="checks.state === 'NOT_RUN'" class="muted">
          尚无验收报告。接入学员应用并完成首次验收后，可在这里核对结果。
        </p>
        <p v-else class="muted">
          {{ coverage.reason ? reasons[coverage.reason] : '当前没有适用的验收报告。' }}
        </p>
      </article>
      <article aria-label="当前需求覆盖">
        <header class="ac-row">
          <h3><ChartNoAxesColumn :size="17" />需求覆盖</h3>
          <button class="link-btn" @click="$emit('visit', { view: 'coverage' })">
            <FileSearch :size="15" />查看需求覆盖
          </button>
        </header>
        <template v-if="coverage.coverageRate !== null">
          <div class="ac-row rates">
            <p class="stat">
              <strong>{{ coverage.coverageRate }}%</strong> 覆盖率
            </p>
            <p>已关联 {{ coverage.covered }} / {{ coverage.total }} 条</p>
          </div>
          <div class="meter" aria-hidden="true">
            <i class="covered" :style="{ flex: coverage.covered }"></i
            ><i class="other" :style="{ flex: coverage.uncovered }"></i>
          </div>
          <p class="outcomes">
            <b>通过 {{ coverage.passed }}</b> · 失败 {{ coverage.failed }} · 阻塞
            {{ coverage.blocked }} ·
            <b :class="{ 'warning-text': coverage.notRun }">待验收 {{ coverage.notRun }}</b> · 未覆盖
            {{ coverage.uncovered }}
          </p>
          <p v-if="coverage.reason === 'NO_SNAPSHOT'" class="warning-text">{{ reasons.NO_SNAPSHOT }}</p>
          <p v-else-if="run && coverage.notRun" class="muted">
            覆盖率按关联用例计算。当前版本仍有 {{ coverage.notRun }} 条需求待验收。
          </p>
        </template>
        <p v-else class="muted">暂无已确认需求，覆盖率暂不计算。</p>
      </article>
      <article aria-label="本轮故障演练">
        <header class="ac-row">
          <h3><Activity :size="17" />本轮演练</h3>
          <span class="ac-tag" :class="drills.status">{{ reviewLabels[drills.status] }}</span>
          <button
            class="link-btn"
            @click="
              $emit('visit', {
                view: 'incidents',
                review: '1',
                asOfRunId: drills.asOfRunId ?? undefined,
              })
            "
          >
            <FileSearch :size="15" />{{ drills.asOfRunId ? '回看本轮复盘' : '查看综合复盘' }}
          </button>
        </header>
        <template v-if="drills.total">
          <p class="stat">
            <strong>{{ drills.passed }}</strong> / {{ drills.total }} 题通过
          </p>
          <div class="meter" aria-hidden="true">
            <i :style="{ flex: drills.passed }"></i
            ><i class="failed" :style="{ flex: drills.failed }"></i
            ><i class="blocked" :style="{ flex: drills.blocked }"></i
            ><i class="other" :style="{ flex: drills.notRun }"></i>
          </div>
          <p>失败 {{ drills.failed }} · 阻塞 {{ drills.blocked }} · 未执行 {{ drills.notRun }}</p>
          <p class="muted">
            目录 v{{ drills.catalogRevision }} · {{ drills.runCount }} 份报告 ·
            {{ drills.triggered }} 题确认触发 · {{ drills.cleanupReviewCount }} 份清理警告
          </p>
        </template>
        <p v-else class="muted">当前场景没有演练目录。</p>
      </article>
    </template>
  </section>
</template>
<style scoped>
.verification {
  font-size: 13px;
}
.heading,
.rates {
  justify-content: space-between;
}
.ac-tag.CURRENT {
  background: var(--primary-soft);
  color: var(--primary-text);
}
.ac-tag.STALE,
.ac-tag.SCENARIO_UNAVAILABLE {
  background: var(--warning-soft);
  color: var(--warning);
}
article {
  padding-block: 16px;
}
article + article {
  border-top: 1px solid var(--line);
}
article:last-child {
  padding-bottom: 0;
}
h3 {
  font-size: 15px;
  display: flex;
  align-items: center;
  gap: 6px;
}
h3 svg {
  color: var(--primary-text);
}
header {
  margin-bottom: 6px;
}
header button {
  margin-left: auto;
}
.stat {
  color: var(--muted);
  font-size: 14px;
}
.stat strong {
  font-size: 23px;
  line-height: 1.45;
  letter-spacing: -0.3px;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}
.meter {
  display: flex;
  background: var(--line);
  height: 7px;
  margin: 8px 0 9px;
  overflow: hidden;
  border-radius: 6px;
}
.meter i {
  background: var(--success);
}
.meter .failed {
  background: var(--fail-text);
}
.meter .blocked {
  background: var(--warning);
}
.meter .other {
  background: var(--line);
}
.meter .covered {
  background: var(--primary);
}
p + p {
  margin-top: 3px;
}
.rates p {
  margin-top: 0;
}
.unavailable {
  display: grid;
  justify-items: center;
  gap: 9px;
  text-align: center;
  padding: 36px 10px;
  color: var(--muted);
}
.unavailable svg {
  color: var(--primary-text);
}
.unavailable button {
  margin-top: 8px;
}
</style>
