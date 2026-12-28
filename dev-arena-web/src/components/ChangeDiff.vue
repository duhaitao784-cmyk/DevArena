<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight } from '@lucide/vue'
import { fieldNames, fieldText, highlightChange, type Difference } from '../changes'
const props = defineProps<{ rows: Difference[]; from: string; to: string }>()
const fields = computed(() =>
  props.rows.map((row) => {
    const before = fieldText(row.field, row.before)
    const after = fieldText(row.field, row.after)
    return {
      name: fieldNames[row.field],
      ...highlightChange(before, after),
    }
  }),
)
</script>
<template>
  <div v-if="fields.length" class="diff" role="group" aria-label="字段差异">
    <div class="head">
      <span>{{ from }}</span><ArrowRight :size="15" /><span>{{ to }}</span>
    </div>
    <section v-for="field in fields" :key="field.name" class="field">
      <div class="label">{{ field.name }}</div>
      <div class="pair">
        <p class="before">
          <span>{{ from }}</span><template v-for="(piece, index) in field.left" :key="index"
            ><del v-if="piece.changed">{{ piece.text }}</del
            ><template v-else>{{ piece.text }}</template></template
          >
        </p>
        <p class="after">
          <span>{{ to }}</span><template v-for="(piece, index) in field.right" :key="index"
            ><ins v-if="piece.changed">{{ piece.text }}</ins
            ><template v-else>{{ piece.text }}</template></template
          >
        </p>
      </div>
    </section>
  </div>
  <p v-else class="page-message">两个版本的标题、描述、类型和状态相同。</p>
</template>
<style scoped>
.diff {
  border: 1px solid var(--border);
  border-radius: 12px;
  overflow: hidden;
  background: var(--surface);
}
.head,
.pair {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  position: relative;
}
.head {
  background: var(--canvas);
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  border-bottom: 1px solid var(--line);
}
.head span {
  padding: 11px 16px;
}
.head svg {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  color: var(--muted);
}
.head span:last-child,
.after span {
  color: var(--primary-text);
}
.field + .field {
  border-top: 1px solid var(--line);
}
.label {
  font-size: 12px;
  font-weight: 550;
  color: var(--muted);
  margin: 12px 16px 4px;
}
p {
  padding: 0 16px 14px;
  white-space: pre-wrap;
  line-height: 1.75;
  overflow-wrap: anywhere;
  color: var(--ink);
  font-size: 14px;
}
p span {
  display: none;
}
.before {
  border-right: 1px solid var(--line);
  color: var(--text);
}
del,
ins {
  border-radius: 3px;
  padding-block: 2px;
  text-decoration: none;
  font-weight: 550;
}
del {
  background: var(--warning-soft);
  color: var(--warning);
}
ins {
  background: var(--success-soft);
  color: var(--success);
}
@media (max-width: 620px) {
  .head {
    display: none;
  }
  .pair {
    display: block;
  }
  .before {
    border-right: 0;
  }
  p {
    padding: 0 12px 12px;
  }
  .label {
    margin: 10px 12px 5px;
    color: var(--ink);
    font-weight: 600;
    font-size: 14px;
  }
  p span {
    display: block;
    font-size: 12px;
    font-weight: 550;
    color: var(--muted);
  }
}
</style>
