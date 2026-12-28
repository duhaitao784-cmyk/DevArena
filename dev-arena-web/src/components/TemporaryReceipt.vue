<script setup lang="ts">
import type { ApiError } from '../api/http'
defineProps<{ label: '验收' | '演练'; checking: boolean; error?: ApiError }>()
defineEmits<{ lookup: []; dismiss: [] }>()
</script>
<template>
  <div class="ac-alert" role="alert">
    <strong>已执行{{ label }}，报告保存待核对</strong>
    <p>
      下方是本次临时回执。请先下载报告、核对清理结果，再按本轮编号回查。重新{{
        label
      }}会再次操作学员应用。
    </p>
    <p v-if="error">
      {{ error.status === 404 ? '尚未找到该编号的历史记录，请保留临时回执。' : error.message }}
    </p>
    <div class="ac-row">
      <button class="link-btn" :disabled="checking" @click="$emit('lookup')">
        {{ checking ? '回查中…' : '按编号回查' }}
      </button>
      <button class="link-btn" :disabled="checking" @click="$emit('dismiss')">关闭临时回执</button>
    </div>
  </div>
</template>
