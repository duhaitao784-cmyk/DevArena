<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ElDialog, ElMessage } from 'element-plus'
import { ArrowLeft, Download, History, LoaderCircle, RefreshCw, TriangleAlert } from '@lucide/vue'
import type { Project } from '../api/projects'
import { getReview, reviewDocument } from '../api/incidentReview'
import { getIncident } from '../api/incidents'
import { apiError, ApiError } from '../api/http'
import { downloadMarkdown } from '../download'
import { matchesReviewSource, type IncidentReview } from '../incidentReview'
import { useResource } from '../composables/useResource'
import ReviewOverview from './ReviewOverview.vue'
import ReviewedIncidents from './ReviewedIncidents.vue'
import IncidentReportView from './IncidentReportView.vue'

const props = defineProps<{ project: Project; available: boolean; anchor?: unknown }>()
const emit = defineEmits<{
  review: [id?: string]
  history: []
  task: [id: string]
  integration: []
  acceptance: [id: string]
}>()
const historical = computed(() => props.anchor !== undefined)
const canRead = computed(() => props.available || historical.value)
const {
  data: review,
  problem,
  pending,
  reload,
} = useResource(
  () => (canRead.value ? { project: props.project, anchor: props.anchor } : undefined),
  (key, signal) => getReview(key.project, key.anchor, signal),
)
const source = shallowRef<{ review: IncidentReview; runId: string }>()
const {
  data: report,
  problem: sourceError,
  reload: retrySource,
} = useResource(
  () => source.value,
  async (key, signal) => {
    const report = await getIncident(props.project, key.runId, signal)
    if (!matchesReviewSource(key.review, report))
      throw new ApiError('INVALID_RESPONSE', '原报告与当前复盘范围不符，请重新读取复盘。')
    return report
  },
)
function openSource(runId: string) {
  if (review.value) source.value = { review: review.value, runId }
}

const downloading = ref(false)
const exportError = shallowRef<ApiError>()
let controller: AbortController | undefined
function reset() {
  controller?.abort()
  downloading.value = false
  exportError.value = undefined
  source.value = undefined
}
watch(review, reset, { flush: 'sync' })
onBeforeUnmount(reset)
async function download() {
  const snapshot = review.value
  if (!snapshot || downloading.value) return
  controller = new AbortController()
  const { signal } = controller
  downloading.value = true
  exportError.value = undefined
  try {
    const markdown = await reviewDocument(props.project, snapshot, signal)
    if (signal.aborted || snapshot !== review.value) return
    downloadMarkdown(`project-${props.project.id}-incident-review.md`, markdown)
    ElMessage.success('已生成 Markdown 复盘报告')
  } catch (e) {
    if (!signal.aborted) exportError.value = apiError(e)
  } finally {
    if (!signal.aborted) downloading.value = false
  }
}
</script>
<template>
  <section class="review-board" aria-label="故障演练综合复盘">
    <Teleport defer to="#incident-review-actions">
      <div class="ac-row controls">
        <button v-if="historical && available" class="link-btn" @click="emit('review')">
          <ArrowLeft :size="15" />返回当前复盘
        </button>
        <button v-else-if="historical" class="link-btn" @click="emit('history')">
          <History :size="15" />返回演练历史
        </button>
        <button
          v-if="canRead && problem?.code !== 'INVALID_REQUEST'"
          class="btn"
          :disabled="pending || downloading"
          @click="reload"
        >
          <RefreshCw :size="15" :class="{ spin: pending }" />刷新复盘
        </button>
        <button
          v-if="review && review.status !== 'NO_CATALOG'"
          class="btn primary"
          :disabled="downloading"
          @click="download"
        >
          <LoaderCircle v-if="downloading" class="spin" :size="15" /><Download v-else :size="15" />
          {{ downloading ? '正在导出…' : '导出 Markdown' }}
        </button>
      </div>
    </Teleport>
    <div v-if="!canRead" class="panel page-message" role="status">
      原场景版本不可用。请在演练历史选中一份报告，点「复盘至此」查看当时的记录。
      <button class="link-btn" @click="emit('history')">查看演练历史</button>
    </div>
    <div v-else-if="problem" class="ac-alert" role="alert">
      <strong>{{ historical ? '无法读取历史复盘' : '无法读取当前复盘' }} · {{ problem.code }}</strong>
      <p>{{ problem.message }}</p>
      <button class="link-btn" @click="emit('history')">查看演练历史</button>
    </div>
    <p v-else-if="pending" class="panel page-message" role="status">正在核对演练报告与验收依据…</p>
    <template v-else-if="review">
      <div v-if="exportError" class="ac-alert" role="alert">
        <strong>未能导出复盘</strong> · {{ exportError.message }}
      </div>
      <div v-if="review.status === 'NO_CATALOG'" class="panel page-message" role="status">
        {{ review.summary }}<button class="link-btn" @click="emit('history')">查看演练历史</button>
      </div>
      <template v-else>
        <div v-if="review.scope === 'RECORDED_ONLY'" class="ac-alert scope-note" role="status">
          <TriangleAlert :size="17" />
          <p>
            原演练目录已变更或不可用。这里只统计截止时有记录的题目，无法确定总题数和未执行数，也无法判定整套通过。
          </p>
        </div>
        <div class="incident-columns">
          <ReviewOverview
            :review="review"
            @review="emit('review', $event)"
            @acceptance="emit('acceptance', $event)"
            @source="openSource"
          />
          <ReviewedIncidents
            :review="review"
            :available="available"
            @task="emit('task', $event)"
            @integration="emit('integration')"
            @source="openSource"
          />
        </div>
      </template>
    </template>
    <ElDialog
      v-if="source"
      :model-value="true"
      class="arena-dialog acceptance-sheet scroll-dialog review-source"
      width="810px"
      title="演练原报告"
      align-center
      @close="source = undefined"
    >
      <div v-if="sourceError" class="ac-alert" role="alert">
        <p>{{ sourceError.message }}</p>
        <button class="link-btn" @click="retrySource">重新读取原报告</button>
      </div>
      <div v-else-if="report" class="acceptance">
        <IncidentReportView :report="report" in-review @acceptance="emit('acceptance', $event)" />
      </div>
      <p v-else class="page-message" role="status">正在读取原报告…</p>
      <template #footer>
        <div class="ac-row">
          <button
            v-if="report && anchor !== report.runId"
            class="link-btn"
            @click="emit('review', report.runId)"
          >
            复盘至此
          </button>
          <button class="btn" @click="source = undefined">返回复盘</button>
        </div>
      </template>
    </ElDialog>
  </section>
</template>
<style scoped>
.review-board {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 14px;
}
.controls .btn {
  min-height: 36px;
  padding-inline: 13px;
  font-size: 13px;
}
.controls .link-btn {
  font-size: 13px;
  margin-right: 6px;
}
.scope-note {
  display: flex;
  align-items: flex-start;
  gap: 9px;
}
.scope-note svg {
  margin-top: 2px;
}
.review-source .incident-report {
  border: 0;
  box-shadow: none;
  padding: 0 6px 0 0;
}
@media (max-width: 600px) {
  .controls {
    width: 100%;
  }
  .controls .btn {
    flex: 1;
    white-space: nowrap;
    padding-inline: 8px;
  }
  .controls .link-btn {
    flex-basis: 100%;
    justify-content: flex-start;
  }
  .review-board {
    gap: 12px;
  }
}
</style>
