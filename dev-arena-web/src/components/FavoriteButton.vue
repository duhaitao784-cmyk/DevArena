<script setup lang="ts">
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import { Star } from '@lucide/vue'
import { usePreferences } from '../stores/preferences'
import type { Scenario } from '../api/catalog'

const props = defineProps<{ scene: Scenario }>()
const prefs = usePreferences()
const favorite = computed(() => prefs.favorites.includes(props.scene.id))
const action = computed(() => (favorite.value ? '取消收藏' : '收藏'))

function toggle() {
  const saved = prefs.toggleFavorite(props.scene.id)
  ElMessage.closeAll()
  ElMessage({ message: saved ? '已加入我的收藏' : '已取消收藏', duration: 1450, type: 'success' })
}
</script>

<template>
  <button
    class="favorite-button"
    :class="{ saved: favorite }"
    :aria-pressed="favorite"
    :aria-label="action + scene.brief.name"
    :title="action"
    @click="toggle"
  >
    <Star :size="18" :fill="favorite ? 'currentColor' : 'none'" />
  </button>
</template>

<style scoped>
.favorite-button {
  display: grid;
  place-items: center;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: #fffdf7ed;
  color: #39362e;
  box-shadow: 0 1px 5px #34251624;
}
.favorite-button:hover {
  background: #fff;
  color: #a44425;
}
.favorite-button.saved {
  color: #b34b2b;
  background: #fff5ea;
}
.favorite-button:focus-visible {
  outline-color: #2c2b26;
  box-shadow: 0 0 0 3px white;
}
</style>
