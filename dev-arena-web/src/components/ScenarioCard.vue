<script setup lang="ts">
import { computed } from 'vue'
import { ArrowRight } from '@lucide/vue'
import type { Scenario } from '../api/catalog'
import { scenePresentation } from '../content'
import PixelAvatar from './PixelAvatar.vue'
import DifficultyTag from './DifficultyTag.vue'
import FavoriteButton from './FavoriteButton.vue'

const props = defineProps<{ scene: Scenario; list: boolean }>()
const presentation = computed(() => scenePresentation(props.scene.id))
</script>

<template>
  <article class="panel scenario-card" :class="{ horizontal: list }">
    <div class="cover">
      <img :src="presentation.cover" alt="" width="1942" height="809" />
    </div>
    <div class="card-body">
      <div class="card-heading">
        <h2>{{ scene.brief.name }}</h2>
        <DifficultyTag :level="scene.brief.difficulty" />
      </div>
      <p class="summary">{{ scene.brief.summary }}</p>
      <footer>
        <div class="contact">
          <PixelAvatar :kind="scene.id" />
          <span>{{ presentation.person }}</span>
          <span class="role">{{ presentation.role }}</span>
        </div>
        <RouterLink
          class="btn primary enter-scene"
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
.scenario-card {
  position: relative;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transition:
    box-shadow 0.2s ease,
    border-color 0.2s ease;
  min-width: 0;
}
.scenario-card:focus-within {
  border-color: var(--primary);
}
.cover {
  position: relative;
  overflow: hidden;
  background: var(--primary-soft);
  aspect-ratio: 2.4;
}
.cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.35s ease;
}
.scenario-card .favorite-button {
  position: absolute;
  top: 15px;
  right: 15px;
}
.card-body {
  display: flex;
  flex-direction: column;
  flex: 1;
  padding: 22px 23px 19px;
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
.card-heading h2 {
  font-weight: 650;
  font-size: 20px;
  line-height: 1.45;
  letter-spacing: -0.45px;
  overflow-wrap: anywhere;
}
.summary {
  margin: 8px 0 21px;
  color: var(--muted);
  font-size: 14px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
footer {
  gap: 10px;
  margin-top: auto;
  padding-top: 17px;
  border-top: 1px solid var(--line);
  justify-content: space-between;
}
.contact {
  gap: 9px;
  font-size: 13px;
  font-weight: 550;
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
  font-size: 13px;
  padding-inline: 15px;
  gap: 10px;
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
  .scenario-card:hover {
    box-shadow: var(--elevated);
    border-color: color-mix(in srgb, var(--primary) 20%, var(--line));
  }
  .scenario-card:has(.enter-scene:hover) .cover img {
    transform: scale(1.025);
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
  .card-heading h2 {
    font-size: 18px;
  }
  .summary {
    font-size: 13px;
    margin-bottom: 17px;
  }
  .scenario-card:not(.horizontal) .role {
    display: none;
  }
  .enter-scene {
    min-height: 36px;
  }
}
@media (max-width: 689px) {
  .scenario-card:not(.horizontal) .role {
    display: flex;
  }
  .cover {
    aspect-ratio: 2.3;
  }
  .scenario-card .favorite-button {
    top: 12px;
    right: 12px;
  }
}
@media (max-width: 380px) {
  .scenario-card .contact .role {
    display: none;
  }
  .card-heading {
    gap: 8px;
  }
  .card-body {
    padding: 15px;
  }
}
</style>
