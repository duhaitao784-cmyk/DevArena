<script setup lang="ts">
import { computed, nextTick, ref, useId, watch } from 'vue'
import { Check, ChevronDown, SlidersHorizontal } from '@lucide/vue'
import { difficulties, type Difficulty } from '../api/catalog'
import DifficultyTag from './DifficultyTag.vue'

type Level = Difficulty | ''
const value = defineModel<Level>({ required: true })
const levels: Level[] = ['', ...(Object.keys(difficulties) as Difficulty[])]
const listId = useId()
const trigger = ref<HTMLButtonElement>()
const list = ref<HTMLUListElement>()
// 浏览选项时保留原有筛选，确认后才更新列表和地址栏。
const active = ref(-1)
const expanded = computed(() => active.value >= 0)

function toggle() {
  trigger.value?.focus({ preventScroll: true })
  active.value = expanded.value ? -1 : levels.indexOf(value.value)
}

function move(step: number) {
  active.value = expanded.value
    ? (active.value + step + levels.length) % levels.length
    : levels.indexOf(value.value)
}

function select(level: Level) {
  value.value = level
  active.value = -1
}

function confirmSelection() {
  const level = levels[active.value]
  if (level === undefined) toggle()
  else select(level)
}

watch(expanded, async (open) => {
  if (!open) return
  await nextTick()
  list.value?.scrollIntoView({ block: 'nearest' })
})
</script>

<template>
  <div class="level-filter">
    <button
      ref="trigger"
      type="button"
      class="level-trigger"
      :class="{ chosen: value }"
      role="combobox"
      aria-label="按难度筛选"
      :aria-expanded="expanded"
      :aria-controls="listId"
      :aria-activedescendant="expanded ? listId + '-' + active : undefined"
      @click="toggle"
      @blur="active = -1"
      @keydown.down.prevent="move(1)"
      @keydown.up.prevent="move(-1)"
      @keydown.home.prevent="active = 0"
      @keydown.end.prevent="active = levels.length - 1"
      @keydown.enter.space.prevent="confirmSelection"
      @keydown.esc="active = -1"
    >
      <SlidersHorizontal class="sliders" :size="16" aria-hidden="true" />
      <span>{{ value ? difficulties[value] : '全部难度' }}</span>
      <ChevronDown class="chevron" :size="15" aria-hidden="true" />
    </button>
    <ul
      v-show="expanded"
      :id="listId"
      ref="list"
      class="level-options"
      role="listbox"
      aria-label="难度"
      @mousedown.prevent
      @pointerleave="expanded && (active = levels.indexOf(value))"
    >
      <li
        v-for="(level, index) in levels"
        :id="listId + '-' + index"
        :key="level"
        role="option"
        :aria-selected="value === level"
        :class="{ active: active === index }"
        @pointermove="active = index"
        @click="select(level)"
      >
        <DifficultyTag v-if="level" :level="level" plain />
        <template v-else><SlidersHorizontal :size="16" aria-hidden="true" />全部难度</template>
        <Check v-if="value === level" class="check" :size="16" aria-hidden="true" />
      </li>
    </ul>
  </div>
</template>

<style scoped>
.level-filter {
  position: relative;
  flex: none;
  margin-left: 26px;
  color: var(--text);
}
.level-filter::before {
  content: '';
  position: absolute;
  top: 10px;
  left: -8px;
  height: 22px;
  border-left: 1px solid var(--line);
}
.level-trigger {
  display: flex;
  align-items: center;
  gap: 9px;
  height: 42px;
  padding: 0 11px 0 12px;
  border-radius: 10px;
}
.level-trigger span {
  min-width: 4em;
}
.level-trigger:hover,
.level-trigger:focus-visible {
  background: var(--hover);
  outline: none;
}
.level-trigger.chosen,
.level-trigger[aria-expanded='true'] {
  color: var(--primary-text);
  background: var(--primary-soft);
}
.chevron {
  transition: transform 0.16s;
}
[aria-expanded='true'] .chevron {
  transform: rotate(180deg);
}
.level-options {
  position: absolute;
  z-index: 5;
  top: calc(100% + 19px);
  right: -10px;
  width: 184px;
  display: grid;
  gap: 2px;
  padding: 6px;
  list-style: none;
  border: 1px solid var(--border);
  border-radius: 15px;
  background: var(--surface);
  box-shadow:
    var(--elevated),
    0 12px 28px #22190912;
  scroll-margin-block: 10px;
  animation: reveal 0.14s ease-out;
}
.level-options li {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 40px;
  padding: 0 12px;
  border-radius: 9px;
  cursor: pointer;
  user-select: none;
}
.level-options .active {
  color: var(--ink);
  background: var(--hover);
}
.level-options [aria-selected='true'] {
  font-weight: 550;
  color: var(--primary-text);
  background: var(--primary-soft);
}
.level-options .check {
  margin-left: auto;
  stroke-width: 2.3;
}
@keyframes reveal {
  from {
    opacity: 0;
    transform: translateY(-4px);
  }
}
@media (max-width: 689px) {
  .level-filter {
    margin-left: 10px;
  }
  .level-filter::before {
    left: -3px;
  }
  .sliders {
    display: none;
  }
  .level-trigger {
    padding-inline: clamp(6px, 10vw - 26px, 10px);
    gap: 5px;
    font-size: 13px;
  }
  .level-options {
    top: calc(100% + 14px);
    right: -6px;
  }
}
@media (max-width: 689px) and (min-height: 340px) {
  .level-options li {
    min-height: 44px;
  }
}
</style>
