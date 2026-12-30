<script setup lang="ts" generic="T extends string | number">
import { computed, ref, useId, watch } from 'vue'
import { autoUpdate, computePosition, flip, hide, offset, shift, size } from '@floating-ui/dom'
import { Check, ChevronDown } from '@lucide/vue'
import { useZIndex } from 'element-plus'

const props = defineProps<{
  id?: string
  label?: string
  listLabel?: string
  modelValue: T | undefined
  options: readonly { value: T; label: string }[]
  disabled?: boolean
  embedded?: boolean
  align?: 'start' | 'end'
}>()
const emit = defineEmits<{ 'update:modelValue': [value: T] }>()
const uid = useId()
const triggerId = computed(() => props.id ?? uid + '-trigger')
const listId = uid + '-list'
const anchor = ref<HTMLElement>()
const trigger = ref<HTMLButtonElement>()
const list = ref<HTMLUListElement>()
const { nextZIndex } = useZIndex()
const selected = computed(() => props.options.findIndex((item) => item.value === props.modelValue))
const current = computed(() => props.options[selected.value])
const disabled = computed(() => props.disabled || !props.options.length)
// 浏览选项不触发筛选或提交。按 Esc 可放弃当前高亮项。
const active = ref(-1)
const expanded = computed(() => active.value >= 0)

function close() {
  active.value = -1
}
function toggle() {
  if (expanded.value) return close()
  trigger.value?.focus({ preventScroll: true })
  active.value = Math.max(selected.value, 0)
}
function move(step: number) {
  if (!expanded.value) return toggle()
  highlight((active.value + step + props.options.length) % props.options.length)
}
function highlight(index: number) {
  active.value = index
  revealActive()
}
function choose(index: number) {
  const item = props.options[index]
  if (!item || disabled.value) return
  close()
  if (item.value !== props.modelValue) emit('update:modelValue', item.value)
}
function escape(event: KeyboardEvent) {
  if (!expanded.value) return
  // 在编辑窗口中，第一次 Esc 只收起菜单。
  event.stopPropagation()
  event.preventDefault()
  close()
}
function revealActive() {
  list.value?.children[active.value]?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}
watch([disabled, () => props.modelValue], close)
watch(
  () => props.options,
  () => {
    if (expanded.value) active.value = Math.max(selected.value, 0)
  },
)

// 菜单挂到 body，避免被滚动表单或卡片裁切。仅在展开期间监听位置变化。
watch(list, (menu, _, onCleanup) => {
  const reference = anchor.value
  if (!menu || !reference) return
  if (props.embedded) reference.scrollIntoView({ block: 'nearest', inline: 'nearest' })
  menu.style.zIndex = String(nextZIndex())
  const padding = 8
  const update = async () => {
    const { x, y, middlewareData } = await computePosition(reference, menu, {
      strategy: 'fixed',
      placement: props.align === 'end' ? 'bottom-end' : 'bottom-start',
      middleware: [
        offset(8),
        flip({ padding, crossAxis: false }),
        shift({ padding }),
        size({
          padding,
          apply({ availableHeight, rects }) {
            menu.style.width = Math.max(184, rects.reference.width) + 'px'
            menu.style.maxHeight = Math.min(432, Math.max(0, availableHeight)) + 'px'
          },
        }),
        hide(),
      ],
    })
    if (menu !== list.value) return
    if (middlewareData.hide?.referenceHidden) return close()
    const opening = menu.style.visibility !== 'visible'
    Object.assign(menu.style, { left: x + 'px', top: y + 'px', visibility: 'visible' })
    if (opening) revealActive()
  }
  onCleanup(autoUpdate(reference, menu, update))
})
</script>

<template>
  <div ref="anchor" class="arena-select" :class="{ embedded }">
    <button
      :id="triggerId"
      ref="trigger"
      type="button"
      role="combobox"
      class="select-trigger"
      :class="{ chosen: options[0]?.value === '' && selected > 0 }"
      :aria-label="label"
      :aria-expanded="expanded"
      :aria-controls="expanded ? listId : undefined"
      :aria-activedescendant="expanded ? listId + '-' + active : undefined"
      :value="modelValue"
      :disabled="disabled"
      @click="toggle"
      @blur="close"
      @keydown.down.prevent="move(1)"
      @keydown.up.prevent="move(-1)"
      @keydown.home.prevent="highlight(0)"
      @keydown.end.prevent="highlight(options.length - 1)"
      @keydown.enter.space.prevent="expanded ? choose(active) : toggle()"
      @keydown.esc="escape"
    >
      <slot name="prefix" />
      <span class="selection">{{ current?.label }}</span>
      <ChevronDown class="chevron" :size="15" aria-hidden="true" />
    </button>
    <Teleport to="body">
      <ul
        v-if="expanded"
        :id="listId"
        ref="list"
        class="select-options"
        role="listbox"
        :aria-labelledby="listLabel ? undefined : triggerId"
        :aria-label="listLabel"
        @mousedown.prevent
      >
        <li
          v-for="(item, index) in options"
          :id="listId + '-' + index"
          :key="item.value"
          role="option"
          :aria-selected="selected === index"
          :class="{ active: active === index }"
          @pointermove="active = index"
          @click="choose(index)"
        >
          <slot name="option" :item="item">{{ item.label }}</slot>
          <Check v-if="selected === index" class="check" :size="16" aria-hidden="true" />
        </li>
      </ul>
    </Teleport>
  </div>
</template>

<style scoped>
.arena-select {
  min-width: 0;
}
.select-trigger {
  display: flex;
  align-items: center;
  width: 100%;
  min-height: var(--select-height, 36px);
  padding: 0 10px;
  gap: 7px;
  border: 1px solid var(--border);
  border-radius: 10px;
  color: var(--text);
  background: var(--surface);
  text-align: left;
}
.selection {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.select-trigger:enabled[aria-expanded='false']:hover {
  background: var(--hover);
}
.select-trigger.chosen,
.select-trigger[aria-expanded='true'] {
  color: var(--primary-text);
}
.select-trigger:focus-visible,
.select-trigger[aria-expanded='true'] {
  outline: none;
  border-color: var(--accent);
  box-shadow: var(--focus-ring);
}
.select-trigger[aria-expanded='true'] {
  background: var(--primary-soft);
}
.chevron {
  transition: transform 0.16s;
}
[aria-expanded='true'] .chevron {
  transform: rotate(180deg);
}
.embedded {
  align-self: stretch;
  display: flex;
  align-items: center;
  scroll-margin-bottom: min(218px, 100dvh - var(--bar) - 60px);
}
.embedded .select-trigger {
  height: 42px;
  padding: 0 11px 0 12px;
  gap: 9px;
  border: 0;
  background: transparent;
  box-shadow: none;
}
.embedded .selection {
  min-width: 4em;
  text-align: center;
}
.embedded .select-trigger:focus-visible {
  background: var(--hover);
}
.embedded .select-trigger.chosen,
.embedded .select-trigger[aria-expanded='true'] {
  color: var(--primary-text);
  background: var(--primary-soft);
}
.select-options {
  position: fixed;
  top: 0;
  left: 0;
  visibility: hidden;
  max-width: calc(100vw - 16px);
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  grid-auto-rows: max-content;
  gap: 2px;
  padding: 6px;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scroll-padding: 6px;
  list-style: none;
  border: 1px solid var(--border);
  border-radius: 15px;
  background: var(--surface);
  color: var(--text);
  box-shadow:
    var(--elevated),
    0 12px 28px #22190912;
  animation: reveal 0.14s ease-out;
}
.select-options li {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 40px;
  padding: 8px 12px;
  line-height: 1.5;
  overflow-wrap: anywhere;
  border-radius: 9px;
  cursor: pointer;
  user-select: none;
}
.select-options .active {
  color: var(--ink);
  background: var(--hover);
}
.select-options [aria-selected='true'] {
  font-weight: 550;
  color: var(--primary-text);
  background: var(--primary-soft);
}
.select-options .check {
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
  .select-trigger {
    min-height: var(--select-height, 40px);
    padding-inline: 8px;
    gap: 5px;
  }
  .embedded .select-trigger {
    padding-inline: clamp(6px, 10vw - 26px, 10px);
    font-size: 13px;
  }
}
@media (max-width: 689px) and (min-height: 340px) {
  .select-options li {
    min-height: 44px;
  }
}
</style>
