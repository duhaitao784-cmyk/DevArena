<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { ElDialog } from 'element-plus'
import { apiError, type ApiError } from '../api/http'
import { decideChange, getChange } from '../api/changes'
import { requestCode, requestStates, type Decision, type ChangeRequest } from '../changes'
import { useResource } from '../composables/useResource'
import { projectUnavailable } from '../projects'
import { requirementCode } from '../requirements'
import BookingWindowDelta from './BookingWindowDelta.vue'
const props = defineProps<{ item: ChangeRequest; decision: Decision }>()
const emit = defineEmits<{ close: []; saved: [row: ChangeRequest]; reload: []; refresh: [] }>()
// 审批只引用打开窗口时的申请及其基准版本，不从刷新后的需求中取得版本号。
const original = props.item
const approve = props.decision === 'approve'
const open = ref(true)
const note = ref('')
const pending = ref(false)
const problem = shallowRef<ApiError>()
const locked = computed(() => !!problem.value && problem.value.status !== 400)
const valid = computed(
  () => !pending.value && !locked.value && (approve || !!note.value.trim()) && note.value.length <= 500,
)
const check = ref(false)
const {
  data: latest,
  problem: error,
  pending: loading,
  reload,
} = useResource(
  () => (check.value ? original.id : undefined),
  (id, signal) => getChange(original.projectId, id, signal, original.requirementId),
)
let active = true
onBeforeUnmount(() => {
  active = false
})
async function submit() {
  if (!valid.value) return
  pending.value = true
  problem.value = undefined
  try {
    const result = await decideChange(original, props.decision, note.value)
    if (active) emit('saved', result)
  } catch (e) {
    if (active) problem.value = apiError(e)
  } finally {
    pending.value = false
  }
}
function close() {
  if (projectUnavailable(problem.value?.code)) emit('refresh')
  else if (locked.value) emit('reload')
  else emit('close')
}
</script>
<template>
  <ElDialog
    v-model="open"
    :title="approve ? '批准变更' : '驳回变更'"
    class="arena-dialog"
    width="510px"
    align-center
    :close-on-click-modal="false"
    :close-on-press-escape="!pending"
    :show-close="!pending"
    @closed="close"
  >
    <form id="change-decision" @submit.prevent="submit">
      <p class="muted">
        {{ requestCode(original.id) }} · {{ requirementCode(original.requirementId) }} · 基于 v{{
          original.baseVersion
        }}
      </p>
      <h3>{{ original.proposed.title }}</h3>
      <BookingWindowDelta
        v-if="approve && original.bookingWindowChange"
        :change="original.bookingWindowChange"
        status="PENDING"
      />
      <p v-if="approve">
        批准后，v{{ original.baseVersion + 1 }} 将立即生效并更新导出清单。新版本需要重新关联验收用例。
      </p>
      <p v-else>驳回后保留申请记录，v{{ original.baseVersion }} 继续生效，不生成新版本。</p>
      <div class="line">
        <label for="decision-note">{{ approve ? '批准意见（选填）' : '驳回原因（必填）' }}</label><span
          class="muted"
          >{{ note.length }} / 500</span
        >
      </div>
      <textarea
        id="decision-note"
        rows="3"
        v-model="note"
        :required="!approve"
        :readonly="pending || locked"
        maxlength="500"
        :placeholder="approve ? '记录实施范围和需要跟进的事项' : '说明方案未获采纳的原因'"
      ></textarea>
      <div v-if="problem" class="error" role="alert">
        <p>{{ problem.message }}（{{ problem.code }}）</p>
        <template v-if="locked && !projectUnavailable(problem.code)">
          <p>已暂停提交。请先回查处理结果，关闭前可复制自己的意见。</p>
          <button type="button" v-if="!check" class="link-btn" @click="check = true">
            回查处理结果
          </button>
          <p v-else-if="loading" role="status">正在回查…</p>
          <p v-else-if="error">
            {{ error.message }} <button class="link-btn" type="button" @click="reload">重新查询</button>
          </p>
          <div v-else-if="latest" class="result" role="status">
            <strong
              >{{ requestCode(latest.id) }} · {{ requestStates[latest.status]
              }}<span v-if="latest.appliedVersion"> · 已生成 v{{ latest.appliedVersion }}</span></strong
            >
            <p>
              {{
                latest.decisionReason ??
                (latest.status === 'PENDING'
                  ? '尚未查到最终结果，服务端可能仍在处理。'
                  : '未填写批准意见。')
              }}
            </p>
            <button v-if="latest.status === 'PENDING'" type="button" class="link-btn" @click="reload">
              再次回查
            </button>
          </div>
        </template>
      </div>
    </form>
    <template #footer>
      <div class="buttons">
        <button class="btn" :disabled="pending" @click="open = false">
          {{ locked ? '关闭并刷新' : '取消' }}
        </button>
        <button
          v-if="!locked"
          type="submit"
          class="btn primary"
          form="change-decision"
          :disabled="!valid"
        >
          {{ pending ? '提交中…' : approve ? '确认批准' : '确认驳回' }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>
<style scoped>
form {
  line-height: 1.7;
  overflow-wrap: anywhere;
  color: var(--text);
  max-height: calc(100dvh - 195px);
  margin: -4px;
  padding: 4px;
  overflow: auto;
  scrollbar-width: thin;
}
h3 {
  margin: 7px 0;
  font-size: 16px;
  color: var(--ink);
}
.muted {
  font-size: 13px;
}
.line,
.buttons {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
}
.line {
  margin: 16px 0 6px;
}
label {
  font-weight: 600;
  color: var(--ink);
}
textarea {
  display: block;
  width: 100%;
  resize: vertical;
  background: var(--surface);
  color: var(--ink);
  border: 1px solid var(--border);
  border-radius: 9px;
  padding: 10px 11px;
}
textarea:focus {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
.error,
.result {
  padding: 10px;
  border-radius: 9px;
  margin-top: 12px;
  color: var(--warning);
  background: var(--warning-soft);
  font-size: 13px;
}
.result {
  background: var(--surface);
  color: var(--ink);
  white-space: pre-wrap;
}
.error button {
  min-height: 34px;
}
.buttons {
  justify-content: flex-end;
}
</style>
