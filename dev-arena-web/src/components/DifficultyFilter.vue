<script setup lang="ts">
import { SlidersHorizontal } from '@lucide/vue'
import { difficulties, type Difficulty } from '../api/catalog'
import { filterOptions } from '../selectOptions'
import ArenaSelect from './ArenaSelect.vue'
import DifficultyTag from './DifficultyTag.vue'

const value = defineModel<Difficulty | ''>({ required: true })
const options = filterOptions('全部难度', difficulties)
</script>

<template>
  <ArenaSelect
    v-model="value"
    class="level-filter"
    label="按难度筛选"
    list-label="难度"
    :options="options"
    embedded
    align="end"
  >
    <template #prefix><SlidersHorizontal class="sliders" :size="16" aria-hidden="true" /></template>
    <template #option="{ item }">
      <DifficultyTag v-if="item.value" :level="item.value" plain />
      <template v-else><SlidersHorizontal :size="16" aria-hidden="true" />{{ item.label }}</template>
    </template>
  </ArenaSelect>
</template>

<style scoped>
.level-filter {
  position: relative;
  flex: none;
  margin-left: 26px;
  padding-right: 9px;
}
.level-filter::before {
  content: '';
  position: absolute;
  left: -8px;
  height: 22px;
  border-left: 1px solid var(--line);
}
@media (max-width: 689px) {
  .level-filter {
    margin-left: 10px;
    padding-right: 5px;
  }
  .level-filter::before {
    left: -3px;
  }
  .sliders {
    display: none;
  }
}
</style>
