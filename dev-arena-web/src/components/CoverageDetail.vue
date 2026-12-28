<script setup lang="ts">
import { computed, defineAsyncComponent, ref } from 'vue'
import { ArrowUpRight, CheckCircle2, CircleAlert, CircleX, Link2, PencilLine } from '@lucide/vue'
import { coverageRequirement } from '../api/coverage'
import { checkLabels, duration, slotText, type Suite } from '../acceptance'
import { useResource } from '../composables/useResource'
import { coverageLabels, reasons, type CoverageEntry } from '../coverage'
import { kindLabels, requirementCode } from '../requirements'
const CaseMappingDialog = defineAsyncComponent(() => import('./CaseMappingDialog.vue'))

const props = defineProps<{
  entry: CoverageEntry
  projectId: number
  historical: boolean
  writable: boolean
  suite?: Suite
}>()
const emit = defineEmits<{
  requirement: []
  busy: [value: boolean]
  saved: [id: number]
  reload: []
  refresh: []
}>()
const editing = ref(false)
const {
  data: description,
  problem,
  reload,
} = useResource(
  () => ({ entry: props.entry, historical: props.historical }),
  (key, signal) => coverageRequirement(props.projectId, key.entry, key.historical, signal),
)
const cases = computed(() =>
  props.entry.caseIds.map((id) => {
    const check = props.entry.checks.find((c) => c.id === id)
    const definition =
      check ?? (props.historical ? undefined : props.suite?.cases.find((c) => c.id === id))
    return { id, check, definition }
  }),
)
function close(reload = false) {
  editing.value = false
  if (reload) emit('reload')
}
function saved() {
  editing.value = false
  emit('saved', props.entry.requirementId)
}
</script>
<template>
  <article aria-label="需求覆盖详情" class="evidence">
    <header>
      <div class="ac-row meta">
        <strong>{{ requirementCode(entry.requirementId) }}</strong>
        <span>{{ kindLabels[entry.kind] }}</span>
        <span>{{ historical ? '当时版本' : '需求版本' }} v{{ entry.requirementVersion }}</span>
        <button class="link-btn" @click="emit('requirement')">
          {{ historical ? '查看当前需求' : '需求详情' }}<ArrowUpRight :size="14" />
        </button>
      </div>
      <h2>{{ entry.title }}</h2>
      <p v-if="problem" class="ac-alert" role="alert">
        {{ problem.message }}
        <button
          class="link-btn"
          v-if="!historical && problem.code === 'REQUIREMENT_VERSION_CONFLICT'"
          @click="emit('reload')"
        >
          重新核对需求
        </button>
        <button v-else class="link-btn" @click="reload">重新读取正文</button>
      </p>
      <p v-else-if="description" class="description">{{ description }}</p>
      <p v-else role="status" class="muted">正在读取对应版本的需求…</p>
    </header>
    <div class="conclusion" :class="entry.status">
      <span class="ac-tag" :class="entry.status">{{ coverageLabels[entry.status] }}</span>
      <p>{{ reasons[entry.reason] }}</p>
    </div>
    <section aria-label="关联用例">
      <div class="ac-row mapping">
        <h3>
          <Link2 :size="17" />关联用例 <span>{{ cases.length }}</span>
        </h3>
        <span class="small muted" v-if="entry.mappingVersion">关联 v{{ entry.mappingVersion }}</span>
        <button
          v-if="writable"
          class="btn"
          :class="{ primary: !cases.length }"
          :disabled="!suite || !description"
          @click="editing = true"
        >
          <PencilLine :size="14" />{{ cases.length ? '编辑关联' : '关联用例' }}
        </button>
      </div>
      <div v-if="!cases.length" class="note">
        <p v-if="historical">这轮验收开始时没有为该需求关联用例。后续的选择不会改写此快照。</p>
        <p v-else-if="entry.kind === 'PREFERENCE'">
          可协商偏好也计入已确认需求。请核对用例是否验证了约定的具体条件。例如，能取消预约不能证明恰好提前
          30 分钟也能取消。
        </p>
        <p v-else>
          只有保存的关联才计入覆盖率。一条需求可以关联多项用例，没有合适的用例时可以暂留空白。
        </p>
      </div>
      <ol v-else>
        <li v-for="item in cases" :key="item.id" class="case">
          <div class="ac-row">
            <CheckCircle2 v-if="item.check?.status === 'PASSED'" class="ok" :size="17" />
            <CircleX v-else-if="item.check?.status === 'FAILED'" class="failed" :size="17" />
            <CircleAlert v-else-if="item.check" :size="17" class="warning-text" />
            <h4>{{ item.definition?.title || item.id }}</h4>
            <span v-if="item.check" class="ac-tag" :class="item.check.status">{{
              checkLabels[item.check.status]
            }}</span>
            <span v-else class="ac-tag">{{ entry.status === 'NOT_RUN' ? '待验收' : '结果缺失' }}</span>
          </div>
          <dl v-if="item.definition">
            <dt>预期</dt>
            <dd>{{ item.definition.expected }}</dd>
            <template v-if="item.check">
              <dt>实际</dt>
              <dd>
                {{ item.check.actual }}
                <code v-if="!item.check.actual.includes(item.check.code)">{{ item.check.code }}</code>
              </dd>
            </template>
          </dl>
          <div class="foot ac-row">
            <code>{{ item.id }}</code>
            <span v-if="item.check"
              >{{ slotText(item.check.slot) }} · {{ duration(item.check.durationMs) }}</span
            >
          </div>
        </li>
      </ol>
    </section>

    <CaseMappingDialog
      v-if="editing && description && suite && writable"
      :project-id="projectId"
      :entry="entry"
      :description="description"
      :suite="suite"
      @busy="emit('busy', $event)"
      @close="close"
      @refresh="emit('refresh')"
      @saved="saved"
    />
  </article>
</template>
<style scoped>
.evidence {
  display: grid;
  gap: 16px;
  grid-template-columns: minmax(0, 1fr);
}
.meta,
.foot {
  font-size: 12px;
  color: var(--muted);
}
.meta strong {
  font-size: 13px;
  color: var(--primary-text);
}
.meta button,
.mapping button {
  margin-left: auto;
  font-size: 13px;
}
header h2 {
  font-size: 19px;
  margin: 5px 0 8px;
}
.description {
  line-height: 1.8;
  white-space: pre-wrap;
}
.conclusion {
  display: flex;
  gap: 10px;
  background: var(--canvas);
  padding: 11px 13px;
  border-radius: 10px;
  font-size: 13px;
  align-items: baseline;
}
.conclusion.PASSED {
  background: var(--success-soft);
  color: var(--success);
}
.conclusion.BLOCKED {
  background: var(--warning-soft);
  color: var(--warning);
}
.conclusion.FAILED {
  background: var(--fail-soft);
  color: var(--fail-text);
}
.conclusion.NOT_RUN {
  background: var(--primary-soft);
  color: var(--primary-text);
}
.conclusion .ac-tag {
  padding: 0;
  color: inherit;
  background: none;
}
.conclusion p {
  border-left: 1px solid color-mix(in srgb, currentColor 25%, transparent);
  padding-left: 10px;
}
.mapping {
  min-height: 33px;
}
.mapping button {
  padding-inline: 12px;
  min-height: 33px;
}
h3 {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
}
h3 svg {
  color: var(--primary-text);
}
h3 span {
  font-size: 13px;
  color: var(--muted);
}
.note {
  border: 1px dashed var(--border);
  border-radius: 10px;
  margin-top: 10px;
  color: var(--muted);
  font-size: 13px;
  padding: 16px 14px;
}
ol {
  list-style: none;
  padding: 0;
}
.case {
  padding: 14px 0;
  border-bottom: 1px solid var(--line);
}
.case:last-child {
  border-bottom: 0;
  padding-bottom: 2px;
}
.case h4 {
  color: var(--ink);
  font-size: 14px;
  margin: 0;
}
.ok {
  color: var(--success);
}
.failed {
  color: var(--fail-text);
}
.case .ac-tag {
  margin-left: auto;
}
dl {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 4px 12px;
  margin: 8px 0;
  font-size: 13px;
}
dt {
  color: var(--muted);
}
code {
  font-size: 12px;
  font-family: ui-monospace, Consolas, monospace;
}
dd code {
  display: inline-block;
  padding: 0 6px;
  background: var(--hover);
  border-radius: 5px;
  margin-left: 4px;
  max-width: 100%;
}
.foot {
  justify-content: space-between;
}
@media (max-width: 530px) {
  .evidence {
    gap: 12px;
  }
  header h2 {
    font-size: 17px;
  }
  .description {
    font-size: 13px;
  }
  .meta {
    column-gap: 5px;
  }
  .mapping button {
    font-size: 12px;
    padding-inline: 8px;
  }
  .foot.ac-row {
    gap: 3px;
  }
}
</style>
