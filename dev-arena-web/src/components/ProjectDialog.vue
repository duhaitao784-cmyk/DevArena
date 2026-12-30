<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import { ElDialog } from 'element-plus'
import { Check, LoaderCircle } from '@lucide/vue'
import { saveProject, projectsDisabled, type Project, type ProjectEdit } from '../api/projects'
import { apiError, type ApiError } from '../api/http'
import { scenePresentation } from '../content'
import { useCatalog } from '../stores/catalog'

const props = defineProps<{ edit: ProjectEdit }>()
const emit = defineEmits<{ close: []; saved: [project: Project]; refresh: [] }>()
const catalog = useCatalog()
const open = ref(true)
const restart = props.edit.type === 'create' ? props.edit.restartFrom : undefined
const name = ref(
  props.edit.type === 'rename'
    ? props.edit.project.name
    : restart
      ? '预约窗口 · 重练自 #' + restart
      : '',
)
const sceneId = ref(
  props.edit.type === 'create' ? (props.edit.scenarioId ?? catalog.scenarios[0]?.id ?? '') : '',
)
const nameInput = ref<HTMLInputElement>()
const pending = ref(false)
const problem = shallowRef<ApiError>()
const names = { create: '新建项目', rename: '重命名项目', archive: '归档项目', restore: '恢复项目' }
const verbs = { create: '创建项目', rename: '保存名称', archive: '确认归档', restore: '确认恢复' }
const needsName = computed(() => props.edit.type === 'create' || props.edit.type === 'rename')
const canSave = computed(() => {
  if (pending.value || !catalog.online || uncertain.value) return false
  if (needsName.value && (!name.value.trim() || name.value.length > 128)) return false
  if (props.edit.type === 'rename') return name.value.trim() !== props.edit.project.name
  if (props.edit.type === 'create') return catalog.scenarios.some((scene) => scene.id === sceneId.value)
  return true
})
// 无法确认写入结果时，先回查项目，不自动重复创建。
const uncertain = computed(
  () =>
    problem.value &&
    (projectsDisabled(problem.value) ||
      !problem.value.status ||
      problem.value.status >= 500 ||
      problem.value.status === 404),
)
let alive = true
onBeforeUnmount(() => {
  alive = false
})

async function submit() {
  if (!canSave.value) return
  pending.value = true
  problem.value = undefined
  try {
    const saved = await saveProject(props.edit, name.value, sceneId.value)
    if (alive) emit('saved', saved)
  } catch (error) {
    if (alive) problem.value = apiError(error)
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <ElDialog
    v-model="open"
    :title="restart ? '重新练习预约窗口' : names[edit.type]"
    class="arena-dialog"
    width="514px"
    align-center
    :close-on-click-modal="false"
    :close-on-press-escape="!pending"
    :show-close="!pending"
    @opened="nameInput?.focus()"
    @closed="$emit('close')"
  >
    <form id="edit-project" @submit.prevent="submit">
      <div v-if="restart" class="restart">
        <strong>从空白项目开始，保留原项目 #{{ restart }} 的成绩</strong>
        <p>已保存的访谈、需求、验收和复盘仍可在「我的项目」中查看。离开前请另存未发送的草稿。</p>
        <p>
          所有实战项目共用本机代码。若要从头做，请先备份自己的解答，再用初始文件替换模板中的
          BookingWindow.java。如果改过 BookingRules.java，请把预约上限调回 7
          天。确认测试预约已清理后，按「练习步骤」重建应用。
        </p>
        <a class="link-btn" href="/practice/BookingWindow.java.txt" download="BookingWindow.java"
          >下载初始代码</a
        >
      </div>
      <fieldset v-else-if="edit.type === 'create'" :disabled="pending">
        <legend>训练场景</legend>
        <div class="scene-options">
          <label
            v-for="scene in catalog.scenarios"
            :key="scene.id"
            :class="{ chosen: sceneId === scene.id }"
          >
            <input
              type="radio"
              v-model="sceneId"
              name="scenario"
              :value="scene.id"
              :aria-label="scene.brief.name"
            />
            <img :src="scenePresentation(scene.id).cover" alt="" />
            <span>{{ scene.brief.name }}</span>
            <span v-if="sceneId === scene.id" class="tick"><Check :size="15" /></span>
          </label>
        </div>
      </fieldset>
      <template v-if="needsName">
        <div class="form-line">
          <label for="project-name">项目名称</label>
          <span>{{ name.length }} / 128</span>
        </div>
        <input
          id="project-name"
          ref="nameInput"
          v-model="name"
          :disabled="pending"
          placeholder="给这次练习起个名字"
          maxlength="128"
          required
          autocomplete="off"
        />
        <p v-if="edit.type === 'create'" class="notice">
          {{
            restart
              ? '新项目需要重新绑定应用。创建项目不会改动本机代码。'
              : '创建后场景和版本固定。你可以在同一项目下开展多次访谈。'
          }}
        </p>
      </template>
      <template v-else-if="edit.type === 'archive' || edit.type === 'restore'">
        <strong>{{ edit.project.name }}</strong>
        <p v-if="edit.type === 'archive'">
          归档后保留所有会话和消息，暂停新的访谈。可以随时从「已归档」中恢复项目。
        </p>
        <p v-else>恢复后项目会回到「进行中」。原场景版本可用时，即可继续访谈。</p>
      </template>
      <div v-if="problem" class="issue" role="alert">
        {{ problem.message }}
        <p v-if="uncertain">请重新读取项目，核对操作结果后再决定是否提交。</p>
      </div>
    </form>
    <template #footer>
      <div class="actions">
        <button class="btn" :disabled="pending" @click="open = false">取消</button>
        <button v-if="uncertain" class="btn primary" @click="$emit('refresh')">重新读取项目</button>
        <button v-else type="submit" form="edit-project" class="btn primary" :disabled="!canSave">
          <LoaderCircle v-if="pending" class="spin" :size="16" />{{
            pending ? '提交中…' : restart ? '创建重练项目' : verbs[edit.type]
          }}
        </button>
      </div>
    </template>
  </ElDialog>
</template>

<style scoped>
form {
  color: var(--text);
  line-height: 1.7;
}
fieldset {
  border: none;
  padding: 0;
  margin: 0 0 19px;
  min-width: 0;
}
.restart {
  margin-bottom: 16px;
  overflow-wrap: anywhere;
}
.restart p {
  margin-bottom: 8px;
}
legend,
.form-line label,
strong {
  color: var(--ink);
  font-weight: 600;
  padding: 0;
  overflow-wrap: anywhere;
}
strong {
  font-size: 16px;
  display: block;
  margin-bottom: 8px;
}
.scene-options {
  margin-top: 9px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  max-height: 32vh;
  overflow: auto;
}
.scene-options label {
  cursor: pointer;
  position: relative;
  background: var(--surface);
  border: 2px solid var(--border);
  border-radius: 11px;
  overflow: hidden;
}
.scene-options label:focus-within {
  outline: 2px dashed var(--ink);
  outline-offset: -4px;
}
.scene-options label.chosen {
  border-color: var(--primary);
  color: var(--primary-text);
  background: var(--primary-soft);
}
.scene-options input {
  position: absolute;
  opacity: 0;
  inset: 0;
  cursor: pointer;
  width: 100%;
  height: 100%;
  margin: 0;
}
.scene-options img {
  width: 100%;
  height: 74px;
  object-fit: cover;
}
.scene-options span {
  font-size: 13px;
  display: block;
  padding: 9px 7px;
  font-weight: 600;
  text-align: center;
  overflow-wrap: anywhere;
}
.scene-options .tick {
  position: absolute;
  top: 8px;
  right: 8px;
  padding: 3px;
  border-radius: 50%;
  background: var(--primary);
  color: white;
  box-shadow: 0 0 0 2px white;
  pointer-events: none;
  display: flex;
}
.form-line,
.actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
}
.form-line span,
.notice {
  font-size: 13px;
  color: var(--muted);
}
#project-name {
  background: var(--surface);
  color: var(--ink);
  border: 1px solid var(--border);
  width: 100%;
  padding: 11px 12px;
  border-radius: 9px;
  margin-top: 8px;
}
#project-name:focus {
  outline: 2px solid var(--primary);
  outline-offset: 1px;
}
.notice {
  margin-top: 9px;
}
.actions {
  justify-content: flex-end;
  flex-wrap: wrap;
}
.issue {
  margin-top: 14px;
  background: var(--warning-soft);
  color: var(--warning);
  padding: 10px;
  border-radius: 9px;
  overflow-wrap: anywhere;
}
@media (max-width: 450px) {
  .scene-options img {
    height: 53px;
  }
  .scene-options span {
    font-size: 12px;
  }
  .scene-options {
    gap: 8px;
  }
}
@media (max-width: 405px) {
  .scene-options {
    grid-template-columns: minmax(0, 1fr);
  }
  .scene-options label {
    display: flex;
    align-items: center;
    padding-right: 28px;
  }
  .scene-options img {
    width: 62px;
    height: 50px;
  }
  .scene-options .tick {
    right: 7px;
    top: calc(50% - 10px);
  }
  .scene-options span {
    text-align: left;
  }
}
</style>
