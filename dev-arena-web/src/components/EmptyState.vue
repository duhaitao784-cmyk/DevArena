<script setup lang="ts">
import { Inbox } from '@lucide/vue'
defineProps<{ title: string; description: string; page?: boolean }>()
</script>

<template>
  <section class="panel empty-state" role="status">
    <span class="empty-icon"
      ><slot name="icon"><Inbox :size="28" /></slot
    ></span>
    <component :is="page ? 'h1' : 'h2'">{{ title }}</component>
    <p>{{ description }}</p>
    <slot />
  </section>
</template>

<style scoped>
.empty-state {
  min-height: 280px;
  padding: 42px 24px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
}
.empty-icon {
  width: 54px;
  height: 54px;
  background: var(--primary-soft);
  border-radius: 17px;
  display: grid;
  place-items: center;
  color: var(--primary-text);
}
.empty-state :is(h1, h2) {
  font-size: 18px;
  margin-top: 18px;
}
.empty-state p {
  max-width: 460px;
  margin: 9px 0 22px;
  color: var(--muted);
  line-height: 1.75;
  overflow-wrap: anywhere;
}
</style>
