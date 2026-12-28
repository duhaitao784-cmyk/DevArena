<script setup lang="ts">
import { BadgeCheck, TriangleAlert, Info } from '@lucide/vue'
import { slotText, type Cleanup } from '../acceptance'
defineProps<{ receipt: Cleanup; label?: string }>()
</script>
<template>
  <section class="receipt" :class="receipt.status" :aria-label="label ?? '清理回执'">
    <div v-if="receipt.status === 'VERIFIED'" class="ac-row">
      <BadgeCheck :size="17" /><strong>清理已确认</strong
      ><span>{{ receipt.verifiedCancelled }} 笔测试预约已取消，座位已释放。</span>
    </div>
    <div v-else-if="receipt.status === 'NOT_NEEDED'" class="ac-row">
      <Info :size="16" />本轮没有需要清理的预约。
    </div>
    <template v-else>
      <div class="ac-row">
        <TriangleAlert :size="17" /><strong>清理待复核</strong
        ><span>已确认取消 {{ receipt.verifiedCancelled }} 笔</span>
      </div>
      <p v-if="receipt.pending.length">请在原学员应用按请求编号核对以下预约，避免重复提交。</p>
      <p v-else>请回到原学员应用，核对该座位在测试时段是否已释放。</p>
      <p>
        座位回查 ·
        {{
          receipt.seatCheck === 'NOT_CHECKED'
            ? '尚未检查'
            : receipt.seatCheck === 'NOT_AVAILABLE'
              ? '仍不可用'
              : receipt.seatCheck
        }}
      </p>
      <dl v-for="(pending, i) in receipt.pending" :key="i">
        <dt>顾客编号</dt>
        <dd>{{ pending.customerId }}</dd>
        <dt>请求编号</dt>
        <dd>{{ pending.requestId }}</dd>
        <dt>预约编号</dt>
        <dd>{{ pending.reservationId || '未收到有效回执' }}</dd>
        <dt>测试时段</dt>
        <dd>{{ slotText(pending.slot) }}</dd>
        <dt>原因码</dt>
        <dd>{{ pending.code }}</dd>
      </dl>
    </template>
  </section>
</template>
<style scoped>
.receipt {
  border-radius: 10px;
  background: var(--canvas);
  padding: 10px 13px;
  font-size: 13px;
}
.VERIFIED {
  background: var(--success-soft);
  color: var(--success);
}
.REVIEW_REQUIRED {
  color: var(--warning);
  background: var(--warning-soft);
}
p {
  margin-top: 5px;
}
dl {
  font-size: 12px;
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 4px 10px;
  margin-top: 9px;
  background: var(--surface);
  color: var(--ink);
  border-radius: 7px;
  padding: 9px;
}
dt {
  color: var(--muted);
}
dd {
  user-select: all;
}
</style>
