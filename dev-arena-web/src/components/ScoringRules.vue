<script setup lang="ts">
import { ref } from 'vue'
import { ElDialog } from 'element-plus'
import { BookOpenText } from '@lucide/vue'
import { getScoringRules, type ProjectScore } from '../api/projectScore'
import { useResource } from '../composables/useResource'
import '../styles/acceptance.css'

const props = defineProps<{ score?: ProjectScore }>()
const visible = ref(false)
const {
  data: rules,
  problem,
  reload,
} = useResource(
  () => (visible.value ? { score: props.score } : undefined),
  (query, signal) => getScoringRules(query.score, signal),
)
</script>

<template>
  <button class="link-btn rules-link" aria-haspopup="dialog" @click="visible = true">
    <BookOpenText :size="16" />{{ score ? '评分规则 v' + score.rulesVersion : '查看评分规则' }}
  </button>
  <ElDialog
    v-model="visible"
    destroy-on-close
    class="arena-dialog acceptance-sheet scroll-dialog"
    title="项目评分规则"
    width="680px"
    align-center
  >
    <div v-if="problem" class="ac-alert" role="alert">
      <strong>无法核对评分规则 · {{ problem.code }}</strong>
      <p>{{ problem.message }}</p>
      <button v-if="problem.code !== 'RULES_MISMATCH'" class="link-btn" @click="reload">重试</button>
    </div>
    <p v-else-if="!rules" role="status">正在读取评分规则…</p>
    <div v-else class="rules" tabindex="0" role="region" aria-label="评分规则明细">
      <h3>规则 v{{ rules.version }} · 满分 {{ rules.maxScore }} 分</h3>
      <ul>
        <li v-for="(entry, i) in rules.policy" :key="i">{{ entry }}</li>
      </ul>
      <section v-for="area in rules.dimensions" :key="area.id">
        <h3>
          {{ area.title }}<span>{{ area.points }} 分</span>
        </h3>
        <dl v-for="item in area.rules" :key="item.id">
          <dt>{{ item.title }} · {{ item.points }} 分</dt>
          <dd>{{ item.description }}</dd>
        </dl>
      </section>
    </div>
    <template #footer>
      <button class="btn" @click="visible = false">关闭规则</button>
    </template>
  </ElDialog>
</template>

<style scoped>
.rules-link {
  font-size: 13px;
  min-height: 32px;
}
.rules {
  color: var(--text);
  font-size: 14px;
  line-height: 1.75;
  overflow-wrap: anywhere;
}
ul {
  margin: 8px 0 0;
  padding: 12px 15px 12px 31px;
  border-radius: 10px;
  background: var(--canvas);
}
li + li {
  margin-top: 4px;
}
h3 {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  color: var(--ink);
  font-size: 16px;
}
h3 span {
  color: var(--primary-text);
  white-space: nowrap;
}
section {
  padding: 16px 0;
}
section + section {
  border-top: 1px solid var(--line);
}
dt {
  font-weight: 600;
  color: var(--ink);
}
dl {
  margin: 10px 0 0;
}
dd {
  margin: 2px 0 0;
}
</style>
