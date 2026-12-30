<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight } from '@lucide/vue'
import type { Scenario } from '../api/catalog'
import { scenePresentation, javaPractice } from '../content'
import PixelAvatar from './PixelAvatar.vue'
import DifficultyTag from './DifficultyTag.vue'
import FavoriteButton from './FavoriteButton.vue'

const props = defineProps<{ scene: Scenario; list: boolean }>()
const presentation = computed(() => scenePresentation(props.scene.id))
</script>

<template>
  <article class="panel scenario-card" :class="{ horizontal: list }">
    <div class="cover">
      <img :src="presentation.cover" alt="" width="1430" height="550" />
    </div>
    <div class="card-body">
      <div class="card-heading">
        <h3>{{ scene.brief.name }}</h3>
        <DifficultyTag :level="scene.brief.difficulty" />
      </div>
      <p class="summary">{{ scene.brief.summary }}</p>
      <p v-if="scene.id === 'study-room'" class="capabilities">
        {{ javaPractice ? 'Java 修复练习 · ' : '' }}自动验收 · 故障演练
      </p>
      <p v-else-if="scene.id === 'tea-shop'" class="capabilities">需求访谈 · 应用清单检查</p>
      <footer>
        <div class="contact">
          <PixelAvatar :kind="scene.id" />
          <span>{{ presentation.person }}</span>
          <span class="role">{{ presentation.role }}</span>
        </div>
        <RouterLink
          class="enter-scene"
          :to="{ name: 'detail', params: { id: scene.id } }"
          :aria-label="'进入场景 · ' + scene.brief.name"
        >
          进入场景 <ArrowRight :size="16" />
        </RouterLink>
      </footer>
    </div>
    <FavoriteButton :scene="scene" />
  </article>
</template>

<style scoped>
.capabilities {
  font-size: 13px;
  line-height: 1.6;
  color: var(--primary-text);
  margin: 6px 0 16px;
}
.card-body .summary:has(+ .capabilities) {
  margin-bottom: 0;
}
.scenario-card {
  position: relative;
  container-type: inline-size;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transition:
    box-shadow 0.2s ease,
    border-color 0.2s ease;
  min-width: 0;
  border-color: var(--border);
}
.scenario-card:focus-within {
  border-color: var(--accent);
}
.cover {
  position: relative;
  overflow: hidden;
  background: var(--primary-soft);
  aspect-ratio: 2.6;
}
.cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s ease;
}
.dark .cover img {
  filter: brightness(0.85);
}
.scenario-card .favorite-button {
  position: absolute;
  top: 13px;
  right: 13px;
}
.card-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  padding: 20px 22px 17px;
  min-width: 0;
}
.card-heading,
.contact,
footer {
  display: flex;
  align-items: center;
}
.card-heading {
  flex-wrap: wrap;
  gap: 11px;
}
.card-heading h3 {
  font-weight: 600;
  font-size: 19px;
  line-height: 1.45;
  letter-spacing: -0.45px;
  overflow-wrap: anywhere;
}
.summary {
  margin: 7px 0 19px;
  color: var(--muted);
  font-size: 14px;
  line-height: 1.7;
  text-wrap: pretty;
  overflow-wrap: anywhere;
}
footer {
  gap: 10px;
  margin-top: auto;
  padding-top: 14px;
  border-top: 1px solid var(--line);
  justify-content: space-between;
}
.contact {
  gap: 9px;
  font-size: 13px;
  font-weight: 500;
}
.contact .avatar {
  width: 30px;
  height: 30px;
}
.role {
  color: var(--muted);
  font-weight: 400;
  display: flex;
  align-items: center;
}
.role::before {
  content: '';
  margin-right: 9px;
  width: 3px;
  height: 3px;
  border-radius: 100%;
  background: var(--subtle);
}
.enter-scene {
  display: inline-flex;
  align-items: center;
  min-height: 32px;
  gap: 7px;
  color: var(--primary-text);
  font-size: 14px;
  font-weight: 500;
  white-space: nowrap;
}
.enter-scene::before {
  content: '';
  position: absolute;
  inset: 0;
}
.enter-scene svg {
  transition: transform 0.16s;
}
@media (hover: hover) {
  .scenario-card:has(.enter-scene:hover) {
    box-shadow: var(--elevated);
    border-color: color-mix(in srgb, var(--accent) 44%, var(--border));
  }
  .scenario-card:has(.enter-scene:hover) .cover img {
    transform: scale(1.02);
  }
  .enter-scene:hover svg {
    transform: translateX(2px);
  }
}
@media (min-width: 690px) {
  .horizontal {
    flex-direction: row;
  }
  .horizontal .cover {
    width: 33%;
    aspect-ratio: auto;
  }
  .horizontal .cover img {
    position: absolute;
    inset: 0;
  }
  .horizontal .favorite-button {
    top: 14px;
    left: 14px;
    right: auto;
  }
}
@media (max-width: 1100px) {
  .card-body {
    padding: 18px;
  }
  .card-heading h3 {
    font-size: 18px;
  }
  .summary {
    font-size: 13px;
    margin-bottom: 17px;
  }
  .enter-scene {
    min-height: 36px;
  }
}
@media (max-width: 689px) {
  .horizontal .cover {
    display: none;
  }
  .horizontal .card-heading {
    padding-right: 34px;
  }
  .horizontal .favorite-button {
    background: var(--canvas);
    color: var(--muted);
    box-shadow: none;
  }
  .horizontal .favorite-button.saved {
    color: var(--primary-text);
    background: var(--primary-soft);
  }
  .scenario-card .favorite-button {
    top: 12px;
    right: 12px;
  }
}
@container (max-width: 310px) {
  .role {
    display: none;
  }
  .horizontal .card-heading h3 {
    font-size: 16px;
  }
  .card-heading {
    gap: 8px;
  }
  .card-body {
    padding: 15px;
  }
}
</style>
