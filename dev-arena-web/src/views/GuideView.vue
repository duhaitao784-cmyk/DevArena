<script setup lang="ts">
import { ArrowRight, BookOpen, FolderHeart, Folders, MessagesSquare, RadioTower } from '@lucide/vue'
import { repository } from '../content'
</script>

<template>
  <header class="page-title">
    <h1>使用指南</h1>
    <p>用一场简短的需求访谈熟悉 DevArena 工作台。</p>
  </header>
  <article class="panel guide">
    <section>
      <h2><FolderHeart />选择场景</h2>
      <p>
        在场景大厅按名称、角色或关键词搜索，按难度筛选。按下
        <kbd>/</kbd> 可以快速定位搜索框。点击封面的星标收藏场景。
      </p>
    </section>
    <section>
      <h2><MessagesSquare />试问 AI 甲方</h2>
      <p>
        阅读场景任务，点击示例问题或输入自己的问题，再点「发送问题」。可用 Ctrl 或 ⌘
        加回车发送。先问现在的业务是如何运作的，再找出最需要确认的规则。
      </p>
      <p>
        场景详情支持单轮试访。只有显示「已完成」才表示收到了完整回答。若中途取消或断线，可展开「试访编号」核对记录。启用
        MySQL 后可以点击「进入项目」继续追问。
      </p>
    </section>
    <section>
      <h2><Folders />管理项目和访谈</h2>
      <p>
        启动数据库并用 demo,mysql
        运行后端，在「我的项目」点「新建项目」，选择场景、填写名称。打开已有项目时，可以接着上次的会话提问。点击「新会话」会另起一段访谈，仍使用当前项目的场景。
      </p>
      <p>
        中途断线时，先核对已保存的问答。不要直接重发追问。归档项目会保留记录，在「已归档」中恢复后可继续练习。如果原场景版本已不可用，需要先恢复对应版本。
      </p>
    </section>
    <section>
      <h2><RadioTower />检查连接</h2>
      <p>
        点击顶栏的服务状态检查连接。离线时可以浏览公开简介和管理收藏。要体验本地回答，在后端使用 demo
        模式启动 DevArenaApplication，再点「重新检测」。
      </p>
      <p>
        使用真实模型时发送问题可能产生费用。启用 MySQL
        时，每次新的试访还会创建练习。清除最近访问只影响当前浏览器。
      </p>
    </section>
    <footer>
      <RouterLink class="btn primary" to="/scenarios">前往场景大厅<ArrowRight :size="16" /></RouterLink>
      <RouterLink class="link-btn" to="/projects">我的项目<ArrowRight :size="15" /></RouterLink>
      <a
        class="link-btn"
        :href="repository + '/blob/main/docs/web-integration.md'"
        target="_blank"
        rel="noreferrer"
      >
        <BookOpen :size="15" />联调文档
      </a>
    </footer>
  </article>
</template>

<style scoped>
.guide {
  padding: 0 28px;
}
.guide h2 {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 17px;
}
.guide h2 svg {
  color: var(--primary-text);
  width: 21px;
}
.guide section {
  padding: 24px 0;
  border-bottom: 1px solid var(--line);
}
.guide p {
  color: var(--text);
  margin: 10px 0 0 33px;
  max-width: 54em;
  line-height: 1.9;
}
.guide footer {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 24px;
  padding: 23px 0;
}
.guide kbd {
  display: inline-block;
  padding: 0 6px;
  line-height: 20px;
  border: 1px solid var(--line);
  border-radius: 4px;
  background: var(--canvas);
}
@media (max-width: 600px) {
  .guide {
    padding-inline: 20px;
  }
  .guide p {
    margin-left: 0;
  }
}
</style>
