<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowRight, ChartNoAxesCombined, Download, ExternalLink, Info, LoaderCircle } from '@lucide/vue'
import { providers, reportStates } from '../api/projectFeedback'
import { apiError, type ApiError } from '../api/http'
import { comparisonDocument, type ReportComparison } from '../api/reportComparison'
import { downloadMarkdown } from '../download'
import { reportMark } from '../projectFeedback'
import { eventDay, eventTime } from '../projectReview'
import { displayPoints as show } from '../projectScore'
import { comparisonBases, signed } from '../reportComparison'

const props = defineProps<{ result: ReportComparison }>()
defineEmits<{ retry: [] }>()
const route = useRoute()
const sides = computed(() =>
  [props.result.from, props.result.to].map((report, i) => ({
    report,
    points: report.assessment.points,
    when: i ? '后一次' : '前一次',
    dest: {
      name: 'project',
      params: { id: props.result.projectId },
      query: {
        session: route.query.session,
        newSession: route.query.newSession,
        view: 'review',
        feedback: '1',
        reportId: report.reportId,
      },
    },
  })),
)
const downloading = ref(false)
const error = shallowRef<ApiError>()
const controller = new AbortController()
onBeforeUnmount(() => controller.abort())
async function save() {
  if (downloading.value) return
  downloading.value = true
  error.value = undefined
  const result = props.result
  try {
    const file = await comparisonDocument(result, controller.signal)
    if (!controller.signal.aborted && props.result === result)
      downloadMarkdown('project-' + result.projectId + '-review-comparison.md', file)
  } catch (e) {
    if (!controller.signal.aborted) error.value = apiError(e)
  } finally {
    downloading.value = false
  }
}
</script>
<template>
  <article class="panel summary" aria-label="评审进步分析">
    <header class="ac-row">
      <h2><ChartNoAxesCombined :size="19" />评审进步分析</h2>
      <span class="muted">规则 v{{ result.to.rulesVersion }}</span>
      <button
        class="link-btn"
        :disabled="downloading"
        title="下载成长报告，分享前请核对评审内容"
        @click="save"
      >
        <LoaderCircle v-if="downloading" class="spin" :size="16" /><Download v-else :size="16" />
        {{ downloading ? '正在导出…' : '导出 Markdown' }}
      </button>
    </header>
    <div class="ac-alert" v-if="error" role="alert">
      <strong>导出失败 · {{ error.code }}</strong>
      <p>{{ error.message }}</p>
      <div class="ac-row">
        <button class="link-btn" @click="save">重试导出</button>
        <button class="link-btn" @click="$emit('retry')">重新读取对比</button>
      </div>
    </div>
    <div class="snapshots">
      <section
        v-for="{ report, when, points, dest } in sides"
        :key="report.reportId"
        :aria-label="when + '评审'"
      >
        <div class="meta">
          <RouterLink :to="dest" :aria-label="'查看' + when + '报告'" :title="report.reportId">
            {{ when }}<ExternalLink :size="13" />
          </RouterLink>
          <span>{{ providers[report.provider] }}</span>
          <time :datetime="report.createdAt"
            >{{ eventDay(report.createdAt) }} {{ eventTime(report.createdAt, true) }}</time
          >
        </div>
        <div class="grade">
          <strong>{{ reportMark(report) }}</strong> 分 <span>{{ reportStates[report.status] }}</span>
        </div>
        <p class="amounts">
          <span>已得 {{ show(points.earned) }} / {{ points.applicable }}</span
          ><span>失分 {{ show(points.lost) }}</span
          ><span>待评 {{ show(points.pending) }}</span>
        </p>
      </section>
      <div class="movement">
        <template v-if="result.scoreDelta !== null">
          <span>正式成绩变化</span>
          <strong class="score" :class="{ higher: result.scoreDelta > 0, lower: result.scoreDelta < 0 }"
            >{{ signed(result.scoreDelta) }} 分</strong
          >
        </template>
        <template v-else-if="result.minimumDelta !== null && result.maximumDelta !== null">
          <span
            >下限 <strong>{{ signed(result.minimumDelta) }}</strong></span
          >
          <span
            >上限 <strong>{{ signed(result.maximumDelta) }}</strong></span
          >
        </template>
        <template v-else>
          <span v-if="result.basis === 'SCOPE_CHANGED'"
            >适用分 {{ result.from.assessment.points.applicable }} →
            {{ result.to.assessment.points.applicable }}</span
          >
          <ArrowRight v-else :size="21" />
          <strong>{{ comparisonBases[result.basis] }}</strong>
        </template>
      </div>
    </div>
    <div class="explain">
      <Info :size="16" />
      <div>
        <p>{{ result.summary }}</p>
        <p v-for="(note, index) in result.notes" :key="index" class="muted">{{ note }}</p>
      </div>
    </div>
  </article>
</template>

<style scoped>
.summary {
  font-variant-numeric: tabular-nums;
}
header .muted,
.meta,
.amounts,
.grade span {
  font-size: 12px;
  color: var(--muted);
}
header button {
  margin-left: auto;
}
.snapshots {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(145px, 18%) minmax(0, 1fr);
  align-items: stretch;
  border: 1px solid var(--line);
  border-radius: 13px;
  margin: 13px 0;
  background: var(--canvas);
}
.snapshots section {
  padding: 15px 19px;
  align-content: center;
  min-width: 0;
}
.meta,
.meta a,
.amounts {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 3px 11px;
}
.meta a {
  color: var(--primary-text);
  font-size: 14px;
  font-weight: 600;
  gap: 5px;
}
.meta a:hover {
  text-decoration: underline;
}
.grade {
  font-size: 13px;
  color: var(--ink);
  margin: 3px 0;
}
.grade strong {
  font-size: 25px;
  letter-spacing: -0.6px;
}
.grade span {
  margin-left: 6px;
}
.amounts {
  column-gap: 15px;
}
.movement {
  grid-column: 2;
  grid-row: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  gap: 3px;
  font-size: 13px;
  text-align: center;
  background: var(--primary-soft);
  color: var(--primary-text);
  padding: 10px;
}
.movement strong {
  font-size: 16px;
  font-weight: 650;
}
.movement .score {
  font-size: 22px;
  letter-spacing: -0.4px;
}
.higher {
  color: var(--success);
}
.lower {
  color: var(--fail-text);
}
.explain {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  font-size: 13px;
}
.explain svg {
  margin-top: 3px;
  color: var(--primary-text);
}
.explain p + p {
  margin-top: 3px;
}
@media (max-width: 1130px) {
  .snapshots section {
    padding: 12px;
  }
  .amounts {
    column-gap: 9px;
  }
  .grade strong {
    font-size: 22px;
  }
}
@media (max-width: 780px) {
  .snapshots {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .movement {
    grid-column: 1/-1;
    border-radius: 12px 12px 0 0;
    padding: 6px 12px;
    flex-direction: row;
    gap: 5px 15px;
    flex-wrap: wrap;
  }
  .movement .score {
    font-size: 18px;
  }
  .snapshots section + section {
    border-left: 1px solid var(--line);
  }
  .snapshots section {
    align-content: start;
  }
  .grade span {
    display: block;
    margin: 0;
  }
}
@media (max-width: 540px) {
  header .muted {
    display: none;
  }
  .snapshots {
    grid-template-columns: minmax(0, 1fr);
  }
  .snapshots section + section {
    border-left: none;
    border-top: 1px solid var(--line);
  }
  .grade span {
    display: inline;
    margin-left: 4px;
  }
  .grade strong {
    font-size: 19px;
  }
  .grade {
    margin: 1px 0;
  }
  .snapshots section {
    padding: 9px 12px;
  }
  .meta {
    gap: 1px 8px;
  }
  .meta a {
    font-size: 13px;
  }
  .movement {
    flex-wrap: wrap;
  }
}
</style>
