<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight, ListOrdered, Target } from '@lucide/vue'
import { metricOf, type Feedback } from '../api/projectFeedback'
import { practiceLink } from '../projectFeedback'
import type { ReviewVisit } from '../projectReview'
const props = defineProps<{
  feedback: Pick<Feedback, 'assessment' | 'nextSteps'>
  temporary?: boolean
  caption?: string
}>()
const emit = defineEmits<{ visit: [target: ReviewVisit]; overview: [] }>()
const steps = computed(() =>
  props.feedback.nextSteps.map((step) => ({
    ...step,
    title: metricOf(props.feedback.assessment, step.metric).title,
    link: practiceLink(props.feedback, step.metric),
  })),
)
function open({ to }: ReturnType<typeof practiceLink>) {
  if (to.view === 'overview') emit('overview')
  else emit('visit', to)
}
</script>
<template>
  <section aria-label="改进建议">
    <h3>
      <ListOrdered :size="18" />下一步练习<span class="muted">{{ caption ?? '按优先级排列' }}</span>
    </h3>
    <ol>
      <li v-for="step in steps" :key="step.metric">
        <span class="ordinal">{{ step.priority }}</span>
        <div>
          <div class="ac-row">
            <h4>{{ step.goal }}</h4>
            <span class="topic">{{ step.title }}</span>
          </div>
          <p class="action">{{ step.action }}</p>
          <p class="verify">
            <Target :size="15" /><span><b>如何验证</b>{{ step.verify }}</span>
          </p>
          <div class="proof">
            <span>依据 · {{ step.evidence }}</span>
            <button v-if="!temporary" class="link-btn" @click="open(step.link)">
              {{ step.link.label }}<ArrowRight :size="14" />
            </button>
          </div>
        </div>
      </li>
    </ol>
  </section>
</template>
<style scoped>
h3,
.verify {
  display: flex;
  align-items: center;
  gap: 8px;
}
h3 {
  font-size: 16px;
  flex-wrap: wrap;
}
h3 span,
.topic,
.proof {
  font-size: 12px;
  color: var(--muted);
  font-weight: 400;
}
h3 svg {
  color: var(--primary-text);
}
h4 {
  font-size: 15px;
  color: var(--ink);
  margin: 0;
}

ol {
  margin: 0;
  padding: 0;
  list-style: none;
}
li {
  display: grid;
  grid-template-columns: 26px minmax(0, 1fr);
  gap: 12px;
  padding: 14px 0;
}
li + li {
  border-top: 1px solid var(--line);
}
.ordinal {
  border-radius: 8px;
  height: 26px;
  display: grid;
  place-items: center;
  background: var(--primary-soft);
  color: var(--primary-text);
  font-size: 14px;
  font-weight: 700;
}
li:first-child .ordinal {
  color: white;
  background: var(--primary);
}
.topic {
  padding: 0 7px;
  border-radius: 5px;
  background: var(--canvas);
}
.action {
  margin: 5px 0;
}
.verify {
  align-items: flex-start;
  font-size: 13px;
  gap: 6px;
}
.verify svg {
  color: var(--success);
  margin-top: 4px;
  flex: none;
}
.verify b {
  color: var(--success);
  margin-right: 7px;
}

.proof {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 0 8px;
  margin-top: 7px;
}
.proof span {
  flex: 1 1 170px;
}
@media (max-width: 600px) {
  li {
    grid-template-columns: 22px minmax(0, 1fr);
    gap: 9px;
  }
  .ordinal {
    height: 23px;
    font-size: 13px;
  }
  li .ac-row {
    gap: 2px 6px;
  }

  .proof span {
    flex-basis: 100%;
  }
}
</style>
