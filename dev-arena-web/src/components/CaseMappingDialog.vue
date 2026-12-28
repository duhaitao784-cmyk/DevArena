<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate } from 'vue-router'
import { ElDialog, ElMessage } from 'element-plus'
import { CheckCheck, LoaderCircle, Search } from '@lucide/vue'
import { useCaseMapping } from '../composables/useCaseMapping'
import type { Suite } from '../acceptance'
import { sameSelection, type CoverageEntry } from '../coverage'
import { requirementCode } from '../requirements'
import { projectUnavailable } from '../projects'
const props = defineProps<{
  entry: CoverageEntry
  projectId: number
  suite: Suite
  description: string
}>()
const emit = defineEmits<{ busy: [value: boolean]; close: [reload: boolean]; saved: []; refresh: [] }>()
const {
  basis,
  selected,
  ordered,
  pending,
  problem,
  stale,
  failure,
  busy,
  dirty,
  latest,
  consistent,
  matched,
  lookup,
  editLatest,
  save,
} = useCaseMapping(props)
const open = ref(true)
const search = ref('')
const chosenOnly = ref(false)
const choices = computed(() => {
  const needle = search.value.trim().toLowerCase()
  return props.suite.cases.filter(
    (item) =>
      (!chosenOnly.value || selected.value.includes(item.id)) &&
      [item.title, item.id, item.expected].some((s) => s.toLowerCase().includes(needle)),
  )
})
const suggestions = computed(() => basis.value?.suggestedCaseIds ?? [])
const clearing = computed(() => dirty.value && selected.value.length === 0)
const changed = computed(() => !!basis.value && !sameSelection(props.entry, basis.value))
const unavailable = computed(
  () => projectUnavailable(failure.value?.code) || projectUnavailable(problem.value?.code),
)
function names(ids: string[]) {
  return (
    ids.map((id) => props.suite.cases.find((item) => item.id === id)?.title ?? id).join('、') || '无'
  )
}
function resetFilters() {
  search.value = ''
  chosenOnly.value = false
}
function clearSelection() {
  selected.value = []
  resetFilters()
}
function suggest() {
  selected.value = [...new Set([...selected.value, ...suggestions.value])]
  resetFilters()
}
function resume() {
  editLatest()
  resetFilters()
}
function close() {
  if (!busy.value) emit('close', !!failure.value || !!stale.value || !!problem.value || changed.value)
}
watch(busy, (value) => emit('busy', value), { flush: 'sync' })
function allowLeave() {
  return (
    !busy.value &&
    (!dirty.value || window.confirm('尚未核对保存结果或仍有未保存的选择。确定离开用例编辑吗？'))
  )
}
onBeforeRouteLeave(allowLeave)
onBeforeRouteUpdate(allowLeave)
async function submit() {
  if (await save()) {
    ElMessage.success(
      clearing.value ? '关联已清空，历史快照仍可查看' : '用例关联已保存，请重新验收以验证当前选择',
    )
    emit('saved')
  }
}
</script>
<template>
  <ElDialog
    v-model="open"
    title="关联验收用例"
    width="720px"
    class="arena-dialog acceptance-sheet mapping-dialog"
    align-center
    :close-on-click-modal="false"
    :show-close="!busy"
    :close-on-press-escape="!busy"
    @closed="close"
  >
    <div class="mapping-form">
      <header>
        <div class="ac-row">
          <span>{{ requirementCode(entry.requirementId) }} · 需求 v{{ entry.requirementVersion }}</span>
          <span>用例 v{{ suite.suiteVersion }}</span
          ><span>关联 v{{ basis?.mappingVersion ?? entry.mappingVersion }}</span>
        </div>
        <h3>{{ entry.title }}</h3>
        <p>{{ description }}</p>
      </header>
      <div v-if="failure" class="ac-alert review" role="alert">
        <strong>{{ failure.message }}（{{ failure.code }}）</strong>
        <p>本次选择 · {{ names(ordered) }}</p>
        <p v-if="pending">正在回查最新关联…</p>
        <p v-else-if="problem">回查失败 · {{ problem.message }}</p>
        <template v-else-if="latest">
          <p>后端关联 v{{ latest.mappingVersion }} · {{ names(latest.caseIds) }}</p>
          <p v-if="matched">最新版本与本次选择一致，请返回覆盖页核对结果。</p>
          <p v-else-if="!consistent">回执版本不一致，请刷新覆盖记录后再操作。</p>
          <p v-else-if="basis && sameSelection(latest, basis)">
            关联仍与编辑前一致。请核对后决定是否继续。
          </p>
          <p v-else>关联已变化。按最新记录重新编辑将替换本次选择。</p>
        </template>
        <p v-else-if="!unavailable">请先回查，页面不会自动重复保存。</p>
        <div class="ac-row">
          <template v-if="!unavailable">
            <button v-if="!matched" class="link-btn" :disabled="busy" @click="lookup">
              回查最新关联
            </button>
            <button v-if="consistent && !matched" class="link-btn" :disabled="busy" @click="resume">
              {{ latest && basis && sameSelection(latest, basis) ? '返回编辑' : '按最新记录重新编辑' }}
            </button>
          </template>
        </div>
      </div>
      <div v-else-if="stale || problem" class="ac-alert" role="alert">
        {{ stale ? '该需求的关联已在别处修改，请刷新后重新选择。' : problem?.message }}
        <button v-if="problem && !problem.status" class="link-btn" @click="lookup">重新读取关联</button>
      </div>
      <p v-else-if="!basis" role="status">正在核对最新关联…</p>
      <template v-else>
        <div v-if="suggestions.length" class="suggestion">
          <p>按标题推荐 · {{ names(suggestions) }}</p>
          <button
            class="link-btn"
            @click="suggest"
            :disabled="busy || suggestions.every((id) => selected.includes(id))"
          >
            <CheckCheck :size="16" />选中推荐
          </button>
        </div>
        <p v-else class="muted small">暂无推荐。请核对每项预期，只有能验证这条需求的用例才适合关联。</p>
        <div class="tools ac-row">
          <div class="search">
            <Search :size="15" />
            <input
              type="search"
              v-model="search"
              aria-label="搜索验收用例"
              placeholder="搜索用例、编号或预期"
            />
          </div>
          <button class="link-btn" :aria-pressed="chosenOnly" @click="chosenOnly = !chosenOnly">
            {{ chosenOnly ? '查看全部' : '只看已选' }}
          </button>
          <button class="link-btn" :disabled="!selected.length || busy" @click="clearSelection">
            清空选择
          </button>
        </div>
        <div class="options" role="group" aria-label="可关联的用例">
          <label
            v-for="(item, index) in choices"
            :key="item.id"
            :class="{ chosen: selected.includes(item.id) }"
          >
            <input
              type="checkbox"
              v-model="selected"
              :value="item.id"
              :disabled="busy"
              :aria-label="item.title"
              :aria-describedby="'case-expected-' + index"
            />
            <span class="case-body">
              <span class="ac-row">
                <strong>{{ item.title }}</strong>
                <small v-if="suggestions.includes(item.id)">推荐</small>
                <code>{{ item.id }}</code>
              </span>
              <span :id="'case-expected-' + index">{{ item.expected }}</span>
            </span>
          </label>
          <p v-if="!choices.length" class="page-message">
            没有匹配的用例。<button class="link-btn" @click="resetFilters">显示全部用例</button>
          </p>
        </div>
      </template>
    </div>
    <template #footer>
      <p v-if="basis && !failure" class="help" :class="{ 'warning-text': clearing }">
        {{
          clearing
            ? '清空后该需求将变成未覆盖，已保存的历史快照不受影响。'
            : '保存只改变需求与用例的关联。验收仍会执行全部 ' + suite.cases.length + ' 项检查。'
        }}
      </p>
      <div class="ac-row">
        <strong class="selection" v-if="basis"
          >已选 {{ ordered.length }} / {{ suite.cases.length }}</strong
        >
        <button v-if="unavailable" class="btn" @click="emit('refresh')">刷新项目</button>
        <button v-else-if="stale || problem || failure" class="btn" :disabled="busy" @click="close">
          {{ matched ? '查看最新覆盖' : '关闭并刷新' }}
        </button>
        <template v-else>
          <button class="btn" @click="close" :disabled="busy">取消</button>
          <button class="btn primary" :disabled="!dirty || busy" @click="submit">
            <LoaderCircle v-if="busy" :size="15" class="spin" />{{
              busy ? '正在保存…' : clearing ? '确认清空关联' : '保存关联'
            }}
          </button>
        </template>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped>
:global(.el-dialog.mapping-dialog) {
  display: flex;
  flex-direction: column;
  max-height: calc(100dvh - 24px);
}
:global(.mapping-dialog .el-dialog__body) {
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}
:global(.mapping-dialog .el-dialog__footer) {
  flex-shrink: 0;
}
.mapping-form {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
  font-size: 13px;
}
header .ac-row {
  font-size: 12px;
  color: var(--muted);
  column-gap: 16px;
}
header h3 {
  margin-block: 5px;
}
header p {
  white-space: pre-wrap;
  max-height: 12vh;
  overflow: auto;
}
.suggestion {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  color: var(--primary-text);
  background: var(--primary-soft);
  border-radius: 10px;
  padding: 6px 12px;
}
.review {
  display: grid;
  gap: 7px;
}
.tools {
  column-gap: 14px;
}
.search {
  display: flex;
  align-items: center;
  position: relative;
  min-width: 144px;
  flex: 1;
}
.search svg {
  position: absolute;
  left: 10px;
  pointer-events: none;
  color: var(--muted);
}
.search input {
  width: 100%;
  padding: 7px 7px 7px 32px;
  min-height: 34px;
  border-radius: 8px;
  color: var(--ink);
  background: var(--surface);
  border: 1px solid var(--border);
}
.options {
  overflow-y: auto;
  max-height: clamp(150px, 36dvh, 390px);
  border: 1px solid var(--line);
  border-radius: 10px;
  overscroll-behavior: contain;
}
label {
  display: flex;
  gap: 12px;
  cursor: pointer;
  align-items: flex-start;
  padding: 10px 14px;
}
label + label {
  border-top: 1px solid var(--line);
}
label:hover {
  background: var(--hover);
}
label.chosen {
  background: var(--primary-soft);
}
label:focus-within {
  box-shadow: inset 0 0 0 2px var(--primary);
}
label input {
  accent-color: var(--primary);
  margin: 4px 0 0;
  width: 16px;
  height: 16px;
  flex: none;
}
.case-body {
  flex: 1;
  min-width: 0;
}
.case-body strong {
  font-size: 14px;
  color: var(--ink);
}
.case-body small {
  color: var(--primary-text);
  font-size: 12px;
}
.case-body code {
  margin-left: auto;
  font-size: 12px;
  color: var(--muted);
}
.selection {
  margin-right: auto;
  color: var(--ink);
  font-size: 13px;
}
.help {
  font-size: 13px;
  text-align: left;
  margin-bottom: 10px;
  color: var(--muted);
}
.help.warning-text {
  color: var(--warning);
}
@media (max-width: 580px) {
  .suggestion {
    align-items: flex-start;
    flex-direction: column;
    gap: 0;
  }
  .search {
    flex-basis: 100%;
  }
  header p {
    max-height: 10dvh;
  }
  .tools {
    row-gap: 0;
  }
  label {
    padding: 9px;
    gap: 9px;
  }
  .case-body code {
    display: none;
  }
  .btn {
    padding-inline: 10px;
    font-size: 13px;
  }
  .selection {
    font-size: 12px;
  }
  .options {
    max-height: 30dvh;
  }
  .help {
    font-size: 12px;
  }
}
@media (max-height: 740px) {
  .options,
  header p {
    max-height: none;
    overflow: visible;
  }
  .mapping-form {
    gap: 9px;
  }
  :global(.mapping-dialog .el-dialog__footer) {
    padding-top: 12px;
  }
}
</style>
