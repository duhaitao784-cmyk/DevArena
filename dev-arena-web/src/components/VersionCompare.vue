<script setup lang="ts">
import { computed, ref, shallowRef } from 'vue'
import { ElDialog } from 'element-plus'
import { ArrowRight, FileClock, GitCompareArrows, LoaderCircle } from '@lucide/vue'
import { compareVersions } from '../api/changes'
import { requestCode, type ChangeTarget } from '../changes'
import { useResource } from '../composables/useResource'
import { changeLabels, requirementCode, statusLabels } from '../requirements'
import { localTime } from '../projects'
import ChangeDiff from './ChangeDiff.vue'

const props = defineProps<{
  projectId: number
  requirementId: number
  latest: number
  from?: number
  to?: number
}>()
defineEmits<{ close: []; trace: [target: ChangeTarget] }>()
const open = ref(true)
const from = ref(props.from ?? props.latest - 1)
const to = ref(props.to ?? props.latest)
const versionPair = () => ({
  projectId: props.projectId,
  id: props.requirementId,
  fromVersion: from.value,
  toVersion: to.value,
})
const query = shallowRef(versionPair())
const valid = computed(
  () =>
    Number.isInteger(from.value) &&
    Number.isInteger(to.value) &&
    from.value >= 1 &&
    to.value <= props.latest &&
    from.value < to.value,
)
const unchanged = computed(
  () => query.value.fromVersion === from.value && query.value.toVersion === to.value,
)
const { data: comparison, pending, problem, reload } = useResource(() => query.value, compareVersions)
function compare() {
  if (!valid.value || pending.value) return
  if (unchanged.value) reload()
  else query.value = versionPair()
}
</script>
<template>
  <ElDialog
    v-model="open"
    title="版本对比"
    width="780px"
    class="arena-dialog"
    align-center
    @closed="$emit('close')"
  >
    <div class="comparison">
      <form @submit.prevent="compare">
        <strong>{{ requirementCode(requirementId) }}</strong>
        <div class="numbers">
          <label
            >从 v<input
              v-model.number="from"
              type="number"
              min="1"
              :max="latest - 1"
              :disabled="pending"
              required
              aria-label="起始版本"
          /></label>
          <ArrowRight :size="16" />
          <label
            >到 v<input
              v-model.number="to"
              type="number"
              min="2"
              :max="latest"
              :disabled="pending"
              required
              aria-label="目标版本"
          /></label>
        </div>
        <button class="btn primary" :disabled="pending || !valid" type="submit">
          <LoaderCircle v-if="pending" class="spin" :size="16" /><GitCompareArrows
            v-else
            :size="16"
          />对比版本
        </button>
      </form>
      <p v-if="!valid" class="warning-text" role="alert">
        版本须为 1 到 {{ latest }} 的整数，且起始版本小于目标版本。
      </p>
      <p v-else-if="!unchanged" class="muted">点击「对比版本」查看所选版本的差异。</p>
      <div v-else-if="problem" role="alert" class="warning-text">
        {{ problem.message }} <button class="link-btn" @click="reload">重新读取</button>
      </div>
      <p v-else-if="pending" role="status">正在核对两个版本的快照…</p>
      <template v-else-if="comparison">
        <h3>{{ comparison.to.title }}</h3>
        <p class="muted" role="status">
          v{{ from }} 与 v{{ to }} 有 {{ comparison.changes.length }} 个字段不同
        </p>
        <ChangeDiff :rows="comparison.changes" :from="'原版本 · v' + from" :to="'目标版本 · v' + to" />
        <div class="notes">
          <section v-for="v in [comparison.from, comparison.to]" :key="v.version">
            <strong
              ><FileClock :size="15" /> v{{ v.version }} · {{ changeLabels[v.type] }} ·
              {{ statusLabels[v.status] }}</strong
            >
            <time :datetime="v.createdAt">{{ localTime(v.createdAt) }}</time>
            <p>{{ v.reason || '本版未填写原因。' }}</p>
            <button
              v-if="v.changeRequestId"
              class="link-btn"
              @click="$emit('trace', { requirementId, requestId: v.changeRequestId })"
            >
              查看申请 {{ requestCode(v.changeRequestId) }}<ArrowRight :size="14" />
            </button>
          </section>
        </div>
      </template>
    </div>
  </ElDialog>
</template>
<style scoped>
.comparison {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
  max-height: calc(100dvh - 148px);
  overflow: auto;
  scrollbar-width: thin;
  margin: -4px;
  padding: 4px;
  line-height: 1.65;
  color: var(--text);
  overflow-wrap: anywhere;
}
form,
label,
.numbers,
strong {
  display: flex;
  align-items: center;
  gap: 8px;
}
form {
  flex-wrap: wrap;
  justify-content: space-between;
  margin-bottom: 5px;
}
form strong {
  color: var(--primary-text);
}
input {
  width: 74px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--surface);
  padding: 8px;
  color: var(--ink);
}
input:focus {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
h3 {
  font-size: 18px;
  color: var(--ink);
}
h3 + p {
  margin-top: -8px;
  font-size: 13px;
}
.notes {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.notes section {
  padding: 13px 16px;
  background: var(--canvas);
  border-radius: 10px;
  font-size: 13px;
}
time {
  font-size: 12px;
  color: var(--muted);
}
.notes p,
.link-btn {
  margin-top: 6px;
  white-space: pre-wrap;
}
@media (max-width: 620px) {
  .notes {
    grid-template-columns: minmax(0, 1fr);
  }
  .numbers {
    gap: 6px;
  }
  label {
    gap: 4px;
  }
  form .btn {
    width: 100%;
  }
  input {
    width: 64px;
  }
}
</style>
