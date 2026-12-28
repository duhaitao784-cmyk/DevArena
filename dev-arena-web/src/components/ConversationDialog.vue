<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { ElDialog } from 'element-plus'
import { saveConversationTitle, type Conversation } from '../api/projects'
import { apiError, type ApiError } from '../api/http'

const props = defineProps<{ projectId: number; sessionId?: string; title?: string | null }>()
const emit = defineEmits<{ saved: [item: Conversation]; close: []; refresh: [] }>()
const open = ref(true)
const name = ref(props.title ?? '')
const input = ref<HTMLInputElement>()
const pending = ref(false)
const problem = shallowRef<ApiError>()
const needsCheck = computed(() => problem.value && problem.value.status !== 400)
const canSave = computed(
  () =>
    !pending.value &&
    !needsCheck.value &&
    !!name.value.trim() &&
    name.value.length <= 160 &&
    name.value.trim() !== props.title,
)

let active = true
onBeforeUnmount(() => {
  active = false
})
async function submit() {
  if (!canSave.value) return
  pending.value = true
  problem.value = undefined
  try {
    const item = await saveConversationTitle(props.projectId, name.value, props.sessionId)
    if (active) emit('saved', item)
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
    :title="sessionId ? '重命名会话' : '为新会话命名'"
    width="440px"
    class="arena-dialog"
    align-center
    :close-on-click-modal="false"
    :close-on-press-escape="!pending"
    :show-close="!pending"
    @opened="input?.select()"
    @closed="$emit('close')"
  >
    <form id="name-conversation" @submit.prevent="submit">
      <div class="row">
        <label for="conversation-name">会话名称</label><span>{{ name.length }} / 160</span>
      </div>
      <input
        id="conversation-name"
        ref="input"
        v-model="name"
        :disabled="pending"
        maxlength="160"
        autocomplete="off"
        required
        placeholder="例如，到店确认与取消规则"
      />
      <p>
        {{
          sessionId
            ? '修改名称不会改变问答或需求提取进度。'
            : '保存后会立即创建空会话。也可以取消，直接提问后自动命名。'
        }}
      </p>
      <div v-if="problem" role="alert" class="issue">
        {{ problem.message }}
        <p v-if="needsCheck">请先刷新会话列表，核对名称后再操作。</p>
      </div>
    </form>
    <template #footer>
      <div class="actions">
        <button class="btn" :disabled="pending" @click="open = false">取消</button>
        <button v-if="needsCheck" class="btn primary" @click="$emit('refresh')">刷新会话列表</button>
        <button v-else class="btn primary" type="submit" form="name-conversation" :disabled="!canSave">
          {{ pending ? '保存中…' : sessionId ? '保存名称' : '创建会话' }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped>
.row,
.actions {
  display: flex;
  align-items: center;
  gap: 10px;
  justify-content: space-between;
}
.actions {
  justify-content: flex-end;
  flex-wrap: wrap;
}
span,
p {
  font-size: 13px;
  color: var(--muted);
}
label {
  font-weight: 600;
  color: var(--ink);
}
input {
  width: 100%;
  background: var(--surface);
  color: var(--ink);
  border: 1px solid var(--border);
  border-radius: 9px;
  margin: 9px 0;
  padding: 11px 12px;
}
input:focus {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
p,
.issue {
  line-height: 1.7;
}
.issue {
  margin-top: 12px;
  color: var(--warning);
  background: var(--warning-soft);
  padding: 10px;
  border-radius: 9px;
  overflow-wrap: anywhere;
}
.issue p {
  color: inherit;
}
</style>
