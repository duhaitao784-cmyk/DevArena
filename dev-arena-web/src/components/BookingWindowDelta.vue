<script setup lang="ts">
import { ArrowRight, CalendarDays } from '@lucide/vue'
import type { BookingWindowChange } from '../bookingRules'
import { requestCode, type RequestStatus } from '../changes'

defineProps<{ change: BookingWindowChange; status: RequestStatus }>()
</script>

<template>
  <section class="window" aria-label="预约上限变化">
    <div class="heading">
      <CalendarDays :size="16" />
      <b>预约上限</b>
      <span>{{ change.fromDays }} 天</span><ArrowRight :size="15" /><strong
        >{{ change.toDays }} 天</strong
      >
      <small>原规则 · {{ change.baseChangeId ? requestCode(change.baseChangeId) : '场景默认' }}</small>
    </div>
    <p>预约窗口末日 · 第 {{ change.toDays }} 天仍可查询空位</p>
    <p>超出预约窗口 · 第 {{ change.toDays + 1 }} 天返回 422 OUTSIDE_BOOKING_WINDOW</p>
    <p v-if="status === 'PENDING'">批准后旧报告仅供回查。请按新上限复测，更新评分和演练依据。</p>
    <p v-else-if="status === 'REJECTED'">申请已驳回，以上边界未应用。</p>
    <p v-else>这是批准时的两项检查。当前生效规则可在「接入验收」查看。</p>
  </section>
</template>

<style scoped>
.window {
  margin: 12px 0 16px;
  padding: 12px 15px;
  background: var(--primary-soft);
  color: var(--text);
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.heading {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 3px 7px;
  color: var(--primary-text);
  margin-bottom: 5px;
}
b {
  margin-right: 7px;
}
strong {
  font-size: 16px;
}
small {
  margin-left: auto;
  font-size: 12px;
}
p:last-child {
  margin-top: 5px;
  font-weight: 550;
}
</style>
