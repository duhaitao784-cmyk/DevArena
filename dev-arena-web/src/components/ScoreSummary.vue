<script setup lang="ts">
import { computed } from 'vue'
import { CircleAlert, ChevronDown, Gauge, ShieldQuestion } from '@lucide/vue'
import type { ProjectScore } from '../api/projectScore'
import { displayPoints as show, scoreLabels } from '../projectScore'
import ScoreMeter from './ScoreMeter.vue'
import ScoringRules from './ScoringRules.vue'

const props = defineProps<{ result: ProjectScore }>()
const p = computed(() => props.result.points)
const breakdown = { earned: '已得', lost: '失分', pending: '待评', excluded: '未计入' } as const
const message = computed(() => {
  const { status, verification: v } = props.result
  switch (status) {
    case 'SCORED':
      return '全部适用指标均有结论，已折算为百分制。'
    case 'PARTIAL':
      return '仍有待评事项。区间上限按待评项全部通过计算。'
    case 'REVIEW_REQUIRED':
      return '本轮仍有清理疑点。请先核对原始回执及实际预约，暂不公布分数或区间。'
    case 'NO_EVIDENCE':
      return '先完成一轮甲方访谈，积累项目记录后再查看评分。'
    case 'UNSUPPORTED':
      return v.state === 'NO_SUITE'
        ? '本场景暂无验收套件，可查看已有的需求与变更记录。'
        : v.state === 'SCENARIO_UNAVAILABLE'
          ? '项目原场景版本不可用，可回查已保存的记录。'
          : '本场景缺少演练目录，可查看其余维度的记录。'
  }
})
const upper = computed(
  () => (Math.round(p.value.earned * 100) + Math.round(p.value.pending * 100)) / 100,
)
</script>
<template>
  <section class="panel result" aria-label="项目评分结果">
    <div class="headline" :class="{ withheld: result.score === null && !result.range }">
      <h2>
        <CircleAlert v-if="result.status === 'REVIEW_REQUIRED'" :size="19" />
        <ShieldQuestion v-else-if="result.status === 'UNSUPPORTED'" :size="19" />
        <Gauge v-else :size="19" />{{ scoreLabels[result.status] }}
      </h2>
      <p class="value" v-if="result.score !== null">
        <strong>{{ show(result.score) }}</strong> <span>/ 100 分</span>
      </p>
      <p class="value" v-else-if="result.range">
        <strong
          >{{ show(result.range.minimum) }}<span class="dash" aria-hidden="true"> – </span
          ><span class="sr-only">至</span>{{ show(result.range.maximum) }}</strong
        >
        <span>分</span>
      </p>
      <p class="explain">{{ message }}</p>
    </div>
    <div class="distribution">
      <div class="ac-row heading">
        <h3>适用分值 {{ p.applicable }} / {{ p.weight }}</h3>
        <ScoringRules :score="result" />
      </div>
      <ScoreMeter :points="p" />
      <dl>
        <div v-for="(label, key) in breakdown" :key="key">
          <dt><i :style="{ background: 'var(--score-' + key + ')' }"></i>{{ label }}</dt>
          <dd>{{ show(p[key]) }}</dd>
        </div>
      </dl>
      <details>
        <summary><ChevronDown :size="14" />查看折算说明</summary>
        <p v-if="result.dimensions.some((area) => area.id === 'CHANGES' && !area.points.applicable)">
          还没有变更申请，变更管理的权重不计入适用分值。
        </p>
        <p v-if="result.score !== null">
          正式得分按 {{ show(p.earned) }} ÷ {{ p.applicable }} × 100 折算，得到
          {{ show(result.score) }} 分。
        </p>
        <template v-else-if="result.range">
          <p>
            下限按已得分折算，{{ show(p.earned) }} ÷ {{ p.applicable }} × 100，得到
            {{ show(result.range.minimum) }} 分。
          </p>
          <p>
            上限按已得分加待评分折算，{{ show(upper) }} ÷ {{ p.applicable }} × 100，得到
            {{ show(result.range.maximum) }} 分。
          </p>
          <p>是否还有待评事项以原始数量为准。即使分值四舍五入为零，也可能还需要核对。</p>
        </template>
        <p v-else>这里只列出各项的原始分值。当前项目不计算百分制成绩。</p>
        <p>评分只反映已保存的处理进度和验证结果。需求变更、验收或重新演练后，请刷新评分。</p>
      </details>
    </div>
  </section>
</template>
<style scoped>
.result.panel {
  display: grid;
  grid-template-columns: minmax(276px, 36%) minmax(0, 1fr);
  padding: 0;
  overflow: hidden;
}
.headline,
.distribution {
  padding: 18px 24px;
}
.headline {
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 10px;
  background: linear-gradient(110deg, var(--primary-soft), var(--surface));
}
.headline h2 {
  color: var(--primary-text);
}
.headline.withheld h2 {
  font-size: 20px;
  color: var(--ink);
}
.value {
  display: flex;
  gap: 9px;
  align-items: baseline;
  color: var(--muted);
  font-size: 15px;
  flex-wrap: wrap;
}
.value strong {
  white-space: nowrap;
  font-size: clamp(32px, 3vw, 40px);
  color: var(--ink);
  letter-spacing: -0.04em;
  line-height: 1.15;
}
.dash {
  color: var(--primary-text);
  font-weight: 500;
}
.explain,
details {
  font-size: 13px;
  color: var(--text);
  line-height: 1.7;
}
.heading {
  justify-content: space-between;
}
.distribution {
  --meter-height: 10px;
}
.score-meter {
  margin: 10px 0 12px;
}
dl {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 6px;
}
dt {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--muted);
  font-size: 13px;
}
i {
  width: 8px;
  height: 8px;
  border-radius: 3px;
}
dd {
  font-size: 19px;
  font-weight: 650;
  color: var(--ink);
  margin: 3px 0 0;
}
details {
  margin-top: 7px;
}
summary {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 26px;
  cursor: pointer;
  color: var(--primary-text);
  font-weight: 550;
}
details[open] summary svg {
  transform: rotate(180deg);
}
details p {
  margin-top: 5px;
}
@media (max-width: 930px) {
  .result.panel {
    grid-template-columns: minmax(0, 1fr);
  }
  .headline,
  .distribution {
    padding: 16px 18px;
  }
  .headline {
    gap: 6px;
  }
}
@media (max-width: 500px) {
  .headline,
  .distribution {
    padding: 14px;
  }
  dd {
    font-size: 17px;
  }
  dt {
    font-size: 12px;
    gap: 4px;
  }
}
</style>
