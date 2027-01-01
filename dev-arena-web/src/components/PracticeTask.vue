<script setup lang="ts">
import { computed, ref } from 'vue'
import { ArrowRight, BookOpen, CircleCheck, Code2, Lightbulb, RotateCcw } from '@lucide/vue'
import { ElDialog } from 'element-plus'
import type { Project } from '../api/projects'
import { closedTask, type ClientTask } from '../api/clientTasks'
import { getConnection } from '../api/integration'
import { getRun, getSuite, listRuns } from '../api/acceptance'
import { useResource } from '../composables/useResource'
import { caseIds, practiceStep, windowPassed, windowDays, exampleDate } from '../practice'
import { rebuildStarter } from '../content'
import CopyCode from './CopyCode.vue'

const props = defineProps<{
  project: Project
  letter?: ClientTask
  acceptance: boolean
  busy: boolean
  uncertain: boolean
  revision: number
}>()
defineEmits<{ visit: []; restart: [] }>()
const revealed = defineModel<number>('revealed', { required: true })
const steps = ref(false)
const hints = ref(false)
const paused = computed(() => props.acceptance && (props.busy || props.uncertain))
// 进度只看已保存的最新一轮，与正在浏览的历史和筛选条件无关。写入后重新读取。
const { data, problem, reload } = useResource(
  () => (paused.value ? undefined : props.revision),
  async (_, signal) => {
    const [connection, suite, [row]] = await Promise.all([
      getConnection(props.project, signal),
      getSuite(props.project.id, signal),
      listRuns(props.project, { offset: 0, limit: 1 }, signal),
    ])
    const latest = row && (await getRun(props.project, row.runId, signal, row))
    return { connection, suite, latest, step: practiceStep(connection, suite, latest) } as const
  },
)
const progress = computed(() => data.value?.connection.manifest?.bookingWindow)
const step = computed(() => data.value?.step)
const rule = computed(() => data.value?.suite.bookingWindowRule)
const days = computed(() => rule.value?.maxDaysAhead ?? 7)
const next = {
  bind: '向王经理确认预约时间范围后，到「接入验收」绑定学员应用。',
  check: '点「检查连接」，读取当前应用的 Java 自测结果。',
  missing: '应用未提供自测。请重建新版实战模板，再点「检查连接」。',
  target: '请同步 BookingRules.java 的上限与预约判断，重建应用后重新检查连接。',
  run: '点「开始验收」复现问题，核对第一份报告。',
  retest: '上轮报告与当前接入或用例不一致。请重新验收。',
  cleanup: '先核对最近一轮的清理回执，确认测试预约已清理后再重建或复测。',
  blocked: '打开最近一轮报告，按阻塞原因检查应用和测试条件。',
  repair: '查看未通过的自测，修改 BookingWindow.java，重建后检查连接并复测。',
  business: 'Java 自测已通过。请核对报告中的失败用例，检查查询和创建流程。',
  done: '两组检查均已通过，测试预约已清理。可以对比首轮报告或继续故障演练。',
}
const clues = computed(() => [
  [
    '先问清规则',
    rule.value?.ruleChangeId
      ? '先核对已批准的预约上限。今天仍算第 0 天，过去的时段不允许预约。'
      : '问王经理「已经过去的时段能订吗？」「最远能约到哪天？」想想正好是现在和刚超过上限时，该分别返回什么。',
  ],
  [
    '画出时间边界',
    `假设现在是 12 月 29 日 10:30。今天 10:29 和 10:30 结果不同。${exampleDate(days.value)} 21:00 还可以订，${exampleDate(days.value + 1)}一早就不行了。`,
  ],
  [
    '选择合适的 Java 方法',
    `下限用 LocalDateTime.isBefore 比较完整时间。上限按门店自然日，用 toLocalDate()、plusDays(BookingRules.MAX_DAYS_AHEAD) 和 isAfter 比较日期。当前上限为 ${days.value} 天。用传入的 now，两个边界都允许相等。`,
  ],
])
const windows = '.\\mvnw.cmd "-Dtest=*Test,BookingWindowExercise" verify'
const unix = "sh ./mvnw '-Dtest=*Test,BookingWindowExercise' verify"
function reveal() {
  if (!revealed.value) revealed.value = 1
  hints.value = true
}
</script>

<template>
  <section class="panel task" aria-label="预约窗口练习" :class="{ done: step === 'done' }">
    <div class="goal">
      <div class="headline">
        <component :is="step === 'done' ? CircleCheck : Code2" :size="18" />
        <h2>修复预约窗口</h2>
        <strong v-if="step === 'done'">练习完成</strong>
        <span v-if="data" class="criteria">
          Java 自测 <b>{{ progress ? windowPassed(progress) : '—' }} / {{ caseIds.length }}</b> ·
          最近验收
          <b>{{
            data.latest
              ? data.latest.passed + ' / ' + data.latest.total
              : '— / ' + data.suite.cases.length
          }}</b>
        </span>
      </div>
      <p role="status">
        <template v-if="paused">{{
          uncertain ? '请在接入验收中核对本轮结果，暂不更新练习进度。' : '操作进行中，完成后将更新进度。'
        }}</template>
        <template v-else-if="problem"
          >无法读取练习进度。<button class="link-btn" @click="reload">重试</button></template
        >
        <template v-else-if="step === 'target' && progress">
          本项目验收 {{ days }} 天，应用自测 {{ windowDays(progress) }} 天。{{ next.target }}
        </template>
        <template v-else-if="step === 'repair' && data?.latest?.status === 'PASSED'"
          >平台验收已通过。查看未通过的自测，补齐时间边界后重建并复测。</template
        >
        <template v-else-if="step === 'done' && letter && !closedTask(letter)">
          两组检查均已通过，测试预约已清理。{{
            letter.stage === 'READY'
              ? '打开王经理来信，核对这轮验收后交付。'
              : letter.stage === 'REVIEWING'
                ? '王经理正在试订，请稍后查看交付回执。'
                : letter.lastDelivery
                  ? '打开王经理来信，核对上次交付反馈和复测要求。'
                  : '王经理提出了新的需求，点「查看任务」继续。'
          }}
        </template>
        <template v-else-if="step">{{ next[step] }}</template>
        <template v-else>正在读取练习进度…</template>
      </p>
    </div>
    <div class="tools">
      <button class="link-btn" @click="steps = true"><BookOpen :size="15" />练习步骤</button>
      <button class="link-btn" @click="reveal"><Lightbulb :size="15" />分级提示</button>
      <button class="link-btn restart" :disabled="busy || uncertain" @click="$emit('restart')">
        <RotateCcw :size="14" />重新练习
      </button>
      <button v-if="!acceptance" class="btn" :disabled="busy" @click="$emit('visit')">
        前往验收<ArrowRight :size="15" />
      </button>
    </div>
  </section>

  <ElDialog
    v-model="steps"
    title="练习步骤 · 修复预约窗口"
    class="arena-dialog"
    width="630px"
    align-center
  >
    <div class="instructions">
      <p class="target">
        同一接入版本的 Java 自测和平台验收全部通过、测试预约已清理，就完成了本题。自测不计入项目评分。
      </p>
      <h3>1　复现问题</h3>
      <p>
        访谈王经理，确认哪些时段可以预约。到「接入验收」绑定预填地址，点「检查连接」和「开始验收」，查看未通过的检查。
      </p>
      <h3>2　修改代码并在本机自测</h3>
      <p v-if="rule">
        当前项目上限为 {{ days }} 天。把 <code>BookingRules.MAX_DAYS_AHEAD</code> 设为
        {{ days }}，并在预约判断中使用它。各项目共用同一份本机代码。
      </p>
      <p>
        在 IDEA 打开 <code>dev-arena-starters/study-room-starter</code>，修改
        <code>BookingWindow.allows</code>。运行 BookingWindowExercise，或在模板目录执行以下命令。
      </p>
      <p>Windows PowerShell</p>
      <CopyCode :value="windows" label="复制 Windows 自测命令" />
      <p>macOS / Linux</p>
      <CopyCode :value="unix" label="复制终端自测命令" />
      <h3>3　重建学员应用</h3>
      <p>先确认测试预约已清理。在仓库根目录执行以下命令，临时预约会清空，项目与验收历史保留。</p>
      <CopyCode :value="rebuildStarter" label="复制应用重建命令" />
      <h3>4　复测与对比</h3>
      <p>
        回到原项目，点「检查连接」读取新自测，再点「开始验收」。把首轮设为基准，对比两轮结果。工作台读取运行中的应用，无法看到本机尚未重建的修改。
      </p>
    </div>
  </ElDialog>
  <ElDialog v-model="hints" title="分级提示 · 预约窗口" class="arena-dialog" width="520px" align-center>
    <div class="instructions" aria-live="polite">
      <div v-for="([title, text], i) in clues.slice(0, revealed)" :key="title" class="hint">
        <h3>提示 {{ i + 1 }} · {{ title }}</h3>
        <p>{{ text }}</p>
      </div>
    </div>
    <template #footer>
      <div class="hint-actions">
        <span>{{ revealed }} / {{ clues.length }}</span>
        <button class="btn" @click="hints = false">返回练习</button>
        <button v-if="revealed < clues.length" class="btn primary" @click="revealed++">
          下一条提示
        </button>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped>
.task,
.headline,
.tools,
.hint-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
}
.task {
  gap: 8px 18px;
  margin-bottom: 16px;
  padding: 13px 18px;
  background: linear-gradient(
    105deg,
    color-mix(in srgb, var(--primary-soft) 55%, var(--surface)),
    var(--surface) 72%
  );
  border-color: color-mix(in srgb, var(--accent) 28%, var(--line));
}
.task.done {
  background: var(--success-soft);
  border-color: color-mix(in srgb, var(--success) 22%, var(--line));
}
.goal {
  flex: 1 1 395px;
  min-width: 0;
}
.headline {
  gap: 3px 8px;
  color: var(--primary-text);
}
.done .headline {
  color: var(--success);
}
h2 {
  font-size: 16px;
  color: var(--ink);
}
.headline strong,
.criteria,
.task p {
  font-size: 13px;
}
.criteria {
  color: var(--text);
  font-variant-numeric: tabular-nums;
  margin-left: 4px;
}
.criteria b {
  color: var(--ink);
}
.task p {
  line-height: 1.6;
  margin-top: 4px;
  color: var(--text);
  overflow-wrap: anywhere;
}
.tools {
  gap: 6px 15px;
}
.tools button {
  font-size: 13px;
  min-height: 32px;
}
.restart {
  color: var(--muted);
}
.instructions {
  max-height: 65dvh;
  overflow: auto;
  line-height: 1.75;
  color: var(--text);
  overflow-wrap: anywhere;
}
.instructions h3 {
  font-size: 15px;
  color: var(--ink);
  margin: 14px 0 4px;
}
.instructions code {
  font-size: 13px;
}
.instructions .copyable,
.target {
  padding: 8px 12px;
  background: var(--canvas);
  border-radius: 9px;
  margin: 5px 0;
}
.instructions .copyable {
  justify-content: space-between;
}
.target {
  background: var(--primary-soft);
  color: var(--primary-text);
}
.hint:first-child h3 {
  margin-top: 0;
}
.hint-actions {
  gap: 8px;
  justify-content: flex-end;
}
.hint-actions span {
  margin-right: auto;
  color: var(--muted);
}
@media (max-width: 720px) {
  .task {
    padding: 12px 14px;
    gap: 6px;
    margin-bottom: 12px;
  }
  .tools {
    gap: 3px 11px;
  }
  .tools .btn {
    min-height: 30px;
    padding: 4px 8px;
  }
}
@media (max-width: 470px) {
  .criteria {
    flex-basis: 100%;
    margin: 0;
  }
  .tools {
    width: 100%;
    justify-content: space-between;
  }
  .tools button {
    font-size: 12px;
  }
}
</style>
