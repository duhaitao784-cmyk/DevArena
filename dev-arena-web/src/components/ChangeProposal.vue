<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElDialog, ElMessage } from 'element-plus'
import { FilePenLine, LoaderCircle } from '@lucide/vue'
import { apiError, type ApiError } from '../api/http'
import { listChanges, submitChange } from '../api/changes'
import {
  differences,
  matchesProposal,
  proposalBody,
  requestCode,
  requestStates,
  type ChangeTarget,
  type Proposal,
} from '../changes'
import { kindLabels, requirementCode, type Requirement } from '../requirements'
import { projectUnavailable } from '../projects'
import { useResource } from '../composables/useResource'
import { selectOptions } from '../selectOptions'
import ArenaSelect from './ArenaSelect.vue'
import ChangeEvidence from './ChangeEvidence.vue'
import ChangeDiff from './ChangeDiff.vue'

const kinds = selectOptions(kindLabels)

const props = defineProps<{ item: Requirement }>()
const emit = defineEmits<{ close: []; reload: []; refresh: []; changes: [target: ChangeTarget] }>()
const original = props.item
const open = ref(true)
const form = reactive<Proposal>({
  content: { title: original.title, description: original.description, kind: original.kind },
  reason: '',
  impact: '',
})
const cite = ref(false)
const pending = ref(false)
const warning = ref<HTMLElement>()
const problem = shallowRef<ApiError>()
const needsCheck = computed(() => !!problem.value && problem.value.status !== 400)
const locked = computed(() => pending.value || needsCheck.value)
const changed = computed(() =>
  differences(original, {
    ...form.content,
    title: form.content.title.trim(),
    description: form.content.description.trim(),
  }),
)
const valid = computed(() => {
  if (locked.value || (cite.value && !form.evidence)) return false
  try {
    proposalBody(original, form)
    return true
  } catch {
    return false
  }
})
const checking = ref(false)
const {
  data: recent,
  problem: readError,
  pending: reading,
  reload: retry,
} = useResource(
  () =>
    checking.value
      ? { projectId: original.projectId, requirementId: original.id, limit: 1, offset: 0 }
      : undefined,
  listChanges,
)
const latest = computed(() => recent.value?.[0])
const matchesLatest = computed(
  () => latest.value && matchesProposal(original, proposalBody(original, form), latest.value),
)
watch([problem, recent], () => warning.value?.scrollIntoView({ block: 'nearest' }), { flush: 'post' })
watch(cite, (on) => {
  if (!on) form.evidence = undefined
})
let active = true
onBeforeUnmount(() => {
  active = false
})
function closed() {
  if (projectUnavailable(problem.value?.code)) emit('refresh')
  else if (needsCheck.value) emit('reload')
  else emit('close')
}
async function submit() {
  if (!valid.value) return
  pending.value = true
  problem.value = undefined
  try {
    const application = await submitChange(original, form)
    if (!active) return
    ElMessage.success('已提交 ' + requestCode(application.id) + '，审批前仍使用 v' + original.version)
    emit('changes', { requirementId: original.id, requestId: application.id })
  } catch (error) {
    if (active) problem.value = apiError(error)
  } finally {
    pending.value = false
  }
}
</script>
<template>
  <ElDialog
    v-model="open"
    title="申请变更"
    class="arena-dialog"
    width="740px"
    align-center
    :close-on-click-modal="false"
    :close-on-press-escape="!pending"
    :show-close="!pending"
    @closed="closed"
  >
    <form id="change-proposal" @submit.prevent="submit">
      <p class="base">
        <FilePenLine :size="17" /><span
          >{{ requirementCode(original.id) }} · 基于 v{{
            original.version
          }}
          提出新方案。批准前，当前版本继续生效。</span
        >
      </p>
      <div class="fields">
        <div>
          <div class="row">
            <label for="proposal-title">拟议标题</label
            ><span>{{ form.content.title.length }} / 200</span>
          </div>
          <input
            id="proposal-title"
            v-model="form.content.title"
            :readonly="locked"
            maxlength="200"
            required
            autocomplete="off"
          />
        </div>
        <div>
          <div class="row"><label for="proposal-kind">拟议类型</label></div>
          <ArenaSelect
            id="proposal-kind"
            v-model="form.content.kind"
            :options="kinds"
            :disabled="locked"
            align="end"
          />
        </div>
      </div>
      <div class="row">
        <label for="proposal-description">拟议描述</label
        ><span>{{ form.content.description.length }} / 1000</span>
      </div>
      <textarea
        id="proposal-description"
        v-model="form.content.description"
        :readonly="locked"
        required
        maxlength="1000"
        rows="3"
      ></textarea>
      <p v-if="!changed.length" class="hint">请至少修改标题、描述或类型中的一项。</p>
      <div class="row">
        <label for="proposal-reason">变更原因（必填）</label><span>{{ form.reason.length }} / 500</span>
      </div>
      <textarea
        id="proposal-reason"
        v-model="form.reason"
        :readonly="locked"
        required
        maxlength="500"
        rows="2"
        placeholder="为什么需要调整现有规则？"
      ></textarea>
      <div class="row">
        <label for="proposal-impact">影响分析（必填）</label><span>{{ form.impact.length }} / 1000</span>
      </div>
      <textarea
        id="proposal-impact"
        v-model="form.impact"
        :readonly="locked"
        required
        maxlength="1000"
        rows="2"
        placeholder="需要同步修改哪些流程、接口和验收用例？"
      ></textarea>
      <label class="cite"
        ><input v-model="cite" type="checkbox" :disabled="locked" />引用甲方回答（选填）</label
      >
      <ChangeEvidence
        v-if="cite"
        v-model="form.evidence"
        :project-id="original.projectId"
        :disabled="locked"
      />
      <details v-if="changed.length">
        <summary>预览 {{ changed.length }} 处变更</summary>
        <ChangeDiff :rows="changed" :from="'生效版本 · v' + original.version" to="拟议方案" />
      </details>
      <div v-if="problem" ref="warning" class="warning" role="alert">
        <p>{{ problem.message }}（{{ problem.code }}）</p>
        <template v-if="needsCheck && !projectUnavailable(problem.code)">
          <p>已暂停提交，请先核对最新申请。关闭前请复制需要保留的内容。</p>
          <button v-if="!checking" class="link-btn" type="button" @click="checking = true">
            回查最新申请
          </button>
          <p v-else-if="reading" role="status">正在查询…</p>
          <p v-else-if="readError">
            {{ readError.message }}
            <button type="button" class="link-btn" @click="retry">重新查询</button>
          </p>
          <div v-else-if="latest" role="status">
            <strong
              >{{ requestCode(latest.id) }} · 基于 v{{ latest.baseVersion }} ·
              {{ requestStates[latest.status] }}</strong
            >
            <p>{{ latest.proposed.title }} · {{ kindLabels[latest.proposed.kind] }}</p>
            <p>{{ latest.proposed.description }}</p>
            <p>
              {{
                matchesLatest
                  ? '与本次提交的内容一致，请核对申请详情。'
                  : '与本次提交的内容不一致，服务器可能仍在处理。'
              }}
            </p>
          </div>
          <p v-else>尚未查到申请，服务器可能仍在处理。</p>
          <div v-if="checking && !reading && !readError" class="check-actions">
            <button
              v-if="latest"
              class="link-btn"
              type="button"
              @click="$emit('changes', { requirementId: original.id, requestId: latest.id })"
            >
              查看申请详情
            </button>
            <button type="button" class="link-btn" @click="retry">再次回查</button>
          </div>
        </template>
      </div>
    </form>
    <template #footer>
      <div class="actions">
        <button class="btn" :disabled="pending" @click="open = false">
          {{ needsCheck ? '关闭并刷新' : '取消' }}
        </button>
        <button
          v-if="!needsCheck"
          class="btn primary"
          :disabled="!valid"
          form="change-proposal"
          type="submit"
        >
          <LoaderCircle v-if="pending" class="spin" :size="16" />{{ pending ? '提交中…' : '提交申请' }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>
<style scoped>
form {
  color: var(--text);
  line-height: 1.65;
  overflow-wrap: anywhere;
  max-height: calc(100dvh - 200px);
  overflow: auto;
  scrollbar-width: thin;
  margin: -4px;
  padding: 4px;
}
.base,
.cite,
.row,
.actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
.base,
.warning {
  background: var(--primary-soft);
  color: var(--primary-text);
  border-radius: 10px;
  padding: 10px 12px;
  font-size: 13px;
}
.fields {
  --select-height: 43px;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 160px;
  gap: 14px;
}
.row {
  margin: 12px 0 6px;
  justify-content: space-between;
  flex-wrap: wrap;
}
label {
  color: var(--ink);
  font-weight: 600;
}
.row span,
.hint {
  font-size: 12px;
  color: var(--muted);
}
.hint {
  margin-top: 4px;
}
input:not([type='checkbox']),
textarea {
  width: 100%;
  display: block;
  color: var(--ink);
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 9px;
  resize: vertical;
  padding: 9px 11px;
}
input:focus,
textarea:focus {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
.cite {
  margin: 13px 0;
  cursor: pointer;
  width: fit-content;
}
input[type='checkbox'] {
  width: 16px;
  height: 16px;
  accent-color: var(--primary);
  margin: 0;
}
summary {
  margin: 10px 0;
  cursor: pointer;
  font-size: 13px;
  color: var(--primary-text);
  font-weight: 550;
}
.warning {
  color: var(--warning);
  background: var(--warning-soft);
  margin-top: 12px;
}
.warning p {
  white-space: pre-wrap;
  margin-bottom: 4px;
}
.warning button {
  min-height: 34px;
}
.check-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0 16px;
}
.actions {
  justify-content: flex-end;
  flex-wrap: wrap;
}
@media (max-width: 600px) {
  .fields {
    grid-template-columns: minmax(0, 1fr);
    gap: 0;
  }
}
</style>
