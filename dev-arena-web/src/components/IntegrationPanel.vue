<script setup lang="ts">
import { computed, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { ElDialog, ElMessage } from 'element-plus'
import {
  Check,
  ChevronRight,
  CircleDashed,
  ExternalLink,
  LoaderCircle,
  Plug,
  RefreshCw,
  Unplug,
} from '@lucide/vue'
import { apiError, apiOrigin, type ApiError } from '../api/http'
import { updateConnection } from '../api/integration'
import type { Project } from '../api/projects'
import {
  capabilityLabel,
  connectionHint,
  connectionLabels,
  learnerAddress,
  type Connection,
  type Contract,
  type IntegrationAction,
} from '../integration'
import { duration, type Suite } from '../acceptance'
import { localTime, projectUnavailable } from '../projects'
import { bundledDemo, javaPractice, rebuildStarter, repository, starterGuide } from '../content'
import { windowPassed, caseIds } from '../practice'
import CopyCode from './CopyCode.vue'
const props = defineProps<{
  project: Project
  writable: boolean
  current?: Connection
  contract?: Contract
  suite?: Suite
  readError?: ApiError
  contractError?: ApiError
  disabled: boolean
}>()
const emit = defineEmits<{
  updated: [item: Connection]
  refresh: []
  reload: []
  working: [value: boolean]
  pause: [value: boolean]
}>()
const example = computed(() => ['study-room', 'tea-shop'].includes(props.project.scenarioId))
const bundled = computed(() => bundledDemo && example.value)
const starter = computed(() => javaPractice && props.project.scenarioId === 'study-room')
const appLabel = computed(() => (bundled.value && !starter.value ? '参考应用' : '学员应用'))
const defaultAddress = computed(() =>
  bundled.value && props.project.scenarioId === 'tea-shop'
    ? 'http://127.0.0.1:8082'
    : 'http://127.0.0.1:8081',
)
const command = computed(
  () =>
    'java ./dev-arena-examples/learner-app/LearnerApp.java' +
    (props.project.scenarioId === 'tea-shop' ? ' tea-shop' : ''),
)
const editing = ref(false),
  remove = ref(false),
  address = ref(defaultAddress.value)
const normalized = computed(() => learnerAddress(address.value))
const working = ref<IntegrationAction>()
const problem = shallowRef<ApiError>()
const needsCheck = computed(() => !!problem.value && problem.value.status !== 400)
const unavailable = computed(() => projectUnavailable(problem.value?.code))
const locked = computed(() => !!working.value || props.disabled || needsCheck.value)
const supported = computed(
  () => props.contract?.supportedCapabilities ?? props.current?.manifest?.capabilities ?? [],
)
const openapi = apiOrigin() + '/api/v1/scenarios/study-room/integration-contract/openapi'
watch(
  () => editing.value || needsCheck.value || remove.value,
  (value) => emit('pause', value),
)
let active = true
onBeforeUnmount(() => {
  active = false
})
function edit(on: boolean) {
  editing.value = on
  problem.value = undefined
  address.value = bundled.value ? defaultAddress.value : (props.current?.baseUrl ?? defaultAddress.value)
}
function reload() {
  problem.value = undefined
  emit('reload')
}
async function save(action: IntegrationAction) {
  const original = props.current
  if (!props.writable || !original || locked.value) return
  if (action === 'bind' && (!normalized.value || normalized.value === original.baseUrl)) return
  working.value = action
  problem.value = undefined
  emit('working', true)
  try {
    const result = await updateConnection(props.project, original, action, address.value)
    if (!active) return
    editing.value = false
    emit('updated', result)
    if (result.status !== 'FAILED')
      ElMessage.success(
        action === 'check'
          ? '已读取应用清单'
          : action === 'bind'
            ? '地址已保存，请检查连接'
            : '已解除绑定，历史验收报告仍可查看',
      )
  } catch (e) {
    if (active) problem.value = apiError(e)
  } finally {
    if (active) {
      working.value = undefined
      remove.value = false
      emit('working', false)
    }
  }
}
</script>
<template>
  <section class="panel integration" :aria-label="appLabel">
    <header class="ac-row">
      <h2><Plug :size="18" />{{ appLabel }}</h2>
      <span v-if="current" class="ac-tag" :class="current.status">{{
        connectionLabels[current.status]
      }}</span>
      <button
        class="icon-btn"
        aria-label="刷新接入信息"
        title="只读取保存的接入信息"
        :disabled="!!working || disabled || (!current && !readError)"
        @click="reload"
      >
        <RefreshCw :size="15" />
      </button>
    </header>
    <div v-if="readError" class="ac-alert" role="alert">
      {{ readError.message }} <button class="link-btn" @click="reload">重新读取</button>
    </div>
    <p v-else-if="!current" class="muted" role="status">正在读取接入信息…</p>
    <template v-else>
      <template v-if="current.baseUrl">
        <div class="endpoint">{{ current.baseUrl }}</div>
        <div class="info ac-row">
          <span>接入 v{{ current.version }}</span>
          <span v-if="current.manifest">应用 {{ current.manifest.applicationVersion }}</span>
          <span v-if="current.durationMs !== null">{{ duration(current.durationMs) }}</span>
        </div>
        <p v-if="current.checkedAt" class="muted small">
          上次检查 <time :datetime="current.checkedAt">{{ localTime(current.checkedAt) }}</time>
          <template v-if="current.manifest?.bookingWindow">
            · Java 自测 {{ windowPassed(current.manifest.bookingWindow) }} / {{ caseIds.length }}
          </template>
        </p>
        <div v-if="current.errorCode" class="ac-alert" role="status">
          <strong>{{ current.message }}</strong>
          <p>{{ current.errorCode }}</p>
          <p>{{ connectionHint(current.errorCode) }}</p>
        </div>
        <p v-else-if="current.status === 'UNCHECKED'" class="small muted">
          检查连接时，后端只会读取应用清单。
        </p>
      </template>
      <p v-else-if="starter" class="muted">绑定 Java 实战模板，再点「检查连接」。</p>
      <p v-else-if="bundled" class="muted">直接绑定内置应用，再点「检查连接」。</p>
      <p v-else class="muted">先在后端所在的电脑启动学员应用。绑定地址只保存配置，不会访问应用。</p>
      <template v-if="writable">
        <form v-if="!current.baseUrl || editing" @submit.prevent="save('bind')">
          <label for="learner-url">应用地址</label>
          <input
            id="learner-url"
            v-model="address"
            type="url"
            required
            autocomplete="off"
            spellcheck="false"
            :placeholder="defaultAddress"
            :readonly="locked || bundled"
            aria-describedby="address-hint"
          />
          <p id="address-hint" class="small" :class="normalized ? 'muted' : 'warning-text'">
            {{
              bundled
                ? '此地址只在容器内使用。'
                : !normalized
                  ? '仅支持本机 HTTP 地址，主机为 localhost 或 127.0.0.1，端口范围 1024 至 65535。'
                  : current.baseUrl
                    ? '更换地址将清空上次连接检查，历史报告仍可查看。'
                    : '默认允许端口 8081。其他端口需在后端配置。'
            }}
          </p>
          <div class="ac-row">
            <button
              type="submit"
              class="btn primary expand"
              :disabled="locked || !normalized || normalized === current.baseUrl"
            >
              <LoaderCircle v-if="working === 'bind'" class="spin" :size="16" /><Plug
                v-else
                :size="16"
              />{{ current.baseUrl ? '保存地址' : '绑定应用' }}
            </button>
            <button
              v-if="editing && current.baseUrl"
              type="button"
              class="btn"
              :disabled="locked"
              @click="edit(false)"
            >
              取消
            </button>
          </div>
        </form>
        <div v-else class="actions ac-row">
          <button
            class="btn expand"
            :class="{ primary: current.status !== 'CONNECTED' }"
            :disabled="locked || !contract"
            @click="save('check')"
          >
            <RefreshCw :size="15" :class="{ spin: working === 'check' }" />{{
              working === 'check' ? '检查中…' : '检查连接'
            }}
          </button>
          <button
            v-if="!bundled || current.baseUrl !== defaultAddress"
            class="link-btn"
            :disabled="locked"
            @click="edit(true)"
          >
            {{ bundled ? '改用内置应用' : '更换地址' }}
          </button>
          <button
            class="icon-btn"
            :disabled="locked"
            title="解除绑定"
            aria-label="解除绑定"
            @click="remove = true"
          >
            <Unplug :size="16" />
          </button>
        </div>
        <div v-if="problem" class="ac-alert" role="alert">
          <p>{{ problem.message }}（{{ problem.code }}）</p>
          <button v-if="unavailable" class="link-btn" @click="$emit('refresh')">刷新项目</button>
          <template v-else-if="needsCheck">
            <p>请先核对后端记录，再决定是否操作。</p>
            <button class="link-btn" @click="reload">回查接入信息</button>
          </template>
        </div>
      </template>
      <p v-else class="muted small">项目只读，可以回看接入信息和验收历史。</p>
      <div v-if="current.manifest" class="manifest">
        <h3>
          清单能力<span>协议 v{{ current.manifest.protocolVersion }}</span>
        </h3>
        <ul v-if="supported.length">
          <li
            v-for="action in supported"
            :key="action"
            :title="action"
            :class="{ full: suite && !suite.requiredCapabilities.includes(action) }"
          >
            <template v-if="current.manifest.capabilities.includes(action)"
              ><Check :size="15" />{{ capabilityLabel(action)
              }}<span class="sr-only">已声明</span></template
            >
            <template v-else
              ><CircleDashed :size="14" />{{ capabilityLabel(action)
              }}<span class="muted">未声明</span></template
            >
            <span v-if="suite && !suite.requiredCapabilities.includes(action)" class="muted">选填</span>
          </li>
        </ul>
        <p v-else class="small muted">应用未声明任何动作。</p>
      </div>
    </template>
    <div v-if="contractError" class="ac-alert" role="alert">
      无法核对本场景的接入协议。<button
        class="link-btn"
        :disabled="!!working || disabled"
        @click="reload"
      >
        重新读取协议
      </button>
    </div>
    <details v-if="contract" class="contract" :open="current?.status === 'UNBOUND'">
      <summary><ChevronRight :size="14" />{{ starter ? '接入说明与重建命令' : '接入说明' }}</summary>
      <template v-if="starter">
        <p>
          首次验收时，查看「超出预约窗口」的结果。修改 BookingWindow.java
          后，在仓库根目录重建应用，再点「检查连接」和「开始验收」。
        </p>
        <CopyCode class="example-command" label="复制重建命令" :value="rebuildStarter" />
        <p>重建会清空临时预约。请先核对本轮清理结果，验收历史会保留。</p>
      </template>
      <p v-else-if="bundled">
        {{
          project.scenarioId === 'tea-shop'
            ? '茶饮店示例支持核对应用清单。'
            : '自习室示例支持自动验收和三项故障演练。'
        }}
        要接入自己电脑上的应用，请按<a
          class="link-btn"
          :href="repository + '/blob/main/docs/local-demo.md'"
          target="_blank"
          rel="noreferrer"
          >本地演示指南</a
        >切换到开发环境。
      </p>
      <template v-else-if="example">
        <p>在仓库根目录用 JDK 17 或 21 启动示例</p>
        <CopyCode class="example-command" label="复制示例命令" :value="command" />
        <p v-if="project.scenarioId === 'study-room'">
          通知延迟演练默认回调后端 8080 端口。后端使用其他端口时，在 java 后加
          <code>"-Dlearner.notificationPort=18080"</code>，把 18080
          换成后端实际端口。重启示例后重新检查连接并验收。
        </p>
      </template>
      <p>{{ bundled ? '内置应用的清单接口' : '自己的应用需提供以下清单' }}</p>
      <code>GET {{ contract.manifestPath }}</code>
      <p>
        协议 v{{ contract.protocolVersion }} · {{ contract.scenarioId }} 第
        {{ contract.scenarioRevision }} 版
      </p>
      <div class="ac-row">
        <a
          v-if="contract.scenarioId === 'study-room'"
          class="link-btn"
          :href="starterGuide"
          target="_blank"
          rel="noreferrer"
          >Java 实战模板<ExternalLink :size="13"
        /></a>
        <a
          class="link-btn"
          :href="repository + '/blob/main/docs/integration.md'"
          target="_blank"
          rel="noreferrer"
          >清单示例<ExternalLink :size="13"
        /></a>
        <a
          v-if="contract.scenarioId === 'study-room'"
          class="link-btn"
          :href="openapi"
          download="study-room-v1.yaml"
          target="_blank"
          rel="noreferrer"
          >OpenAPI 文件<ExternalLink :size="13"
        /></a>
      </div>
    </details>
    <ElDialog
      v-if="remove && current"
      v-model="remove"
      title="解除绑定"
      class="arena-dialog acceptance-sheet"
      width="455px"
      align-center
      :close-on-click-modal="false"
      :show-close="!working"
      :close-on-press-escape="!working"
    >
      <p>
        确认解除当前项目与
        <strong>{{ current.baseUrl }}</strong>
        的绑定？上次连接检查将被清除，已有的验收报告、访谈和需求都会保留。
      </p>
      <template #footer
        ><div class="ac-row">
          <button class="btn" :disabled="!!working" @click="remove = false">取消</button>
          <button class="btn primary" :disabled="locked" @click="save('unbind')">确认解绑</button>
        </div></template
      >
    </ElDialog>
  </section>
</template>
<style scoped>
.integration {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
}
header .icon-btn {
  margin-left: auto;
}
.endpoint {
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}
.info {
  color: var(--muted);
  font-size: 13px;
  margin-block: -5px;
  column-gap: 14px;
}
form {
  display: grid;
  gap: 9px;
  grid-template-columns: minmax(0, 1fr);
}
label,
h3 {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
}
input {
  width: 100%;
  height: 40px;
}
.expand {
  flex: 1;
  min-width: 104px;
  padding-inline: 9px;
}
.actions {
  gap: 12px;
}
.actions .link-btn {
  font-size: 13px;
}
.manifest,
.contract {
  padding-top: 12px;
  border-top: 1px solid var(--line);
}
h3 {
  display: flex;
  justify-content: space-between;
}
h3 span {
  font-weight: 400;
  color: var(--muted);
}
ul {
  padding: 0;
  list-style: none;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(106px, 1fr));
  gap: 8px 10px;
  margin-top: 10px;
}
li {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 13px;
}
li svg {
  color: var(--success);
}
li.full {
  grid-column: 1/-1;
}
li svg.lucide-circle-dashed {
  color: var(--muted);
}
li span {
  font-size: 12px;
}
.contract {
  font-size: 13px;
  line-height: 1.6;
}
summary {
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 5px;
  color: var(--primary-text);
  font-weight: 550;
  min-height: 28px;
}
details[open] summary svg {
  transform: rotate(90deg);
}
.contract p {
  margin-block: 7px;
}
code,
.example-command {
  padding: 8px 10px;
  background: var(--canvas);
  border-radius: 7px;
  overflow-wrap: anywhere;
  font-size: 12px;
  white-space: pre-wrap;
}
code {
  display: block;
}
.contract .ac-row {
  gap: 16px;
}
</style>
