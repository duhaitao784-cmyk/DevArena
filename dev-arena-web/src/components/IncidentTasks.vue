<script setup lang="ts">
import { computed } from 'vue'
import {
  BellRing,
  CheckCircle2,
  ChevronRight,
  CircleAlert,
  ClipboardCheck,
  Files,
  ListChecks,
  Play,
  Repeat2,
  ScanLine,
  Users,
} from '@lucide/vue'
import { difficulties } from '../api/catalog'
import { capabilityLabel } from '../integration'
import { incidentLabel, preflightLabels, type Catalog, type Readiness, type Topic } from '../incidents'
import type { Snapshot } from '../api/incidents'
import CopyCode from './CopyCode.vue'

const props = defineProps<{
  catalog: Catalog
  chosen?: Topic
  task?: string
  entry?: Readiness
  snapshot?: Snapshot
  writable: boolean
  canStart?: boolean
  pending: boolean
  disabled: boolean
  error: boolean
}>()
defineEmits<{ choose: [id: string]; start: []; acceptance: [id?: string]; refresh: [] }>()
const check = computed(() => props.snapshot?.check)
const topics = computed(() =>
  props.catalog.incidents.map((t) => ({
    ...t,
    state: check.value?.incidents.find((r) => r.id === t.id),
  })),
)
function icon(id: string) {
  return id === 'booking-01'
    ? Repeat2
    : id === 'booking-02'
      ? Users
      : id === 'booking-03'
        ? BellRing
        : ScanLine
}
function label(row: Readiness) {
  return row.status === 'READY' && !row.executionEnabled ? '暂未开放' : preflightLabels[row.status]
}
const action = computed(() => {
  switch (props.entry?.reason) {
    case 'INTEGRATION_NOT_BOUND':
      return '去绑定应用'
    case 'INTEGRATION_NOT_CONNECTED':
      return '去检查连接'
    case 'DEPENDENCY_UNAVAILABLE':
    case 'MISSING_CAPABILITIES':
      return '查看接入说明'
    case 'STALE_ACCEPTANCE':
    case 'CASES_NOT_PASSED':
      return '去重新验收'
    case 'NO_ACCEPTANCE_RUN':
      return '去自动验收'
    default:
      return undefined
  }
})
</script>
<template>
  <div class="incident-columns">
    <section class="panel topics" aria-label="演练目录">
      <div class="ac-row heading">
        <h2><Files :size="18" />演练目录</h2>
        <span class="muted small">共 {{ topics.length }} 项</span>
      </div>
      <div v-if="check" class="counts small" role="status">
        <span
          v-for="(count, state) in {
            READY: check.ready,
            BLOCKED: check.blocked,
            UNSUPPORTED: check.unsupported,
          }"
          :key="state"
          :class="state"
        >
          {{ { READY: '满足', BLOCKED: '待处理', UNSUPPORTED: '缺依赖' }[state] }} {{ count }}
        </span>
      </div>
      <div class="choices" role="group" aria-label="选择演练任务">
        <button
          v-for="t in topics"
          :key="t.id"
          :disabled="disabled"
          :aria-pressed="chosen?.id === t.id"
          @click="$emit('choose', t.id)"
        >
          <span class="symbol" :class="t.difficulty"><component :is="icon(t.id)" :size="19" /></span>
          <span class="topic-title"
            ><strong>{{ incidentLabel(t.id) }}</strong
            ><span class="muted small">{{ t.title }}</span></span
          >
          <span v-if="t.state" class="ac-tag" :class="t.state.status">{{ label(t.state) }}</span>
        </button>
      </div>
      <p class="muted small footnote">预检只读取已保存的接入信息和最近一轮验收，不会创建预约。</p>
    </section>
    <section v-if="!chosen" class="panel page-message" role="alert">
      演练题编号无效或已下架，请从目录重新选择。
    </section>
    <section v-else class="panel brief" aria-label="演练任务详情">
      <header>
        <component
          class="illustration"
          :is="icon(chosen.id)"
          :size="112"
          :stroke-width="1.3"
          aria-hidden="true"
        />
        <div class="ac-row category">
          <span>{{ incidentLabel(chosen.id) }}</span><span>·</span>
          <span>{{ difficulties[chosen.difficulty] }}</span>
          <code>{{ chosen.id }}</code>
        </div>
        <h2>{{ chosen.title }}</h2>
      </header>
      <div class="brief-copy">
        <h3>顾客反馈</h3>
        <p>{{ chosen.symptom }}</p>
        <h3>演练任务</h3>
        <p v-if="task">{{ task }}</p>
        <p v-else-if="!error" role="status" class="muted">正在核对题面…</p>
        <p v-else class="muted">暂时无法核对任务，请重新预检。</p>
      </div>
      <section class="preflight" aria-label="演练前置检查">
        <div class="ac-row heading">
          <h2><ListChecks :size="18" />前置检查</h2>
          <span class="small muted"
            >目录 v{{ catalog.catalogRevision }} · 用例 v{{ catalog.suiteVersion }}</span
          >
        </div>
        <template v-if="entry && check && snapshot">
          <div class="condition" :class="entry.status">
            <CheckCircle2 v-if="entry.status === 'READY'" :size="18" /><CircleAlert v-else :size="18" />
            <div>
              <strong>{{ label(entry) }}</strong>
              <p>
                {{
                  entry.status === 'READY' && !entry.executionEnabled
                    ? '该任务暂未开放执行。'
                    : entry.message
                }}
              </p>
              <p v-if="entry.missingCapabilities.length">
                缺少能力 · {{ entry.missingCapabilities.map(capabilityLabel).join('、') }}
              </p>
              <p v-if="entry.unpassedCaseIds.length">
                未通过的前置用例 · {{ entry.unpassedCaseIds.join('、') }}
              </p>
            </div>
          </div>
          <dl>
            <dt>学员应用</dt>
            <dd>
              {{ snapshot.connection.baseUrl ?? '尚未绑定' }}
              <span v-if="snapshot.connection.baseUrl" class="muted">
                · 接入 v{{ check.integrationVersion }}
                <template v-if="snapshot.connection.manifest">
                  · 应用 {{ snapshot.connection.manifest.applicationVersion }}</template
                >
              </span>
            </dd>
            <dt>最近验收</dt>
            <dd v-if="check.latestRunId" class="ac-row">
              <CopyCode label="复制最近验收编号" :value="check.latestRunId" />
              <button
                class="link-btn"
                :disabled="disabled"
                @click="$emit('acceptance', check.latestRunId)"
              >
                <ClipboardCheck :size="14" />查看验收
              </button>
            </dd>
            <dd v-else>尚无记录</dd>
          </dl>
          <div v-if="writable" class="ac-row launch">
            <template v-if="entry.executionEnabled">
              <span class="muted small">确认后会向该应用提交测试预约。</span>
              <button class="btn primary" :disabled="!canStart" @click="$emit('start')">
                <Play :size="15" />开始演练
              </button>
            </template>
            <button
              v-else-if="entry.reason === 'PROJECT_ARCHIVED'"
              class="btn"
              :disabled="disabled"
              @click="$emit('refresh')"
            >
              刷新项目
            </button>
            <button v-else-if="action" class="btn" :disabled="disabled" @click="$emit('acceptance')">
              {{ action }}<ChevronRight :size="15" />
            </button>
          </div>
        </template>
        <p v-else-if="pending" role="status" class="muted">正在核对接入版本和验收依据…</p>
        <p v-else>请重新预检，确认条件后才能开始。</p>
      </section>
    </section>
  </div>
</template>
<style scoped>
.heading {
  justify-content: space-between;
}
.counts,
.choices button,
.symbol,
.topic-title,
.condition {
  display: flex;
}
.counts {
  gap: 16px;
  margin-block: 12px 17px;
  flex-wrap: wrap;
  color: var(--muted);
}
.counts span {
  display: flex;
  gap: 6px;
  align-items: center;
}
.counts span::before {
  content: '';
  width: 7px;
  height: 7px;
  background: var(--muted);
  border-radius: 50%;
}
.counts .READY::before {
  background: var(--success);
}
.counts .BLOCKED::before {
  background: var(--warning);
}
.choices {
  display: grid;
  gap: 10px;
}
.choices button {
  padding: 14px 11px;
  gap: 10px;
  align-items: center;
  text-align: left;
  border: 1px solid var(--line);
  border-radius: 12px;
  min-width: 0;
}
.choices button:hover:not(:disabled) {
  background: var(--hover);
}
.choices button[aria-pressed='true'] {
  border-color: var(--primary-text);
  background: color-mix(in srgb, var(--primary-soft) 55%, var(--surface));
}
.symbol {
  width: 36px;
  height: 36px;
  flex: none;
  align-items: center;
  justify-content: center;
  border-radius: 11px;
  background: var(--primary-soft);
  color: var(--primary-text);
}
.symbol.INTERMEDIATE {
  background: var(--success-soft);
  color: var(--success);
}
.symbol.ADVANCED {
  background: var(--warning-soft);
  color: var(--warning);
}
.topic-title {
  flex: 1;
  flex-direction: column;
  min-width: 0;
  gap: 2px;
  line-height: 1.5;
  color: var(--ink);
}
.topic-title strong {
  font-size: 15px;
}
.footnote {
  border-top: 1px solid var(--line);
  margin-top: 17px;
  padding-top: 14px;
}
.panel.brief {
  padding: 0;
  overflow: hidden;
}
header {
  padding: 22px 26px;
  position: relative;
  isolation: isolate;
  background: linear-gradient(
    110deg,
    var(--primary-soft),
    color-mix(in srgb, var(--primary-soft) 48%, var(--surface))
  );
  overflow: hidden;
}
header:after {
  position: absolute;
  inset: 0;
  content: '';
  z-index: -1;
  background: radial-gradient(var(--primary-text) 0.85px, transparent 1px) 0 0/12px 12px;
  mask-image: linear-gradient(to left, black, transparent 54%);
  opacity: 0.16;
}
.illustration {
  position: absolute;
  top: 50%;
  transform: translateY(-50%) rotate(-10deg);
  right: 34px;
  opacity: 0.12;
  z-index: -1;
  color: var(--primary-text);
}
.category {
  color: var(--primary-text);
  font-weight: 600;
  font-size: 13px;
}
.category code {
  font-size: 12px;
  font-weight: 400;
  margin-inline-start: 5px;
}
header h2 {
  font-size: clamp(20px, 1.6vw, 24px);
  margin-top: 6px;
}
.brief-copy,
.preflight {
  margin: 0 26px;
  padding: 20px 0;
}
.brief-copy {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 12px 20px;
  line-height: 1.8;
}
h3 {
  font-size: 14px;
}
.preflight {
  border-top: 1px solid var(--line);
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 13px;
}
.condition {
  border-radius: 10px;
  padding: 12px 14px;
  gap: 9px;
  font-size: 13px;
  align-items: flex-start;
  color: var(--warning);
  background: var(--warning-soft);
}
.condition svg {
  margin-top: 2px;
}
.condition strong {
  font-size: 14px;
}
.condition.READY {
  color: var(--success);
  background: var(--success-soft);
}
dl {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 5px 16px;
  align-items: center;
  font-size: 13px;
}
dt {
  color: var(--muted);
}
.launch {
  justify-content: flex-end;
}
.launch span {
  margin-right: auto;
}
@media (max-width: 1100px) {
  .brief-copy,
  .preflight {
    margin: 0 19px;
  }
}
@media (max-width: 960px) {
  .choices {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .choices button {
    flex-direction: column;
    gap: 6px;
    text-align: center;
    padding: 10px 4px;
  }
  .symbol,
  .footnote {
    display: none;
  }
  .counts {
    margin-block: 7px 12px;
  }
}
@media (max-width: 600px) {
  .brief-copy,
  .preflight {
    margin: 0 15px;
    padding-block: 15px;
  }
  .brief-copy {
    grid-template-columns: minmax(0, 1fr);
    gap: 4px;
  }
  .brief-copy p + h3 {
    margin-top: 7px;
  }
  .topic-title .small {
    display: none;
  }
  .topic-title strong {
    font-size: 13px;
  }
  .choices {
    gap: 6px;
  }
  .choices .ac-tag {
    padding-inline: 4px;
  }
  .choices button {
    border-radius: 9px;
  }
  header {
    padding: 17px;
  }
  .illustration {
    right: 15px;
    width: 70px;
  }
  .launch .btn {
    width: 100%;
  }
  dl {
    gap: 10px;
    align-items: start;
  }
}
</style>
