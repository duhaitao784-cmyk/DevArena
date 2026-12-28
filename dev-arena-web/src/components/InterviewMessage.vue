<script setup lang="ts">
import { computed } from 'vue'
import { Copy, LoaderCircle } from '@lucide/vue'
import { ElMessage } from 'element-plus'
import type { SavedMessage } from '../api/projects'
import { scenePresentation } from '../content'
import { localTime } from '../projects'
import PixelAvatar from './PixelAvatar.vue'

const props = defineProps<{
  scenarioId: string
  role: SavedMessage['role']
  content: string
  createdAt?: string
  streaming?: boolean
  status?: string
}>()
const mine = computed(() => props.role === 'USER')
const label = computed(() => (mine.value ? '我' : scenePresentation(props.scenarioId).person))
async function copy() {
  try {
    await navigator.clipboard.writeText(props.content)
    ElMessage.success('已复制消息')
  } catch {
    ElMessage.info('无法访问剪贴板，请选中消息正文手动复制。')
  }
}
</script>

<template>
  <article :class="{ mine }">
    <PixelAvatar :kind="mine ? undefined : scenarioId" />
    <div class="message">
      <div class="who">
        <strong>{{ label }}</strong>
        <time v-if="createdAt" :datetime="createdAt">{{ localTime(createdAt) }}</time>
        <span v-else-if="status">{{ status }}</span>
        <button
          v-if="content && !streaming"
          class="icon-btn"
          :aria-label="mine ? '复制提问' : '复制回答'"
          title="复制消息"
          @click="copy"
        >
          <Copy :size="14" />
        </button>
      </div>
      <p v-if="streaming && !content" class="thinking">
        <LoaderCircle class="spin" :size="15" />正在回答…
      </p>
      <p v-else>{{ content }}<span v-if="streaming" class="caret"></span></p>
    </div>
  </article>
</template>

<style scoped>
article,
.who,
.thinking {
  display: flex;
  gap: 9px;
}
article {
  align-items: flex-start;
  gap: 11px;
  padding-block: 9px;
}
.mine,
.mine .who {
  flex-direction: row-reverse;
}
.avatar {
  margin-top: 2px;
}
.message {
  max-width: min(83%, 41rem);
  min-width: 0;
}
.who {
  align-items: center;
  font-size: 12px;
  min-height: 26px;
  color: var(--muted);
  flex-wrap: wrap;
  gap: 6px;
}
strong {
  font-size: 13px;
  color: var(--ink);
  font-weight: 600;
}
.icon-btn {
  color: var(--muted);
  width: 26px;
  height: 26px;
  border-radius: 6px;
}
.icon-btn:hover {
  color: var(--primary-text);
  background: var(--primary-soft);
}
p {
  color: var(--ink);
  font-size: 15px;
  line-height: 1.75;
  background: var(--canvas);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  width: fit-content;
  max-width: 100%;
  padding: 11px 15px;
  border-radius: 3px 14px 14px 14px;
  margin-top: 4px;
}
.mine p {
  margin-left: auto;
  background: var(--primary-soft);
  border-radius: 14px 3px 14px 14px;
}
.thinking {
  align-items: center;
  color: var(--muted);
  font-size: 13px;
}
.caret {
  display: inline-block;
  height: 1em;
  width: 2px;
  margin-left: 3px;
  background: var(--primary-text);
  vertical-align: text-bottom;
}
@media (max-width: 600px) {
  article {
    gap: 7px;
  }
  .avatar {
    width: 28px;
    height: 28px;
  }
  .message {
    max-width: calc(100% - 36px);
  }
  p {
    padding: 9px 12px;
    font-size: 14px;
  }
  .who {
    font-size: 11px;
    gap: 5px;
  }
}
</style>
