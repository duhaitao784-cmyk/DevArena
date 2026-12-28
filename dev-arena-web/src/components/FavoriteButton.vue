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
  width: 35px;
  height: 35px;
  border-radius: 10px;
  background: #fffffff2;
  color: #39425c;
  box-shadow: 0 2px 9px #1722461f;
}
.favorite-button:hover {
  background: #fff;
  color: #bd6e0c;
}
.favorite-button.saved {
  color: #f5a318;
  background: #fff9ea;
}
.favorite-button:focus-visible {
  outline-color: #ffc94e;
}
</style>
