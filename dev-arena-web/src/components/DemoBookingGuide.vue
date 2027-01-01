<script setup lang="ts">
import { ref } from 'vue'
import CopyCode from './CopyCode.vue'

const props = defineProps<{ fromDays: number; toDays: number; rework: boolean }>()
const shell = ref(navigator.userAgent.includes('Windows') ? 'powershell' : 'sh')
function command(create: number) {
  const start = 'docker compose up -d --no-deps --wait study-room'
  return shell.value === 'powershell'
    ? `$env:DEVARENA_SAMPLE_QUERY_DAYS = '${props.toDays}'\n$env:DEVARENA_SAMPLE_CREATE_DAYS = '${create}'\n${start}`
    : `DEVARENA_SAMPLE_QUERY_DAYS=${props.toDays} DEVARENA_SAMPLE_CREATE_DAYS=${create} ${start}`
}
</script>

<template>
  <details class="demo-help">
    <summary>演示版如何{{ rework ? '修复后重交' : '模拟返工与重交' }}？</summary>
    <p>在仓库根目录操作。演示项目共用参考应用，重启会清空内存中的预约。请先核实清理结果。</p>
    <label
      >终端
      <select v-model="shell">
        <option value="powershell">PowerShell</option>
        <option value="sh">macOS / Linux</option>
      </select>
    </label>
    <template v-if="!rework">
      <p>先只改查询，订座仍用 {{ fromDays }} 天，体验甲方如何发现问题。</p>
      <CopyCode label="复制只改查询的演示命令" :value="command(fromDays)" />
    </template>
    <p>把查询和订座都改成 {{ toDays }} 天。</p>
    <CopyCode label="复制同步查询和订座的演示命令" :value="command(toDays)" />
    <p>
      每次切换后，重新检查连接、验收并交付。<template v-if="shell === 'powershell'"
        >变量在当前终端有效。</template
      >
    </p>
  </details>
</template>

<style scoped>
.demo-help {
  margin-top: 10px;
  padding: 8px 12px;
  border-radius: 10px;
  background: var(--canvas);
  font-size: 13px;
}
summary {
  cursor: pointer;
  color: var(--primary-text);
  font-weight: 600;
}
p,
label {
  display: block;
  margin: 8px 0;
}
select,
.copyable {
  padding: 5px 8px;
  border: 1px solid var(--line);
  border-radius: 6px;
  background: var(--surface);
  color: var(--ink);
}
</style>
