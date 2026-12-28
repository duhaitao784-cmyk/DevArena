<script setup lang="ts">
import {
  ArrowRight,
  BookOpen,
  FolderHeart,
  Folders,
  GitPullRequest,
  ListChecks,
  MessagesSquare,
  RadioTower,
} from '@lucide/vue'
import { repository } from '../content'
</script>

<template>
  <header class="page-title">
    <h1>使用指南</h1>
    <p>从访谈整理出需求清单，核对甲方原话，再练习处理需求变更。</p>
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
      <h2><Folders />在项目中连续访谈</h2>
      <p>
        启动数据库并用 demo,mysql
        运行后端，在「我的项目」点「新建项目」，选择场景、填写名称。首轮问答保存后会用问题开头命名。点击标题旁的铅笔可以提前命名或修改名称。
      </p>
      <p>
        看到「已保存」后可以直接追问。默认展示最近 20
        轮，在聊天区顶部点「加载更早记录」可以向前翻页。查看单条消息时可点复制图标，点右上角的 #
        查看访谈编号。
      </p>
      <p>
        「新会话」会另起一个话题。在手机上点「项目会话」展开列表。同一页面切换会话时保留各自的输入草稿，离开项目或刷新浏览器后会清空草稿。
      </p>
      <p>
        中途断线时先点「核对会话记录」。如果记录中没有本轮问答，可点「取回问题」放回输入框，确认后再发送。项目归档后仍可查看访谈和需求，恢复项目且原场景版本可用时可以继续。
      </p>
    </section>
    <section>
      <h2><ListChecks />提取和审核需求</h2>
      <p>
        在自习室项目里问「最多可以提前几天预约？」和「顾客需要提前多久取消预约？这个时间能商量吗？」。保存后点「分析需求」，进入「需求管理」。
      </p>
      <p>
        点「提取需求」才会启动分析。每次最多分析当前会话新增的 10
        轮问答，使用真实模型时会消耗额度。中途断线先点「刷新并核对」，查看进度和清单后再决定是否继续。
      </p>
      <p>
        清单汇总整个项目。选中草稿，点「核对问答」区分硬性约束和可协商的偏好，按需编辑、确认或驳回。误审时写明原因并「重新打开」，可在「版本记录」查看历次操作。「导出已确认」下载
        Markdown 清单。
      </p>
    </section>
    <section>
      <h2><GitPullRequest />变更已确认的需求</h2>
      <p>
        在「需求管理」选中已确认的需求，点「申请变更」。例如把取消时限从 30 分钟改为 20
        分钟，写明原因和对接口、提示、测试的影响。可以从已保存的回答中引用一段原话。提交前先展开预览。
      </p>
      <p>
        在「变更申请」核对方案，自己练习批准或驳回。待审期间和驳回后，原版本继续生效。批准后点「对比生效版本」查看改动。回到需求详情，还能点「版本对比」查看任意两版。
      </p>
      <p>提交或审批时断线，先用弹窗里的回查按钮核对处理结果。请在关闭弹窗前复制需要保留的文字。</p>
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
