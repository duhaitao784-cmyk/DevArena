<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref, shallowRef, watch } from 'vue'
import { ElDialog } from 'element-plus'
import { apiError, type ApiError } from '../api/http'
import { getRequirement, reviewRequirement } from '../api/requirements'
import { useResource } from '../composables/useResource'
import { projectUnavailable } from '../projects'
import { selectOptions } from '../selectOptions'
import ArenaSelect from './ArenaSelect.vue'
import {
  actions,
  kindLabels,
  needsReason,
  requirementCode,
  statusLabels,
  type Requirement,
  type RequirementAction,
} from '../requirements'

const props = defineProps<{ item: Requirement; action: RequirementAction }>()
const emit = defineEmits<{ saved: [row: Requirement]; close: []; reload: []; refresh: [] }>()
// 打开窗口时固定审核依据，发生冲突也不替换提交版本。
const original = props.item
const editing = props.action === 'edit'
const kinds = selectOptions(kindLabels)
const required = needsReason(props.action)
const captions = {
  edit: '保存修改',
  confirm: '确认通过',
  reject: '确定驳回',
  reopen: '转为草稿',
}
const tips = {
  edit: '仅修改草稿内容，甲方原话会保留。',
  confirm: '确认后将写入已确认需求清单，可用于后续验收。',
  reject: '驳回后保留需求与原话，可在「已驳回」中重新打开。',
  reopen:
    original.status === 'CONFIRMED'
      ? '转为草稿后将移出已确认清单。再次确认后，需要为新版本重新关联验收用例。'
      : '重新打开后将转为草稿，需要再次审核。',
}
const open = ref(true)
const firstInput = ref<HTMLInputElement | HTMLTextAreaElement>()
const fields = reactive({
  title: original.title,
  description: original.description,
  kind: original.kind,
})
const reason = ref('')
const pending = ref(false)
const problem = shallowRef<ApiError>()
const warning = ref<HTMLElement>()
watch(problem, () => warning.value?.scrollIntoView({ block: 'nearest' }), { flush: 'post' })
const needsCheck = computed(() => !!problem.value && problem.value.status !== 400)
const staleProject = computed(() => projectUnavailable(problem.value?.code))
const changed = computed(
  () =>
    fields.title.trim() !== original.title ||
    fields.description.trim() !== original.description ||
    fields.kind !== original.kind,
)
const valid = computed(
  () =>
    !pending.value &&
    !needsCheck.value &&
    (!required || !!reason.value.trim()) &&
    reason.value.length <= 500 &&
    (!editing ||
      (changed.value &&
        !!fields.title.trim() &&
        fields.title.length <= 200 &&
        !!fields.description.trim() &&
        fields.description.length <= 1000)),
)
const compare = ref(false)
const {
  data: latest,
  problem: latestError,
  pending: checking,
  reload,
} = useResource(
  () => (compare.value ? original.id : undefined),
  (id, signal) => getRequirement(original.projectId, id, signal),
)
let active = true
onBeforeUnmount(() => {
  active = false
})
async function submit() {
  if (!valid.value) return
  problem.value = undefined
  pending.value = true
  try {
    const updated = await reviewRequirement(
      original,
      props.action,
      reason.value,
      editing ? fields : undefined,
    )
    if (active) emit('saved', updated)
  } catch (error) {
    if (active) problem.value = apiError(error)
  } finally {
    pending.value = false
  }
}
function closed() {
  if (staleProject.value) emit('refresh')
  else if (needsCheck.value) emit('reload')
  else emit('close')
}
</script>
<template>
  <ElDialog
    v-model="open"
    :title="actions[action]"
    width="536px"
    class="arena-dialog"
    align-center
    :close-on-click-modal="false"
    :close-on-press-escape="!pending"
    :show-close="!pending"
    @opened="firstInput?.focus()"
    @closed="closed"
  >
    <form id="review-requirement" @submit.prevent="submit">
      <p class="muted">
        {{ requirementCode(original.id) }} · v{{ original.version }}　{{ tips[action] }}
      </p>
      <template v-if="editing">
        <div class="row">
          <label for="req-title">需求标题</label><span>{{ fields.title.length }} / 200</span>
        </div>
        <input
          id="req-title"
          ref="firstInput"
          v-model="fields.title"
          required
          autocomplete="off"
          maxlength="200"
          :readonly="pending || needsCheck"
        />
        <div class="row"><label for="req-kind">需求类型</label></div>
        <ArenaSelect
          id="req-kind"
          v-model="fields.kind"
          :options="kinds"
          :disabled="pending || needsCheck"
        />
        <div class="row">
          <label for="req-description">需求描述</label
          ><span>{{ fields.description.length }} / 1000</span>
        </div>
        <textarea
          id="req-description"
          v-model="fields.description"
          rows="4"
          required
          maxlength="1000"
          :readonly="pending || needsCheck"
        ></textarea>
      </template>
      <div v-else class="copy">
        <strong>{{ original.title }} · {{ kindLabels[original.kind] }}</strong>
        <p>{{ original.description }}</p>
        <p v-if="original.sourceQuote" class="muted">甲方原话「{{ original.sourceQuote }}」</p>
      </div>
      <div class="row">
        <label for="req-reason">操作原因（{{ required ? '必填' : '选填' }}）</label
        ><span>{{ reason.length }} / 500</span>
      </div>
      <textarea
        id="req-reason"
        v-model="reason"
        rows="2"
        :required="required"
        :readonly="pending || needsCheck"
        maxlength="500"
        :placeholder="required ? '写明原因，方便后续复盘' : '记录本次判断依据'"
      ></textarea>
      <div v-if="problem" ref="warning" class="warning" role="alert">
        <p>{{ problem.message }}（{{ problem.code }}）</p>
        <p v-if="needsCheck">已暂停提交。请先复制需要保留的内容，再关闭并刷新。</p>
      </div>
      <div v-if="needsCheck && !staleProject" class="compare">
        <button v-if="!compare" type="button" class="link-btn" @click="compare = true">
          查看最新版本
        </button>
        <p v-else-if="checking" role="status">正在读取最新版本…</p>
        <p v-else-if="latestError" role="alert">
          {{ latestError.message }}
          <button type="button" class="link-btn" @click="reload">重新读取</button>
        </p>
        <div v-else-if="latest" class="copy" role="status">
          <strong
            >最新版本 v{{ latest.version }} · {{ statusLabels[latest.status] }} ·
            {{ kindLabels[latest.kind] }}</strong
          >
          <p>{{ latest.title }}</p>
          <p>{{ latest.description }}</p>
        </div>
      </div>
    </form>
    <template #footer>
      <div class="buttons">
        <button class="btn" :disabled="pending" @click="open = false">
          {{ needsCheck ? '关闭并刷新' : '取消' }}
        </button>
        <button
          v-if="!needsCheck"
          class="btn primary"
          form="review-requirement"
          type="submit"
          :disabled="!valid"
        >
          {{ pending ? '正在保存…' : captions[action] }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>
<style scoped>
form {
  --select-height: 43px;
  color: var(--text);
  font-size: 14px;
  line-height: 1.65;
  overflow-wrap: anywhere;
  max-height: calc(100dvh - 205px);
  overflow: auto;
  scrollbar-width: thin;
  padding: 3px 4px;
  margin: -3px -4px;
}
.row,
.buttons {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: space-between;
}
.row {
  margin: 12px 0 6px;
}
label,
strong {
  font-weight: 600;
  color: var(--ink);
}
span,
.muted {
  color: var(--muted);
  font-size: 13px;
}
input,
textarea {
  background: var(--surface);
  border: 1px solid var(--border);
  border-radius: 9px;
  padding: 9px 11px;
  display: block;
  color: var(--ink);
  width: 100%;
}
textarea {
  resize: vertical;
  min-height: 65px;
}
input:focus,
textarea:focus {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
.copy,
.warning {
  margin-top: 12px;
  padding: 13px;
  background: var(--canvas);
  border-radius: 10px;
  white-space: pre-wrap;
}
.copy p {
  margin-top: 6px;
}
.warning {
  color: var(--warning);
  background: var(--warning-soft);
}
.compare {
  margin-top: 12px;
}
.buttons {
  justify-content: flex-end;
}
</style>
