<script setup lang="ts">
defineProps<{ kind?: string }>()
</script>

<template>
  <svg viewBox="0 0 24 24" class="avatar" aria-hidden="true" shape-rendering="crispEdges">
    <rect
      width="24"
      height="24"
      :fill="kind === 'tea-shop' ? '#ffe3bd' : kind ? '#dee9ff' : '#ddd9ff'"
    />
    <g v-if="kind === 'tea-shop'">
      <path fill="#633834" d="M6 5h2V3h8v1h2v2h2v5h1v7h-2v3H4V10h1V7h1z" />
      <path fill="#238679" d="M4 24v-3h2v-2h4v-3h4v3h4v2h2v3z" />
      <path fill="#fff5de" d="M8 19h2v2h4v-2h2v5H8z" />
      <path fill="#e89268" d="M10 16h4v4h-4z" />
      <path fill="#ffd0a0" d="M6 10h12v3h1v2h-2v2h-2v1H9v-1H7v-2H5v-2h1z" />
      <path fill="#7a4432" d="M6 8h12v6h-1v-3h-3v-1h-2V9h-1v2H8v1H6z" />
      <path fill="#167465" d="M3 8h3V5h2V4h8v1h2v2h1v2H3z" />
      <path fill="#32b794" d="M7 7V5h2V4h6v1h2v2z" />
      <path fill="#ffdd8e" d="M10 5h2v2h-2z" />
      <path fill="#492e36" d="M8 12h2v2H8zm6 0h2v2h-2zm-3 4h2v1h-2z" />
      <path fill="#f49b80" d="M7 14h2v1H7zm8 0h2v1h-2z" />
    </g>
    <g v-else>
      <path :fill="kind ? '#3d61aa' : '#7054d9'" d="M3 24v-3h2v-1h2v-1h3v-2h4v2h3v1h2v1h2v3z" />
      <path fill="#fff5e4" d="M8 19h8v2h-2v1h-1v2h-2v-2h-1v-1H8z" />
      <path fill="#e99469" d="M10 16h4v4h-4z" />
      <path fill="#ffcc98" d="M6 9h12v4h1v2h-2v2h-2v1H9v-1H7v-2H5v-2h1z" />
      <path
        fill="#272641"
        d="M5 12V8H4V6h2V5h2V3h6V2h2v2h2v1h1v2h1v4h-2v2h-1v-3h-2V8h-2v2h-3V9H8v2H7v2H6v-1z"
      />
      <path fill="#4a456b" d="M6 8V6h2V5h6v1h-4v1H8v1zm10-2h1v1h1v2h-1V8h-1z" />
      <path fill="#392c40" d="M9 12h1v2H9zm5 0h1v2h-1zm-3 4h2v1h-2z" />
      <path
        v-if="kind"
        d="M6 12h1v-1h4v1h2v-1h4v1h1v1h-1v2h-4v-2h-2v2H7v-2H6z"
        fill="none"
        stroke="#292841"
        stroke-width=".9"
      />
      <g v-else>
        <path
          fill="#6046c2"
          d="M4 10V7h1V5h1V4h1V3h2V2h6v1h2v1h1v1h1v2h1v4h1v4h-1v1h-2v-5h1V8h-1V6h-1V5h-1V4H8v1H7v1H6v2H5v3h1v5H4v-1H3v-4h1z"
        />
        <path fill="#b29bff" d="M3 11h2v4H3zm16 0h2v4h-2z" />
      </g>
    </g>
  </svg>
</template>

<style scoped>
.avatar {
  display: block;
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  image-rendering: pixelated;
}
</style>
