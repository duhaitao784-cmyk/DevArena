<script setup lang="ts">
import {
  Activity,
  ArrowRight,
  BookOpen,
  BookOpenCheck,
  Bot,
  ChartNoAxesCombined,
  ChartPie,
  ClipboardCheck,
  Code2,
  FolderHeart,
  Folders,
  GitCompareArrows,
  GitPullRequest,
  ListChecks,
  MessagesSquare,
  RadioTower,
  Route,
  ChevronDown,
} from '@lucide/vue'
import {
  bundledDemo,
  composeCommand,
  javaPractice,
  rebuildStarter,
  repository,
  starterGuide,
  startPractice,
} from '../content'
import { useRoute } from 'vue-router'
import CopyCode from '../components/CopyCode.vue'
import ScoringRules from '../components/ScoringRules.vue'

const route = useRoute()
</script>

<template>
  <header class="page-title">
    <h1>使用指南</h1>
    <p>从访谈整理出需求清单，练习处理变更，关联用例，验收自己的应用，再开展故障演练并复盘。</p>
  </header>
  <article class="panel guide">
    <details id="study-room" class="walkthrough" :open="route.hash === '#study-room'">
      <summary>
        <Route :size="21" />{{ javaPractice ? 'Java 实战 · 自习室预约窗口' : '跑通一次自习室训练' }}
        <ChevronDown :size="17" />
      </summary>
      <p v-if="javaPractice">
        王经理收到了一笔十天后的预约。先复现问题，再用 Java 修复它。练习库和演示库的记录互相独立。
      </p>
      <p v-else-if="bundledDemo">
        本地演示已包含数据库和参考应用，使用内置回答，无需密钥。验收和演练会创建并取消测试预约。
      </p>
      <p v-else>用 <code>demo,mysql</code> 后端和示例学员应用练习。验收和演练会创建并取消测试预约。</p>
      <ol v-if="javaPractice">
        <li>
          <b>访谈店主</b>
          <span
            >新建自习室项目，问王经理「能不能预约下个月的座位？」再确认最早能订什么时候。卡住时可逐条打开「分级提示」。</span
          >
        </li>
        <li>
          <b>复现问题</b>
          <span
            >打开「接入验收」，保留预填地址，点「绑定应用」和「检查连接」。初始模板的 Java 自测应通过 4 /
            8。开始验收，查看「超出预约窗口」为什么失败。</span
          >
        </li>
        <li>
          <b>修改代码</b>
          <span
            >用 IDEA 打开 dev-arena-starters/study-room-starter，在 BookingWindow.java 完成 allows
            方法。运行 BookingWindowExercise 检查时间边界。</span
          >
        </li>
        <li>
          <b>重建应用</b>
          <span
            >确认测试预约已清理，在仓库根目录执行下方命令。重建会清空临时预约，保留项目和验收记录。</span
          >
        </li>
        <li>
          <b>复测对比</b>
          <span
            >回到原项目，重新点「检查连接」再验收。将首轮设为基准，对比两轮结果。Java 自测 8 /
            8、平台验收 15 / 15 且清理完成后，可继续故障演练。</span
          >
        </li>
      </ol>
      <ol v-else>
        <li>
          <b>确认规则</b>
          <span
            >在新项目问「最多可以提前几天预约？」提取并确认需求，关联「预约窗口末日」和「超出预约窗口」。</span
          >
        </li>
        <li>
          <b>首次验收</b>
          <span
            >{{
              bundledDemo ? '保留预填地址，点「绑定应用」' : '接入学员应用'
            }}，检查连接并验收。确认测试预约已清理，在「本轮覆盖」核对第 2 版需求。</span
          >
        </li>
        <li>
          <b>澄清边界</b>
          <span
            >申请变更，补充「超出第 7 天的请求应拒绝」。批准后点「核对新版覆盖」，给第 3
            版重新关联两项用例，先不验收。</span
          >
        </li>
        <li>
          <b>查看待评项</b>
          <span
            >到「项目复盘 → AI 评审」生成本地报告。沿建议回看验收页，旧报告的 15
            项检查都通过了，新版需求仍待验收。</span
          >
        </li>
        <li>
          <b>验证进步</b>
          <span
            >复测后按新验收编号完成三项故障演练，再做一次本地评审。打开「评审对比」，查看证据并导出成长报告。</span
          >
        </li>
      </ol>
      <p>
        <strong>进阶练习 · 接到王经理的来信</strong><br />
        验收全部通过、清理已确认后，王经理会提出把预约上限从 7 天延长到 10 天。
        <template v-if="javaPractice">Java 自测还需通过 8 / 8，上限与项目一致。</template>
        点「查看任务」和「联系王经理」，问问已经订好的座位怎么办。回到来信点「拟写变更」，选择已确认的预约上限需求。
        写明原因和影响后提交并批准。重新关联「预约窗口末日」和「超出预约窗口」，再验收。原先只支持 7
        天的应用会在第 10 天查询失败。
        <template v-if="javaPractice"
          >让 BookingWindow.java 使用 BookingRules.MAX_DAYS_AHEAD，把它调到
          10，重建应用后重新检查连接并验收。通过后打开来信，点「向王经理交付」，继续练习恢复 7 天和缩短到
          3 天。</template
        >
        <template v-else
          >演示应用默认为 7 天。按<a
            class="link-btn"
            :href="repository + '/blob/main/docs/client-delivery.md'"
            target="_blank"
            rel="noopener noreferrer"
            >交付演示说明</a
          >切换查询和下单规则，复现返工。</template
        >
      </p>
      <p>
        <strong>交付验收 · 查看王经理的反馈</strong><br />
        平台通过 15
        项验收后，打开待交付的来信。交付会在训练应用中实际试订，检查查询、下单、重复提交和原单回查，再清理测试预约。
        收到返工意见时，展开「专项检查」，根据失败项修复，重新检查连接并验收，再用新报告交付。清理待复核时请先核对原单。
      </p>
      <CopyCode v-if="javaPractice" class="rebuild" label="复制重建命令" :value="rebuildStarter" />
      <p v-if="javaPractice">
        「重新练习」会保留旧项目，另建空白项目。所有实战项目共用本机代码。需要恢复初始代码时，先备份解答，再下载初始文件替换，把
        BookingRules.java 中的上限调回 7 天并重建。
      </p>
      <div class="walkthrough-links">
        <RouterLink class="btn primary" to="/scenarios/study-room"
          >打开自习室场景<ArrowRight :size="15"
        /></RouterLink>
        <a
          v-if="!javaPractice"
          class="link-btn"
          :href="repository + '/blob/main/docs/workbench-acceptance.md'"
          target="_blank"
          rel="noreferrer"
          >查看全流程验收步骤</a
        >
        <a class="link-btn" :href="starterGuide" target="_blank" rel="noreferrer">Java 实战模板与说明</a>
      </div>
    </details>
    <details
      v-if="bundledDemo && !javaPractice"
      id="java-practice"
      class="walkthrough"
      :open="route.hash === '#java-practice'"
    >
      <summary><Code2 :size="21" />如何开始 Java 实战<ChevronDown :size="17" /></summary>
      <p>
        当前演示使用参考应用。要亲手修复预约窗口，请在仓库根目录运行下方命令，启动独立的练习环境。两边的项目和成绩分开保存。
      </p>
      <CopyCode class="rebuild start-practice" label="复制实战启动命令" :value="startPractice" />
      <p>
        等服务就绪后，打开
        <a
          class="link-btn"
          href="http://127.0.0.1:8091/guide#study-room"
          target="_blank"
          rel="noreferrer"
          >Java 实战工作台（默认 8091）</a
        >，新建自习室项目。若设置了自定义端口，请使用对应地址。
      </p>
    </details>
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
        <template v-if="!bundledDemo">启动数据库并用 demo,mysql 运行后端。</template
        >在「我的项目」点「新建项目」，选择场景、填写名称。首轮问答保存后会用问题开头命名。点击标题旁的铅笔可以提前命名或修改名称。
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
        点「提取需求」才会启动分析。每次最多分析当前会话新增的 10 轮问答。<template v-if="!bundledDemo"
          >使用真实模型时会消耗额度。</template
        >中途断线先点「刷新并核对」，查看进度和清单后再决定是否继续。
      </p>
      <p>
        清单汇总整个项目。选中草稿，点「核对问答」区分硬性约束和可协商的偏好，按需编辑、确认或驳回。误审时写明原因并「重新打开」，可在「版本记录」查看历次操作。「导出已确认」下载
        Markdown 清单。
      </p>
    </section>
    <section>
      <h2><GitPullRequest />变更已确认的需求</h2>
      <p>
        在「需求管理」选中已确认的需求，点「申请变更」。写明原因和对接口、提示、测试的影响，可以引用一段已保存的甲方回答。提交前先展开预览。
        自习室项目勾选「同步调整预约上限」后，可将上限改为 1 至 30
        天内的其他整数。只改文字不会改变验收规则。
      </p>
      <p>
        在「变更申请」核对方案，自己练习批准或驳回。待审期间和驳回后，原版本继续生效。批准后点「对比生效版本」查看改动。回到需求详情，还能点「版本对比」查看任意两版。
      </p>
      <p>提交或审批时断线，先用弹窗里的回查按钮核对处理结果。请在关闭弹窗前复制需要保留的文字。</p>
    </section>
    <section>
      <h2><ChartPie />按需求核对验收结果</h2>
      <p>
        在自习室项目的「需求覆盖」选一条已确认需求，点「关联用例」。核对预期后手动勾选，也可点「选中推荐」，最后点「保存关联」。关联不会修改场景规则。
      </p>
      <p>
        例如，给预约日期范围关联「预约窗口末日」和「超出预约窗口」。若另一条已确认需求是提前 30
        分钟取消，而用例没有验证这个边界，先留作未覆盖。此时只覆盖了两条中的一条，覆盖率为 50%。
      </p>
      <p>
        点击「前往验收」，检查连接后再确认执行。「本轮覆盖」保留所选验收当时的版本与关联。「核对当前覆盖」可以定位现在仍待验收的需求。沿评审建议回查时，用浏览器后退键逐步返回。
      </p>
    </section>
    <section>
      <h2><ClipboardCheck />接入学员应用与自动验收</h2>
      <p v-if="bundledDemo">
        在项目中点「接入验收」，直接绑定预填的地址，再点「检查连接」。自习室和茶饮店分别使用容器内的 8081
        和 8082 端口。茶饮店目前仅支持检查清单。
      </p>
      <p v-else>
        在自习室项目点「接入验收」，展开「接入说明」复制示例启动命令，在仓库根目录运行。
        也可以让自己的应用实现清单和预约接口。绑定本机测试地址后，点「检查连接」核对应用版本与能力。茶饮店场景目前仅支持检查清单。
      </p>
      <p>
        确认目标是测试环境，再点「开始验收」。平台会实际创建并取消测试预约。展开检查项核对预期和实际响应，遇到「清理待复核」请用请求编号回查原应用。断线时先查看历史，保存待核对时先下载报告。
      </p>
      <p>
        要看修复效果，先在「验收历史」选择较早的报告并点「设为基准」，再打开较晚的报告，点「与基准对比」。验收和对比不消耗模型额度。
      </p>
    </section>
    <section>
      <h2><Activity />开展故障演练</h2>
      <p>
        在自习室项目点「故障演练」，或从验收报告点「演练预检」。选中题目，核对前置条件。预检只读取现有记录，始终参考最近一轮验收。
      </p>
      <p>
        点「开始演练」，核对测试应用地址后再确认。平台会创建预约并尝试取消。重复提交要对照预约号，并发抢座要核对请求重叠时间和座位归属，通知延迟要看消息送达前预约是否已生效。
      </p>
      <p>
        在「演练历史」按结果和清理状态筛选。遇到断线先回查历史，保存待核对时先下载报告。点「查看基准验收」可回到该轮演练引用的验收报告。
      </p>
    </section>
    <section>
      <h2><ChartNoAxesCombined />复盘与导出</h2>
      <p>
        在「故障演练」点「综合复盘」。同一轮验收和同一版演练目录下，每题按最近一次结果统计。即使重跑通过，也要点「查看警告报告」核对之前的清理记录。
      </p>
      <p>
        在「演练历史」选中一份报告，点「复盘至此」可回看当时的结果。点击「导出
        Markdown」保存复盘。已有演练时，文档以页面显示的演练编号为截止点，未执行的题只说明当时没有记录。
      </p>
    </section>
    <section>
      <h2><BookOpenCheck />项目复盘与事件时间线</h2>
      <p>
        打开「我的项目」，进入一个项目后点「项目复盘」。先看「待核对项」，可以直接找到待分析的问答、待审变更和清理警告。归档项目也能查阅。
      </p>
      <p>
        如果自习室的 15
        项检查全部通过，为什么还有需求待验收？点「事件时间线」，核对验收之后有没有批准变更。新版本即使已关联用例、覆盖率达到
        100%，仍需再次验收。点「核对需求覆盖」可以查看这些需求。
      </p>
      <p>
        按类型筛选事件，点一条记录看当时的问答、版本或报告。查看执行记录只读取已保存的内容，不会再次调用模型。
      </p>
      <p>
        收到王经理来信后，在「项目概览 → 甲方交付表现」展开来信，点「第 1
        次未通过」回看当时的记录。交付时间线保留每次试订。待核实的试订不算返工，也不影响首次通过率。
      </p>
    </section>
    <section>
      <h2><BookOpen />项目评分与评分依据</h2>
      <p>
        在「项目复盘」中点「项目评分」。选一个维度查看计分依据、失分原因和待评事项，沿链接核对需求、变更申请或原始报告。核对后点「刷新评分」查看最新结果。
      </p>
      <p>
        没有变更申请时，变更管理的权重不计入适用分。已有验收记录、还有演练未做时，可以查看分数区间。清理待核对时先检查预约回执。评分只读取项目记录，不调用模型。
      </p>
      <div class="guide-rules"><ScoringRules /></div>
    </section>
    <section>
      <h2><Bot />AI 项目评审与历史报告</h2>
      <p>
        在「我的项目 → 项目复盘 → AI 评审」点「发起评审」。
        <template v-if="bundledDemo">演示环境只使用本地评审，按项目记录生成练习建议。</template>
        <template v-else
          >默认使用本地评审。选择「真实模型」并确认后，可评审时会请求一次后端配置的模型，可能计费。</template
        >
      </p>
      <p>
        优先核对第一条练习的依据，完成后按「如何验证」复测。打开评审历史可回看当时的评分和建议，查看、筛选和下载不会调用模型。
      </p>
      <p>
        遇到返工时先生成一份本地评审。按「交付练习」修复、复测并重新交付，再生成一份。到「评审对比」查看同一个问题何时通过、下一步要补什么测试。交付表现单独记录，不计入项目总分。
      </p>
      <p>
        断线后先回查评审历史和时间线里的执行记录。如果显示保存待核对，先下载临时回执，再按编号回查，避免重复提交。
      </p>
    </section>
    <section>
      <h2><GitCompareArrows />评审对比与进步分析</h2>
      <p>
        保存两份报告后，在「项目复盘 →
        评审对比」查看最近两次结果。点「选择报告」可跨页选取任意两份，系统按保存顺序自动排列。
        点击维度或「有进步」「有失分」「仍待评」查看指标依据。
      </p>
      <p>
        计分范围变化时，先核对适用分和原始分。新增变更申请可能让分数下限降低，即使没有新增失分。 点「导出
        Markdown」下载成长报告，分享前请核对其中的评审建议。
      </p>
    </section>
    <section v-if="bundledDemo">
      <h2><RadioTower />{{ javaPractice ? '管理 Java 实战环境' : '管理本地演示' }}</h2>
      <p>
        在仓库根目录运行
        <code>{{ composeCommand }} ps</code> 检查各项服务，全部就绪后可点顶栏服务状态重新检测。
      </p>
      <p>
        使用 <code>{{ composeCommand }} stop</code> 停止服务，使用
        <code>{{ composeCommand }} up -d --wait</code>
        继续练习。项目记录保存在数据库中，收藏与最近访问只保存在当前浏览器。
      </p>
    </section>
    <section v-else>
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
.walkthrough {
  padding: 21px 0;
  border-bottom: 1px solid var(--line);
}
.walkthrough summary,
.walkthrough-links {
  display: flex;
  gap: 12px;
  align-items: center;
}
.walkthrough summary {
  font-size: 17px;
  font-weight: 650;
  cursor: pointer;
  color: var(--ink);
  list-style: none;
}
.walkthrough summary svg {
  color: var(--primary-text);
}
.walkthrough summary svg:last-child {
  margin-left: auto;
}
.walkthrough[open] summary svg:last-child {
  transform: rotate(180deg);
}
.walkthrough ol {
  display: grid;
  gap: 14px;
  padding-left: 33px;
  max-width: 71em;
  line-height: 1.75;
  margin-block: 20px 22px;
  counter-reset: step;
}
.walkthrough li {
  display: grid;
  grid-template-columns: 25px 5.2em minmax(0, 1fr);
  gap: 4px 12px;
  counter-increment: step;
}
.walkthrough li::before {
  content: counter(step);
  height: 25px;
  border-radius: 7px;
  text-align: center;
  line-height: 25px;
  color: var(--primary-text);
  background: var(--primary-soft);
  font-weight: 650;
}
.walkthrough b {
  color: var(--ink);
}
.walkthrough li span {
  overflow-wrap: anywhere;
}
.rebuild {
  background: var(--canvas);
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 8px 12px;
  margin: 0 0 20px 33px;
  justify-content: space-between;
  max-width: 55rem;
}
.start-practice {
  margin-block: 12px;
}
.walkthrough-links {
  margin-left: 33px;
  flex-wrap: wrap;
  gap: 14px 22px;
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
.guide p,
.guide-rules {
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
@media (max-width: 730px) {
  .walkthrough li {
    grid-template-columns: 25px minmax(0, 1fr);
  }
  .walkthrough li span {
    grid-column: 2;
  }
}
@media (max-width: 600px) {
  .walkthrough ol {
    padding-left: 0;
  }
  .walkthrough-links,
  .rebuild {
    margin-left: 0;
  }
  .guide {
    padding-inline: 20px;
  }
  .guide p,
  .guide-rules {
    margin-left: 0;
  }
}
</style>
