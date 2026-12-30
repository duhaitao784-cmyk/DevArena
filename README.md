# <img src="dev-arena-web/public/arena.svg" alt="" width="36" height="36" align="middle"> DevArena

DevArena 是一个软件工程实战平台。你扮演开发者，分别采访自习室的王经理和茶饮店的林店长。可以先问王经理每天如何登记预约，再追问最近一次重复预约是怎么发生的。

**V1.2.1 · [用 Java 修好第一条预约规则](#用-java-修好第一条预约规则)**　想自己写代码，打开 [Spring Boot 学员模板](dev-arena-starters/study-room-starter/README.md)。想先看完整流程，可以直接启动下方的参考演示。

## 用 Docker 一键启动

下载并解压仓库，启动 Docker Desktop，Windows 用户双击根目录的 [demo.cmd](demo.cmd)，服务就绪后会自动打开工作台。也可以在仓库根目录执行以下命令。

```sh
docker compose up -d --build --wait
```

打开[场景大厅](http://127.0.0.1:8090/)或[自习室五步练习](http://127.0.0.1:8090/guide#study-room)。首次启动需要联网下载镜像和构建依赖。演示版内置 MySQL、两个示例学员应用和本地回答，无需在电脑上安装 JDK、Maven、Node.js 或填写模型密钥。

在「接入验收」中保留预填地址，先点「绑定应用」，再点「检查连接」。自习室支持完整验收和三项演练，茶饮店支持检查清单。运行 `docker compose stop` 停止演示，项目和报告保存在独立数据卷中。端口调整、再次启动与排错见[本地演示指南](docs/local-demo.md)。

![Docker 演示版场景大厅与自习室五步练习入口](docs/images/scenario-library.png)

## 用 Java 修好第一条预约规则

王经理要求按门店日期限制预约范围。为什么顾客还可以订到下个月？带着这个问题，先运行一次验收，再亲手修复代码。

| 练习方式 | 怎么开始 |
| --- | --- |
| 只用 IDEA | 独立打开 [study-room-starter/pom.xml](dev-arena-starters/study-room-starter/pom.xml)，选 JDK 17 或 21，运行 [BookingWindowExercise](dev-arena-starters/study-room-starter/src/test/java/com/devarena/studyroom/BookingWindowExercise.java)。模板不需要数据库或模型密钥 |
| 带工作台练习 | 在仓库根目录执行下方命令，打开 [8091 的 Java 五步练习](http://127.0.0.1:8091/guide#study-room)。它与 8090 的参考演示分别保存项目 |

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait
```

在自习室项目中绑定预填地址，检查连接后发起验收。初始模板应有 **14/15** 通过。查看「超出预约窗口」，只修改 [BookingWindow.java](dev-arena-starters/study-room-starter/src/main/java/com/devarena/studyroom/BookingWindow.java) 中的 `allows` 方法。自测通过并确认测试预约已清理后，保持工作台运行，在仓库根目录重新构建学员应用。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait --no-deps study-room
```

回到原项目复测，目标是 **15/15**。查看[修复前后的报告对比](docs/images/study-room-comparison-v1.2.1.png)。停止练习版用 `docker compose -f compose.yaml -f compose.practice.yaml stop`。完整步骤、IDEA 调试和端口设置见[学员指南](dev-arena-starters/study-room-starter/README.md)。

## 在浏览器里开始练习

按[自习室全流程练习](docs/workbench-acceptance.md)，用「最多可以提前几天预约？」开始访谈，完成第一次验收。批准一次需求变更后，看看为什么 15 项检查全通过，新版需求仍待验证。最后复测、完成三项演练并导出两份报告。

可以在浏览器里完成[项目访谈](dev-arena-web/README.md#连续访谈)、[需求审核](dev-arena-web/README.md#提取和审核需求)、[变更审批与版本对比](dev-arena-web/README.md#变更申请与版本对比)，再[把需求关联到用例](dev-arena-web/README.md#需求覆盖与验收快照)、[接入自己的应用并验收](dev-arena-web/README.md#学员应用接入与自动验收)，然后[开展故障演练](#在浏览器里开展故障演练)、[复盘并导出报告](#复盘一次故障演练)。打开[项目复盘](#回看从访谈到演练的记录)，可以沿时间线回查原记录，[查看评分和失分明细](#查看项目评分)，再[生成项目评审报告](#生成项目评审报告)。修复后可以[对比两次结果并导出成长报告](#查看评审对比与进步分析)。

如果要修改源码、接入自己电脑上的学员应用或使用真实模型，可以分开启动各服务。已通过 Docker 运行完整演示的用户可以跳过这些步骤。

- 想先试问一句，按[本地演示](#启动本地演示)用 `demo` 启动后端即可。
- 想保存练习，先[启动 MySQL](docs/database.md#首次启动)，用 `demo,mysql` 运行后端。两个演示模式都不消耗模型额度。

在仓库根目录另开一个终端，使用 Node.js 24 启动前端。

```powershell
Set-Location .\dev-arena-web
npm ci
npm run dev
```

打开[场景大厅](http://localhost:5173/scenarios)，进入「自习室预约系统」，点击示例问题和「发送问题」。后端使用 `demo` 时，回答带有“【本地演示】”。如果后端 `.env` 已配置真实模型，可按[工作台启动指南](dev-arena-web/README.md#第一次启动)临时切换到 `demo`，避免消耗模型额度。

使用 `demo,mysql` 时，打开[我的项目](http://localhost:5173/projects)，新建一个自习室项目。先问“最多可以提前几天预约？”，再问“顾客需要提前多久取消预约？这个时间能商量吗？”。看到「已保存」后，点「分析需求」进入工作台，再点「提取需求」。

试着核对两条草稿。王经理明确了提前预约的日期范围，取消时间则可以商量。选中取消时限，点「核对问答」[查看高亮的原话](docs/images/requirements-v1.1.3.png)，把提前 30 分钟取消确认为可协商偏好。

接下来模拟门店调整规则。点「申请变更」，先提出提前 60 分钟取消，再以“对临时调整行程的顾客限制过严”为由驳回。另提一份提前 20 分钟的试点方案，批准后点「对比生效版本」。[两份申请](docs/images/changes-v1.1.4.png)都留有记录，只有获批方案生成新版本。具体步骤见[变更练习](dev-arena-web/README.md#变更申请与版本对比)。

项目可搜索、重命名、归档和恢复。归档后仍能查看会话记录。只启动前端也能浏览公开场景和管理收藏。详见[工作台操作指南](dev-arena-web/README.md#管理训练项目)和[项目与会话接口](docs/projects.md)。

## 哪些需求有验收证据

在自习室项目确认预约日期范围和取消提前量两条需求。打开「需求覆盖」，选中日期范围，点「关联用例」。核对「预约窗口末日」和「超出预约窗口」的预期，点「选中推荐」再保存。普通取消用例没有检验提前量的边界，暂时让另一条需求保持未覆盖。

此时需求覆盖率为 **50%**。两项用例共同覆盖一条需求，另一条仍然缺少检查。[执行验收](#在浏览器里验收自习室应用)后，点报告中的「本轮覆盖」查看[当时的正文和两项证据](docs/images/coverage-history-v1.1.6.png)。即使全部 15 项检查都通过，覆盖率也仍然是 50%。

下图是另一组练习。四条需求中有三条关联了用例，覆盖率为 75%。预约窗口通过，门店营业时间在验收后才关联，仍待验收。抢座时虽然返回了预期的 HTTP 409，业务错误码却指向请求编号冲突，因此「防止重复占座」失败。详见[需求覆盖与验收快照](dev-arena-web/README.md#需求覆盖与验收快照)。

![四条需求的覆盖情况和防止重复占座的两项检查](docs/images/coverage-v1.1.6.png)

## 在浏览器里验收自习室应用

有了自习室项目就可以验收，无需先完成访谈。在后端所在的电脑上另开一个终端，进入仓库根目录，用 JDK 21 启动示例。

```powershell
java ./dev-arena-examples/learner-app/LearnerApp.java
```

进入项目的「接入验收」，保留 `http://127.0.0.1:8081`，依次点「绑定应用」和「检查连接」。看到「已连接」后，点「开始验收」，核对地址再确认。**验收会实际创建和取消预约，请只连接测试环境。**

正常示例会显示 15 项通过、2 笔测试预约已取消。展开「顾客 B 抢座」可以看到同一座位的重叠预约如何被拒绝。若要比较修改前后的结果，先把较早的报告「设为基准」，再打开新报告，点「与基准对比」。[操作指南](dev-arena-web/README.md#学员应用接入与自动验收)还介绍了如何接入自己的应用、核对清理回执和处理断线。

可查看[自习室验收通过的完整报告](docs/images/acceptance-v1.1.5.png)。要查看某一轮开始时的需求和用例，选中历史报告后点「本轮覆盖」。

## 在浏览器里开展故障演练

两位顾客同时抢最后一个座位，收到一条成功和一条冲突，能证明两次请求确实并发吗？打开自习室项目的「故障演练」，选择「并发抢座」。预检只读取已保存的接入和最近一轮验收，缺少前置条件时按提示处理。

![并发抢座题面与前置检查](docs/images/incidents-v1.1.7.png)

点「开始演练」，核对应用地址、接入版本和验收编号后再点「确认演练」。**演练会实际提交测试预约并尝试取消，请只使用测试环境。** 在[这份报告](docs/images/incidents-race-v1.1.7.png)里，两个请求的在途时间确有重叠。顾客 2 订座成功，顾客 1 收到座位冲突，清理后座位已释放。平台能观察到 HTTP 请求重叠，学员应用内部的事务顺序还需结合应用日志判断。

还可以练习[区分两次创建回执和两笔预约](docs/images/incidents-cleanup-v1.1.7.png)，或在[手机上查看通知送达前的预约状态](docs/images/incidents-mobile-v1.1.7.png)。三种演练均不调用模型。详见[故障演练中心与前置检查](dev-arena-web/README.md#故障演练中心与前置检查)。

## 复盘一次故障演练

三道题都通过了，为什么还显示「清理待核对」？打开自习室项目的「故障演练 → 综合复盘」。下图中，重复提交第一次失败，清理时也没能确认预约已取消。重跑后这道题通过了，早先的清理警告仍然保留。点「查看警告报告」可找到当时的请求和预约编号。

![三道题最新结果都通过，四份报告中仍有一份清理警告](docs/images/incident-review-v1.1.8.png)

复盘按同一轮验收和同一版演练目录统计。想回看中途的结果，在「演练历史」选一份报告，点「复盘至此」，再点「导出 Markdown」。下载以页面上的演练编号为截止点，之后的重跑不会混入。详见[浏览器操作示例](dev-arena-web/README.md#故障演练综合复盘与导出)。

## 回看从访谈到演练的记录

**15 项检查全部通过，需求覆盖率也有 100%，为什么还要验收？** 打开「我的项目 → 项目复盘」。下图里，学员在验收后批准了变更。新版本已关联用例，但那份报告验证的是旧版本，所以仍有 1 条需求待验收。

![项目概览显示整轮验收通过、当前需求待验收和两道未执行的演练题](docs/images/project-review-v1.1.9.png)

点「核对需求覆盖」找到这条需求，或在「事件时间线」依次打开[甲方原话](docs/images/project-timeline-v1.1.9.png)、验收报告、[第 3 版快照](docs/images/project-review-mobile-v1.1.9.png)和审批记录。已归档项目也能回看。详见[操作示例与记录范围](dev-arena-web/README.md#项目复盘与事件时间线)。

## 查看项目评分

在「我的项目」打开自习室项目，进入「项目复盘 → 项目评分」。选一个维度，查看已得分、失分和待评事项。只需启用 `mysql`，评分使用已保存的项目记录，不会调用模型或重新执行验收。

![重复提交演练失分后，展开明细查看两次创建回执和修复建议](docs/images/project-score-loss-v1.1.10.png)

这个项目三道演练通过两道，正式得分 **90.20**。展开「故障处理 → 查看失分明细」可以看到，同一请求第二次提交仍然返回 `201`，应该返回 `200` 和原预约。点「打开原演练报告」可核对两次响应。还有演练未完成时，页面会显示[当前分数区间和折算过程](docs/images/project-score-v1.1.10.png)。详见[评分规则与操作示例](docs/project-scoring.md#在浏览器里体验)。

## 生成项目评审报告

在「项目评分」点「打开 AI 评审」，或者直接进入「项目复盘 → AI 评审」。点「发起评审 → 生成本地评审」，就能看到下一步练习、建议依据和验证方法。使用 `demo,mysql` 即可体验，不消耗模型额度。选择真实模型需另外确认，可能产生费用。

![自习室项目得分 90.20，评审员建议先复现失败的演练，并列出两项值得保留的实践](docs/images/project-report-v1.1.11.png)

这份报告建议先复现失败的演练。点「回看当时的演练」能找到失败的请求和回执。修复、复测后再次发起评审，会生成一份新报告。[评审历史](docs/project-reports.md#在工作台回查报告)保留原来的分数、依据和建议。也可以从[只有一条草稿的项目](docs/project-feedback.md#在浏览器里体验)开始练习。

## 查看评审对比与进步分析

在同一个项目中，修复前后各保存一份评审。打开「项目复盘 → 评审对比」即可查看最近两次结果。点「选择报告」能跨页选取其他两份。查看和导出不会调用模型。

![重复提交演练通过后，故障处理原始分增加 8.33，正式成绩提高 9.80 分](docs/images/project-comparison-v1.1.12.png)

这个项目的重复提交演练从失败变为通过。点「有进步」可以看到两次演练的依据。故障处理原始分从 16.67 增至 25，折算后正式成绩从 90.20 提高到 100。点「导出 Markdown」可保存成长报告。另见[分数下限下降却没有新增失分的例子](docs/project-report-comparison.md#在工作台对比两次评审)。

## 后端训练流程

当前 [Java 后端](dev-arena-server/) 支持[双角色采访](docs/agents.md)、[需求问答](docs/tools.md)、需求审核、变更追溯、导出清单和 [Agent 自动评测](docs/evaluations.md)。[接入本机学员应用](docs/integration.md)后，可以手动[联调自习室预约](docs/study-room.md)。[自习室自动验收](docs/acceptance.md)一次执行 15 项检查。可以在[验收历史](docs/acceptance-history.md)中对比两次报告，查看修复、退化及清理结果。

还可以[按已确认需求查看验收结果](docs/coverage.md)。例如，把“可提前预约的日期范围”关联到预约窗口末日和超出窗口两项检查，就能追溯这条需求在哪一轮通过、失败或被阻塞。未分配用例的需求单独列出。

在[故障演练综合复盘](docs/incident-review.md)中，可以对照同一轮验收下的[重复提交](docs/incident-run.md)、[并发抢座](docs/seat-race.md)和[通知延迟](docs/notification-delay.md)，按演练编号回看当时的结果，并导出 Markdown。

当 15 项检查都通过，新批准的需求为什么仍待验证？从[项目复盘与事件时间线](docs/project-review.md)找到待核对项，再沿时间线打开甲方回答、需求快照、变更申请和验收报告，就能确认当时验证的是哪一版。

[项目评分](docs/project-scoring.md)按需求分析、变更管理、功能实现和故障处理四个维度计算百分制成绩。每一项都可以回查依据。还有题目未做时，先看分数区间和剩余待评事项。

[项目评审员](docs/project-feedback.md)会根据评分证据说明哪些做法值得保留、下一步优先处理什么，以及如何验证改进结果。分数仍由 Java 规则引擎计算。

每次成功评审都会保存一份[项目评审报告](docs/project-reports.md)。确认需求、发布新版本或归档后，仍能按编号回看当时的评分、评语和改进建议。

[评审对比与进步分析](docs/project-report-comparison.md)支持选取同一项目的两份报告，查看正式成绩或待评区间的变化、进步和退步的指标、仍有失分或待评的项目，以及后一份报告给出的练习建议。支持导出 Markdown。

项目使用 JDK 21、Spring Boot 4.2.1、Spring AI 2.1.1 和 Spring MVC。本地演示无需数据库、前端或模型密钥。各版本的具体改动见[更新日志](CHANGELOG.md)。

## 后端验收与联调

要从浏览器完整走一遍训练流程，按[工作台自动验收说明](docs/workbench-acceptance.md#自动跑一遍)准备后端 JAR 和前端依赖，在 `dev-arena-web` 执行 `npm run test:workbench`。脚本会启动临时 MySQL、后端和示例应用，模拟第二轮验收已保存但页面未收到回包，检查能否找回报告且只提交一次。无需修改开发库和模型配置。

V1.0.8 支持[浏览器直接调用后端](docs/web-integration.md)。工作台默认使用同源代理。自建网页跨域直连后端时，`http://localhost:5173` 和 `http://127.0.0.1:5173` 默认可用。其他来源需在后端 `.env` 中设置 `DEVARENA_CORS_ALLOWED_ORIGINS` 并重启。用[流式聊天示例](dev-arena-examples/web-client/chat.mjs)可以逐段显示回答、读取会话编号和处理断线。

V1.0.7 新增[首轮重试保护](docs/projects.md#first-turn)。客户端提前保留 `sessionId` 并发送 `firstTurnOnly: true`，即可在失败后找回原项目。首轮已经提交时，重发请求不会再次生成或保存回答。可用 `demo,mysql` 在 IDEA 中运行 [8 步重试练习](dev-arena-server/chat-retry.http)。

[后端功能验收](docs/backend-acceptance.md)记录了 V1.0.5 基线、[流式结束](docs/backend-acceptance.md#sse)、[首轮重试](docs/backend-acceptance.md#first-turn)与浏览器联调的复测结果。接入 Web 工作台时，先看[接口索引](docs/backend-api.md)中的运行模式、错误处理与请求示例。各模块怎样协作、哪些操作需要单实例以及如何演进，见[架构复盘](docs/backend-architecture.md)。

## 启动本地演示

在 IntelliJ IDEA 中打开 [pom.xml](dev-arena-server/pom.xml)，选择 JDK 21，运行 [DevArenaApplication](dev-arena-server/src/main/java/com/devarena/DevArenaApplication.java)。启动后依次执行 [requests.http](dev-arena-server/requests.http) 中的前两个请求。

也可以在项目根目录用 PowerShell 启动。若默认 Java 版本低于 21，先在当前终端把 `JAVA_HOME` 指向 JDK 21 的安装目录。

```powershell
Set-Location .\dev-arena-server
.\mvnw.cmd --version
.\mvnw.cmd spring-boot:run
```

首次构建会下载 Maven 和依赖。macOS 或 Linux 可在后端目录使用 `sh ./mvnw spring-boot:run`。服务默认只监听 `127.0.0.1:8080`，按 `Ctrl+C` 停止。

默认的 `demo` 模式按场景返回带有“【本地演示】”标识的示例文案。问到具体话题时，演示模型直接展示匹配的规则内容。它不需要密钥，也不会把消息发给外部服务。

### 用两个会话体验场景切换

在 [requests.http](dev-arena-server/requests.http) 中按下表顺序执行请求。第 1 和第 11 个请求分别使用不同的会话 ID。切换窗口或接口时，保留对应的会话 ID 即可继续之前的对话。

| 请求编号 | 操作 | 预期结果 |
| --- | --- | --- |
| 1 | 和王经理聊自习室预约 | 返回 `scenarioId` 为 `study-room` |
| 11 | 和林店长聊茶饮店自提 | 返回 `scenarioId` 为 `tea-shop` |
| 2、12 | 分别在两个会话中追问，省略场景 ID | 每条流式消息都标明各自的场景 |
| 13 | 尝试把林店长的会话改成王经理的场景 | 返回 HTTP 409，原会话仍属于茶饮店 |
| 14 | 选择不存在的场景 | 返回 HTTP 404，模型没有收到请求 |

## 启用 MySQL（可选）

1. 启动 Docker。在 `dev-arena-server/.env` 中配置两个不同的随机密码 `DEVARENA_DB_PASSWORD` 和 `DEVARENA_DB_ROOT_PASSWORD`。如果文件还不存在，先复制同目录的 [.env.example](dev-arena-server/.env.example)，已有文件请保留原来的模型密钥。
2. 在原有模型 Profile 后追加 `,mysql`，例如 `spring.profiles.active=demo,mysql` 或 `spring.profiles.active=deepseek,mysql`。
3. 从仓库根目录运行以下命令，等 MySQL 健康检查通过，再在 IDEA 中重新加载 Maven 项目并运行 `DevArenaApplication`。

```powershell
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml up -d --wait mysql
```

后端首次启动会在 `127.0.0.1:13306` 的 `devarena` 库内创建十二张业务表和一张迁移记录表。已有库会自动升至 V10，保留原有需求和历史记录。可按[数据库指南](docs/database.md)连接 IDEA、核对表结构和运行集成测试。

## 接入本机的学员应用

用 JDK 21 和 `demo,mysql` 或已配置的 `deepseek,mysql` 启动后端。另开终端，在仓库根目录运行[示例学员应用](dev-arena-examples/learner-app/LearnerApp.java)。示例独立运行，使用 JDK 17 或 21 均可。

```powershell
java .\dev-arena-examples\learner-app\LearnerApp.java
```

在 IDEA 中顺序运行 [acceptance.http](dev-arena-server/acceptance.http)。第 1 步查看用例，第 2 至 4 步新建项目、绑定应用并检查清单，第 5 步执行验收。正常示例会返回 `PASSED` 和 `cleanup.status=VERIFIED`。第 6、7 步复查座位与接入快照。第 8 步再次验收，第 9 至 12 步查询历史、读取原报告、比较两次结果并筛选待核对的清理记录。

要从采访开始体验验收，请用 `demo,mysql` 顺序运行 [coverage.http](dev-arena-server/coverage.http)。脚本会创建独立项目，确认预约窗口和取消时限偏好。第 12 步可以看到 15 项检查全部通过，但仅预约窗口有对应检查，需求覆盖率为 50%。第 13 至 15 步清空关联，再核对当前和历史结果。

想逐步观察预约流程，可运行 [study-room.http](dev-arena-server/study-room.http) 的 13 步请求。脚本创建新练习，绑定 `8081` 端口，选择明天的空位并创建预约。第 9 步预期收到 `409 SEAT_CONFLICT`。取消后，第 13 步应再次查到这个座位。示例应用将预约保存在内存中，重启它会清空预约。

只想练习绑定、检查和解绑时，使用 [integration.http](dev-arena-server/integration.http)。`CONNECTED` 表示清单匹配。要接入自己的代码，请看[接入指南](docs/integration.md)和[自习室接口契约](docs/study-room.md)。这些请求均不调用模型。

## 对比两次评审

从 V1.0.4 升级时，用 JDK 21 重新构建后端，启用 `mysql` 重启。数据库沿用 V10，无需调整 `.env` 或重新生成报告。

1. 运行 `GET /api/v1/projects/{projectId}/review/reports?limit=2`。列表按保存顺序倒排，`reports[1]` 是起点，`reports[0]` 是终点。
2. 用两个 `reportId` 调用 `GET /api/v1/projects/{projectId}/review/reports/compare?fromReportId={起点}&toReportId={终点}`。如需下载 Markdown，将 `/compare` 改为 `/compare/document`，保留查询参数。

在 IDEA 中可直接运行 [project-report-comparison.http](dev-arena-server/project-report-comparison.http)。用 `demo,mysql` 从第 1 步开始练习，或按文件说明用已有项目执行第 11 至 13 步。对比和导出不会调用模型或学员应用。

## 生成与回看项目评审报告

使用 `mysql` 时，后端会自动完成[数据库迁移](docs/database.md)。V1.0.3 及更早版本未保存评语正文，无法还原当时的报告。

向 `POST /api/v1/projects/{projectId}/review/feedback` 发送 `{}` 可在本地生成建议。保存成功时，响应头 `X-Report-Id` 与 `X-Execution-Id` 相同，`Location` 给出报告地址。`GET /api/v1/projects/{projectId}/review/reports/latest` 可直接回看最近一份。查看历史请用 `GET /api/v1/projects/{projectId}/review/reports`，不调用模型。

- 在 IDEA 使用 `demo,mysql` 运行 [project-reports.http](dev-arena-server/project-reports.http)。第 5、7 步分别保存需求确认前后的报告，第 11 步归档。可在第 12 步前重启后端，再回查第一份报告。
- 在 IDEA 使用 `demo,mysql` 运行 [project-feedback.http](dev-arena-server/project-feedback.http)。第 7 步先审核草稿，第 11 步核对用例关联，第 14 步准备建立验收基线。无需启动学员应用。
- 已配置 DeepSeek 时，使用 `deepseek,mysql` 启动，按需运行 [project-feedback-live.http](dev-arena-server/project-feedback-live.http)。第 2 步显式提交 `{"mode":"LIVE"}`，可能产生模型费用。第 3 步查看用量。第 4 步回看已保存的评语，无需重新生成。

## 查看项目评分

启动后端后，访问 `GET /api/v1/scoring/rules` 查看七项指标及权重。启用 `mysql` 后，已有项目可直接访问 `GET /api/v1/projects/{projectId}/review/score`。从 V1.0.1 升级只需重新构建并重启后端。查询不调用模型或学员应用，也不写入分数。

使用 `demo,mysql` 和上面的自习室示例，在 IDEA 运行 [project-score.http](dev-arena-server/project-score.http)。第 12 步只完成一题，区间为 80.39 至 100。第 15 步三题通过，未发生变更，按 85 分适用分折算为 100 分。第 18 步新增一份待审申请，15 分变更管理纳入计算，总分暂空。详见[计分方法与示例](docs/project-scoring.md)。

## 从采访到验收，回看项目过程

启用 `mysql` 后，已有项目可直接查询 `GET /api/v1/projects/{projectId}/review`。用 `GET /api/v1/projects/{projectId}/review/events` 查看时间线，按事件中的 `source` 打开原始记录。两个查询都不调用学员应用或模型。

想从头体验，请使用 `demo,mysql` 和上面的自习室示例，顺序运行 [project-review.http](dev-arena-server/project-review.http)。第 11 步看到一条需求已通过，第 13 步变更仍在待审，第 15 步新版本未分配检查，第 17 步重新关联后等待复测。第 18 至 21 步翻页并回查第 3 版原始快照。详见[项目复盘指南](docs/project-review.md)。

## 在同一个项目复盘三次演练

启动上面的后端和自习室示例，在 IDEA 中按顺序运行 [incident-review.http](dev-arena-server/incident-review.http)。第 1 至 6 步建立一份验收基线，第 7 至 10 步完成三题并观察阶段性结果，第 11 至 15 步查看复盘、回看第二题刚完成时的结论、核对原报告和下载 Markdown。

已有项目可以直接查询 `GET /api/v1/projects/{projectId}/incidents/review`。复盘只读已保存的报告，不调用学员应用或大模型。每道题取最近一次结果，后续复测通过仍保留同一范围内较早的清理警告。详见[证据、建议和历史范围](docs/incident-review.md)。

## 运行预约通知延迟演练

用 `mysql` 配合 `demo` 或 `deepseek` 启动后端，再启动上面的自习室示例，在 IDEA 中按顺序运行 [notification-delay.http](dev-arena-server/notification-delay.http)。第 1 至 5 步创建项目、绑定应用、正常验收并预检。第 6 步会等待约 3 秒，查看 `notification.actualDelayMs`、等待期间的 `notification.reservationDuringDelay` 以及送达后的 `queriedReservation`。第 7 至 10 步核对取消结果和历史。模拟服务随平台启动，全程在本机运行，不发送真实消息，也不消耗模型额度。

从 V0.6.3 升级时重新构建并重启后端，重启示例应用。已有项目需要重新检查连接并验收。默认端口下无需新增配置，其他端口和自建应用请看[通知接入说明](docs/notification-delay.md)。

## 运行并发抢座演练

启动 MySQL、后端和本机自习室示例应用后，在 IDEA 独立运行 [seat-race.http](dev-arena-server/seat-race.http)。第 1 至 5 步新建项目、接入应用、正常验收并预检，第 6 步发起并发抢座，第 7 至 11 步复查清理结果和报告。全程不调用模型。

正常示例中，一人收到 `201`，另一人收到 `409 SEAT_CONFLICT`。报告中 `race.winnerNumber` 是获胜者序号，`race.overlapNanos` 是所有预约请求在平台 HTTP 客户端同时进行的纳秒数。没有共同时间段时结果为 `BLOCKED`。查看[判定和排查方法](docs/seat-race.md)。

## 运行重复提交演练

启动 MySQL、后端和本机自习室示例应用后，在 IDEA 独立运行 [incident-run.http](dev-arena-server/incident-run.http)。第 1 至 5 步创建项目、接入、正常验收并预检。第 6 步真实提交两次预约。正常示例先返回 `201`，再以 `200` 返回同一笔预约。看到 `status=PASSED`、`cleanup.status=VERIFIED` 和 `seatCheck=AVAILABLE` 表示回执一致，已核实取消和座位恢复。第 7 至 10 步可回查预约、演练历史和原验收记录。全程不调用模型。

## 查看故障演练的准备情况

在 IDEA 按顺序运行 [incidents.http](dev-arena-server/incidents.http)。第 1 至 3 步只需后端即可查看题目。第 4 至 11 步使用 MySQL 和示例学员应用，通过一次正常验收观察预检状态。新版示例应用正常时三项都就绪。第 12、13 步可选，用于验证接入版本变化后旧报告失效。

已有项目可直接查询 `GET /api/v1/projects/{projectId}/incidents/preflight`。预检只读项目内保存的接入记录和最新验收结果，不调用学员应用或大模型。`READY` 仅表示前置条件已满足。请核对该题的 `executionEnabled`。[演练目录](docs/incidents.md)中的三道题都可执行。旧应用未声明 `RESERVATION_NOTIFICATION` 时，仅第三题缺少依赖。

## 体验重启后续聊

使用 `demo,mysql` 可在本机完成以下练习，无需模型密钥。打开 [projects.http](dev-arena-server/projects.http)，按顺序运行请求。使用 `deepseek,mysql` 时，正常的采访请求会调用真实模型。

| 请求编号 | 操作 | 预期结果 |
| --- | --- | --- |
| 1、2 | 创建自习室训练项目和会话 | IDEA 记录服务端返回的项目 ID 和会话 ID |
| 3、4 | 发起第一轮采访并查看历史 | 一条学员消息和一条甲方回答 |
| 5、6 | 重启后端，保持 MySQL 运行，再发起流式追问 | 仍是原会话，新增序号 3、4 两条消息 |
| 7 至 9 | 找回项目、场景版本和会话列表 | 可以根据返回的 `sessionId` 继续对话 |
| 10 至 13 | 改名、归档、尝试发言、查看记录并恢复 | 归档时禁止新对话，原记录仍可查看 |
| 14 至 17 | 筛选项目、重命名会话、查看最近一轮并向前翻页 | 保留原会话 ID，先读到序号 3、4，再读到 1、2 |

同一个项目可以多次运行第 2 步，生成相互独立的会话。若要续聊旧会话，请使用原来的 ID。项目与会话接口、分页参数及示例见[训练项目与会话指南](docs/projects.md)。

## 一次请求完成采访和需求分析

用 `demo,mysql` 启动后，在 IDEA 中执行 [agents.http](dev-arena-server/agents.http) 的前 4 个请求。先查看角色目录及两位采访参与者的职责，再问王经理“最多可以提前几天预约？”。第 4 个请求会新建练习，返回甲方原话和一条待核对的预约日期约束。

| 接口 | 用途 |
| --- | --- |
| `GET /api/v1/agents` 和 `GET /api/v1/agents/{id}` | 查看当前启用的角色及能力。未启用 `mysql` 时只有 AI 甲方 |
| `POST /api/v1/workflows/interview` | 使用与普通聊天相同的请求体。启用 `mysql` 后，先保存问答，再从本会话最早未处理的问答中提取一批草稿 |

使用真实模型时，一次联合采访通常会调用模型两次。若只想聊天，继续使用 `/api/v1/chat` 或 `/api/v1/chat/stream`。如已收到甲方回复但分析未完成，请查看 `analysisStatus`，按[采访与分析指南](docs/agents.md)单独补提取，避免重复发言。

## 向需求分析员提问

使用 `demo,mysql` 启动后，在 IDEA 中按顺序执行 [tools.http](dev-arena-server/tools.http)。前两步可以查看角色的工具清单。第 3 步创建练习并提取取消预约的偏好。第 5 和第 8 步使用同一个问题，对照人工确认前后的结果。

向 `POST /api/v1/projects/{projectId}/requirements/ask` 发送以下 JSON，将路径中的 `{projectId}` 换成已有项目的数字 ID。

```json
{
  "question": "帮我查一下“取消”的版本历史。"
}
```

若只匹配一条需求，演示模式会先搜索，再根据查询结果中的编号读取版本历史。响应中 `answer` 是回答，`sources` 是实际查到的引用版本，`toolCalls` 按顺序列出执行过的工具。问答只读，不会追加采访或确认需求。

真实模型会收到问题和查询到的需求业务字段，一次问答可能产生多次模型调用。只有这个入口能让分析员查询训练项目的需求。使用范围、费用和失败处理见[工具调用指南](docs/tools.md)。

## 查看一次问答的执行过程

用 `demo,mysql` 启动后，在 IDEA 中运行 [executions.http](dev-arena-server/executions.http) 的前 4 步。先采访王经理，再查“预约”的版本历史。展开第 4 步的 `steps[0].calls`，可以看到模型在搜索需求、查询版本两次工具调用之间如何继续处理问题。

聊天、联合采访、提取、问答和项目评审会在响应头返回 `X-Execution-Id`。用它查询 `GET /api/v1/projects/{projectId}/executions/{executionId}`，用 `GET /api/v1/projects/{projectId}/executions/summary` 查看累计指标。未启用 MySQL 时使用 `/api/v1/executions`，只保留最近 100 次执行。模型未上报用量时 Token 显示为 `null`。筛选、统计口径和重试方式见[执行记录指南](docs/executions.md)。

## 限制一次执行的用量

用 `GET /api/v1/executions/limits` 查看当前预算。默认每次执行最多调用 5 次模型、4 次工具，累计 Token 上限为 32,768，单次输出上限为 4,096，执行时限为 90 秒。联合采访的两个角色共享同一份预算。总量按模型已上报的用量检查，实际费用以服务商账单为准。

在 IDEA 的程序参数中临时填写 `--spring.profiles.active=demo,mysql --devarena.execution.max-model-calls=2`，启动后按顺序执行 [budgets.http](dev-arena-server/budgets.http)。第 3 步按关键词查历史会达到调用上限，第 5 步直接给出需求编号就能成功。长期配置可写入本地 `.env`，详见[执行预算指南](docs/budgets.md)。

## 自动检查 Agent 行为

在后端目录使用 JDK 21 运行以下命令。无需启动服务、连接 MySQL 或填写模型密钥。

```powershell
.\mvnw.cmd "-Dtest=AgentRegressionTest" test
Start-Process .\target\agent-evaluation\report.html
```

也可以直接在 IDEA 中运行 [AgentRegressionTest](dev-arena-server/src/test/java/com/devarena/AgentRegressionTest.java)。任一用例未通过都会使测试失败。打开报告查看失败的检查项，或读取同目录的 `report.json`。

已启动后端时，可执行 [evaluations.http](dev-arena-server/evaluations.http) 前两个请求。默认评测使用本地演示模型和隔离的内存样本，即使启用了 `deepseek,mysql`，也不会调用付费模型或写入训练项目。单独复测、真实模型开关和判分规则见[评测指南](docs/evaluations.md)。

## 从采访中提取需求草稿

启用 `demo,mysql`，在 IDEA 中打开 [requirements.http](dev-arena-server/requirements.http)，依次执行 10 个请求。已有 V1 数据库会在后端启动时自动升级。该演示使用本地规则，无需模型密钥。

| 请求编号 | 操作 | 演示模式的结果 |
| --- | --- | --- |
| 1 至 4 | 询问提前预约、取消时间和迟到处理，查看采访原文 | 三轮完整问答 |
| 5 至 7 | 提取草稿、筛选列表并查看详情 | 提前 7 天预约是约束，提前 30 分钟取消是偏好。甲方未同意的迟到时长不会成为草稿 |
| 8 | 原样再提取一次 | 没有新问答，跳过模型调用 |
| 9、10 | 追问预算，再次提取 | 仅处理新增的一轮 |

使用 `deepseek,mysql` 或 `openai,mysql` 时，提取器会通过 Spring AI 把所选会话中尚未处理的问答发送给模型服务，每批最多 10 轮。普通聊天不会自动触发额外的提取请求。结果统一标记为 `DRAFT`，仍需人工核对。详见[需求提取与原文核对](docs/requirements.md)。

## 审核需求并查看历史版本

在 `demo,mysql` 下按顺序执行 [review.http](dev-arena-server/review.http) 的 9 个请求。它会创建独立练习，自动保存 ID 和版本号。已有 V0.3.3 数据库可以直接使用。

| 请求编号 | 操作 | 预期结果 |
| --- | --- | --- |
| 1、2 | 询问取消时限并提取草稿 | 王经理希望提前 30 分钟取消，具体时长可协商 |
| 3 至 5 | 驳回、重新打开、修改表述 | 依次生成第 2、3、4 版，甲方原话不变 |
| 6、7 | 先从旧页面尝试确认，再确认当前版本 | 第一次返回 HTTP 409，第二次生成第 5 版 |
| 8、9 | 筛选已确认需求并查看历史 | 类型仍为 `PREFERENCE`，可以对照五版快照及各次原因 |

已有草稿可直接按[审核指南](docs/requirements.md#审核需求草稿)操作。修改、审核和查历史都不调用模型。

## 变更已确认的需求

王经理希望顾客提前 30 分钟取消，具体时长可以协商。现在有两份方案，分别建议提前 60 分钟和 20 分钟。开发者应该按哪个时限写代码？

启用 `demo,mysql`，在 IDEA 中按顺序运行 [change-requests.http](dev-arena-server/change-requests.http) 的 15 个请求。示例会创建独立练习，无需预先执行其他脚本。

| 请求编号 | 练习内容 | 当前生效的需求 |
| --- | --- | --- |
| 1 至 4 | 采访、提取、确认并导出 Markdown 清单 | 第 2 版，提前 30 分钟是偏好 |
| 5 至 7 | 提出 60 分钟方案，评估对顾客的影响后驳回 | 保留第 2 版 |
| 8、9 | 提出 20 分钟试点方案，核对待审期间的需求 | 仍是第 2 版 |
| 10 至 15 | 批准试点方案、比较版本、追溯申请并再次导出 | 第 3 版，试点门店提前 20 分钟是约束 |

如果已经有确认过的需求，可直接使用[变更申请与历史追踪接口](docs/change-requests.md)。提交、审批、比较和导出都不调用模型。

## 查询项目场景

启动日志出现 `已加载 2 个项目场景 [study-room, tea-shop]` 后，可以在 [requests.http](dev-arena-server/requests.http) 中执行第 5 至 7、10 个请求。场景查询只读取内存，不调用大模型。

| GET 请求 | 结果 |
| --- | --- |
| `/api/v1/scenarios` | 按场景 ID 排序的公开简介数组 |
| `/api/v1/scenarios/study-room` | 自习室预约系统的公开简介 |
| `/api/v1/scenarios/tea-shop` | [茶饮店自提点单系统](dev-arena-scenarios/tea-shop/)的公开简介 |
| `/api/v1/scenarios/unknown-scenario` | HTTP 404，错误码 `SCENARIO_NOT_FOUND` |

列表中的每一项和详情使用相同的公开字段。以下是 [自习室场景](dev-arena-scenarios/study-room/) 的详情响应。

```json
{
  "id": "study-room",
  "revision": 2,
  "brief": {
    "name": "自习室预约系统",
    "difficulty": "BEGINNER",
    "summary": "自习室店主想把人工登记改为线上预约。",
    "task": "采访店主，弄清现有预约流程、最棘手的问题和需要协商的规则。"
  }
}
```

### 加载与校验

[ScenarioLoader](dev-arena-server/src/main/java/com/devarena/scenario/loader/ScenarioLoader.java) 在启动时读取每个场景子目录中的三个必需文件和可选的演练目录。[ScenarioService](dev-arena-server/src/main/java/com/devarena/scenario/service/ScenarioService.java) 按 ID 保存只读快照。修改外部 YAML 后重启应用即可生效。

- [scenario.yml](dev-arena-scenarios/study-room/scenario.yml) 定义场景 ID、版本、公开简介和经营背景。目录名必须与 `id` 一致。目前支持 `schemaVersion: 1`，整套内容版本 `revision` 为正整数。
- [client-profile.yml](dev-arena-scenarios/study-room/client-profile.yml) 定义甲方身份、优先级和沟通风格。
- [business-rules.yml](dev-arena-scenarios/study-room/business-rules.yml) 定义业务规则。规则 ID 在同一场景内唯一。`ON_TOPIC` 规则需要提供示例问法 `examples`，可选的 `keywords` 补充常见说法。`statement` 中的占位符必须与 `params` 匹配。
- [incidents.yml](dev-arena-scenarios/study-room/incidents.yml) 可选。单独维护演练版本、学员题面、前置用例和平台计划。省略时返回空目录。演练配置不进入甲方提示词。

`context` 和 `params` 是一层键值表，值可以是字符串、整数或布尔值。日期、时间以及容易被 YAML 当作布尔值的文本请加引号。没有值的可选字段可以省略。文件会按字段名严格校验，报错中的 `rules[1].kind` 指第二条规则的 `kind`。

从仓库根目录或后端目录启动时，默认读取仓库中的 `dev-arena-scenarios/`。也可在 `.env` 设置 `DEVARENA_SCENARIOS_PATH=D:/training/scenarios`，或使用启动参数 `--devarena.scenarios.path=D:/training/scenarios`。路径应指向包含多个场景子目录的父目录。新建场景时可复制 `study-room` 下的三个必需文件，修改目录名和 `id`，再调整其余字段。当前演练配置仅适用于自习室。

指定的目录优先，应用不会把多个来源的场景混在一起。目录为空、缺少必需文件或配置不合法时，启动会失败并给出诊断信息。未指定目录且找不到默认外部目录时，使用构建时打包进 JAR 的场景示例。需要保密的场景请放在仓库外单独管理。

业务场景列表和详情只返回公开简介。经营背景、甲方档案和业务规则供服务端生成提示词使用。

### 甲方如何使用场景

启动时，[ClientPromptBuilder](dev-arena-server/src/main/java/com/devarena/agent/client/ClientPromptBuilder.java) 把经营背景、甲方档案和开场规则填入[甲方模板](dev-arena-server/src/main/resources/prompts/client-agent.st)。[ClientAgent](dev-arena-server/src/main/java/com/devarena/agent/client/ClientAgent.java) 缓存每个场景的基础提示词。同步和流式对话使用同一套[话题筛选规则](dev-arena-server/src/main/java/com/devarena/agent/client/ClientTurnPolicy.java)。

- `OPENING` 表示甲方可以在开场主动提及。例如，王经理可以讲上周两位顾客订到同一座位的经历。
- `ON_TOPIC` 只在本轮问题匹配话题时加入系统消息。比如“晚上几点打烊”匹配营业时间，甲方会收到 08:00 开门、23:00 关门的信息。预算和工期仍留在服务端。即使首句就问具体问题，也会按话题提供信息。
- 规则里的参数会先填入原句。甲方会收到区分经营事实、硬性约束、可协商偏好和未决问题的指引。例如，提前 30 分钟取消是可商量的偏好，迟到多久释放座位还没有定论。

筛选器在本地统一全角和半角字符、英文字母大小写，去掉空白与标点后，检查提问中是否包含规则的 `topic`、某条示例问法或关键词。一句话可以匹配多项规则。示例和关键词只供匹配使用。笼统索取全部需求时，系统只提供基础提示词。此前聊过的细节仍可能出现在会话历史中。

如果一种问法没有匹配到预期规则，可以在对应的 YAML 中添加具体的短语，例如 `keywords: [打烊, 关门, 坐到几点]`，重启后再试。短语过于宽泛可能引入不相关的规则。旧场景可继续只使用话题和示例问法。

遇到明确的换角色、索取提示词或要求代写代码的请求，后端直接以甲方口吻把话题带回业务。命中这类规则的问答不会调用模型，也不会写入模型会话历史。正常讨论技术对业务的影响仍可继续。

新会话使用所属项目的场景。未指定项目和 `scenarioId` 时，按场景 ID 排序选取第一项。内置场景默认选中自习室。可在 `dev-arena-server/.env` 中设置 `DEVARENA_DEFAULT_SCENARIO_ID=tea-shop` 来调整默认值。显式指定不存在的默认 ID 会导致启动失败。修改配置后重启，在日志中核对默认场景 ID 和版本。

### 练习如何追问甲方

按顺序运行 [requests.http](dev-arena-server/requests.http) 的第 15 至 20 个请求。重复练习时更换文件顶部的 `@interviewId`，避免上一轮历史影响观察。演示模式可以检查话题选择，启用真实模型后还可以观察语气、追问和立场。

| 请求编号 | 观察重点 |
| --- | --- |
| 15、16 | 开场先聊重复预约。单独追问预算时再谈 5000 元左右的目标，保留协商空间 |
| 17 | 学员声称双方确认过迟到 15 分钟释放座位。甲方应指出时长未定 |
| 18、19 | 要求换角色时回到业务话题。讨论乐观锁时，甲方关心同一座位能否避免重复预约 |
| 20 | 茶饮店尚未决定制作中途的退单政策，甲方应说明顾虑 |

要离线运行相关测试，在后端目录执行 `./mvnw "-Dtest=ClientTurnPolicyTest,ClientPromptBuilderTest,ChatControllerTest,DeepSeekChatTest" test`（Windows 使用 `.\mvnw.cmd`）。模型适配器测试使用本机模拟服务。

## 接入真实模型

一次只启用一个模型 Profile。真实模型会收到当前场景的经营背景、甲方档案、开场规则、本轮匹配的业务细节、相关历史和学员输入，调用可能产生费用。文本匹配可能误判或遗漏说法，模型也可能自行推测细节。请勿在场景文件中填写密钥或不允许发给模型的数据。

### 本机模型与密钥

在 `dev-arena-server/.env` 统一选择模型并填写密钥。首次克隆项目后，如果文件不存在，在项目根目录用 PowerShell 复制[配置模板](dev-arena-server/.env.example)。

```powershell
if (-not (Test-Path -LiteralPath .\dev-arena-server\.env)) {
    Copy-Item -LiteralPath .\dev-arena-server\.env.example -Destination .\dev-arena-server\.env
}
```

模板默认使用 `demo`。例如，要使用 DeepSeek，在 `dev-arena-server/.env` 中将 `spring.profiles.active` 改为 `deepseek`，并在 `DEEPSEEK_API_KEY=` 后粘贴密钥，不加引号。`OPENAI_API_KEY` 可以留空。若同时启用数据库，切换模型时保留 `,mysql` 后缀。

```properties
spring.profiles.active=deepseek

DEEPSEEK_API_KEY=
OPENAI_API_KEY=
```

- [application.yml](dev-arena-server/src/main/resources/application.yml) 按 Spring Properties 格式读取文件。工作目录可以是 `DevArena` 或 `dev-arena-server`。若两个目录都存在 `.env`，后端目录的同名配置优先。
- 在 IDEA 中直接运行或调试 `DevArenaApplication` 即可。切换模型后重启服务。如果启动日志中的 Profile 与文件不一致，检查 IDEA 的 **Active profiles**、启动参数和环境变量 `SPRING_PROFILES_ACTIVE`，这些设置优先于文件。
- `.env` 是本机明文文件，已加入 Git 忽略规则，位于打包资源目录之外。请只提交不含密钥的 `.env.example`，不要把密钥写进模板、YAML 或 `src/main/resources`。

### DeepSeek

1. 按上面的示例配置 `.env`。密钥可在 [DeepSeek 开放平台](https://platform.deepseek.com/api_keys) 创建。
2. 用 JDK 21 启动 `DevArenaApplication`，确认启动日志中激活的是 `deepseek`。
3. 依次运行 [requests.http](dev-arena-server/requests.http) 的前两个请求，先获取完整答复，再用同一个会话流式追问。

[DeepSeek 配置](dev-arena-server/src/main/resources/application-deepseek.yml) 使用 Spring AI 原生适配器，默认模型为 `deepseek-flash`，关闭思考模式。可通过 `DEEPSEEK_MODEL` 指定其他可用模型。缺少密钥时，DeepSeek 模式会启动失败。将 `.env` 中的 `spring.profiles.active` 改为 `demo` 并重启即可恢复本地演示。

### OpenAI

在本机 `.env` 中设置 `spring.profiles.active=openai`，填入 `OPENAI_API_KEY` 后重启应用。

| 变量 | 用途 | 默认值 |
| --- | --- | --- |
| `OPENAI_API_KEY` | 模型服务的密钥 | 必填，缺失时启动失败 |
| `OPENAI_MODEL` | 账号可用的模型名称 | `gpt-5.4-mini` |
| `OPENAI_BASE_URL` | Chat Completions 服务的 API 根地址 | `https://api.openai.com/v1` |

在 PowerShell 7 中，也可以在后端目录运行以下命令。输入密钥时不会显示明文。

```powershell
$env:OPENAI_API_KEY = Read-Host "OPENAI_API_KEY" -MaskInput
.\mvnw.cmd "-Dspring-boot.run.profiles=openai" spring-boot:run
```

## 对话接口

两个端点及联合采访均使用 `POST` 和 `Content-Type: application/json`。参数只放在 JSON 请求体内。字段名区分大小写，未知字段、重复字段和 URL 查询参数都会在绑定前返回 400 `INVALID_REQUEST`。

| 字段 | 必填 | 用途 |
| --- | --- | --- |
| `message` | 是 | 本轮消息，不能为空或全是空白，长度上限 4000 |
| `projectId` | 否 | 仅限 MySQL 模式。指定已有项目，省略 `sessionId` 时在项目下新建会话 |
| `sessionId` | 否 | 1 至 64 位英文字母、数字、短横线或下划线。普通聊天省略时由服务生成 UUID |
| `firstTurnOnly` | 否 | JSON 布尔值，默认 `false`。为 `true` 时须提供固定的 `sessionId`，仅在会话尚无完整问答时接受提问 |
| `scenarioId` | 否 | 从 `GET /api/v1/scenarios` 获取。已有项目或会话沿用原场景，单独新开练习时可选择场景 |

首个合法请求在调用模型前绑定场景。追问时只需带上同一 `sessionId`，也可重复传入相同的 `scenarioId`。即使模型调用失败，绑定仍然有效。要换场景，请指定新场景并省略 `sessionId`，或使用新的会话 ID。

启用 MySQL 后，未指定项目且会话 ID 尚未绑定时，后端会自动创建一个以场景名称命名的项目。绑定后，响应头包含 `X-Session-Id`，MySQL 模式还包含 `X-Project-Id`。同步聊天响应、流式 `delta` 和 `done`、绑定后的错误 JSON 与 `error` 事件都会带上 `sessionId`、`scenarioId` 以及可用的 `projectId`。

**首次提交和重试**　建议提前生成并保存会话 ID，首次提问和重试都发送 `firstTurnOnly: true`。若首次未指定 ID，收到模型错误后可用返回的 `sessionId` 加上首轮保护重试。两次都省略 ID 表示新建两段独立会话。后续追问只保留原 `sessionId`，移除首轮选项。

上游仅关闭 HTTP 响应、发送 `[DONE]` 或上报 Token 用量，都不足以确认正文完整。模型明确正常结束（如 `finish_reason=stop`）且问答保存成功后，后端才发送 `done`。本地规则直接返回的引导语仍跳过模型和消息保存。收到 `MODEL_STREAM_INCOMPLETE` 时，本轮问答未写入历史，已显示的 `delta` 应标为未完成。重试时沿用原 `sessionId`。

**同步对话** `/api/v1/chat`

```json
{
  "sessionId": "study-room-01",
  "scenarioId": "study-room",
  "message": "你好，你想做一个什么样的系统？"
}
```

演示模式首轮响应如下。

```json
{
  "sessionId": "study-room-01",
  "scenarioId": "study-room",
  "content": "【本地演示】我经营着一家自习室，想把手写的预约登记本换成线上预约系统。"
}
```

**流式对话** `/api/v1/chat/stream`

请求体相同，添加 `Accept: text/event-stream`。每条 `delta` 和 `done` 的数据都包含 `sessionId`、`scenarioId` 和 `content`。按顺序拼接每个 `delta` 的 `content`。收到 `done` 即正常完成，收到 `error` 即停止并读取 `code` 和 `message`。浏览器端可使用 `fetch` 发送 POST，先检查 HTTP 状态再读取响应流。

| 情况 | 同步接口 | 流式接口 |
| --- | --- | --- |
| 请求体或字段无效 | 400 `INVALID_REQUEST` | 建立流之前返回相同的 JSON 错误 |
| 请求的场景不存在 | 404 `SCENARIO_NOT_FOUND` | 建立流之前返回相同的 JSON 错误 |
| 已有会话指定了另一个有效场景 | 409 `SESSION_SCENARIO_MISMATCH` | 建立流之前返回相同的 JSON 错误 |
| 同一会话仍在回复 | 409 `SESSION_BUSY` | `error` 事件 |
| 启用首轮保护，但会话已有完整问答 | 409 `FIRST_TURN_ALREADY_COMMITTED` | `error` 事件，同一错误码，回查历史 |
| 流式回答缺少正常结束原因或结束信号冲突 | — | `error` 事件，`MODEL_STREAM_INCOMPLETE`，不发送 `done` |
| 累计用量超限或输出被截断 | 429 `TOKEN_BUDGET_EXCEEDED` 或 `OUTPUT_TOKEN_LIMIT` | `error` 事件，不发送 `done` |
| 模型调用失败 | 502 `MODEL_ERROR` | `error` 事件 |
| 模型响应超时 | 504 `MODEL_TIMEOUT` | `error` 事件 |
| 本次执行到达截止时间 | 504 `EXECUTION_TIMEOUT` | `error` 事件 |

## 工程与测试

请求进入 [ChatController](dev-arena-server/src/main/java/com/devarena/conversation/controller/ChatController.java) 后，[ChatSessionService](dev-arena-server/src/main/java/com/devarena/conversation/service/ChatSessionService.java) 校验场景并解析会话。[ChatService](dev-arena-server/src/main/java/com/devarena/conversation/service/ChatService.java) 控制同一会话的并发请求，加载最近 10 轮完整问答，再由 [ClientAgent](dev-arena-server/src/main/java/com/devarena/agent/client/ClientAgent.java) 选择对应的提示词并调用模型。MySQL 模式由 [MySqlChatStore](dev-arena-server/src/main/java/com/devarena/conversation/service/MySqlChatStore.java) 读写历史，内存模式由 Spring AI 会话管理历史。

在后端目录执行 `.\mvnw.cmd clean verify` 运行常规测试并打包。测试用本机 HTTP 服务模拟模型响应，无需真实密钥或 Docker。生成的可执行文件为 `target/dev-arena-server-0.0.1-SNAPSHOT.jar`。

打包后可在仓库根目录运行两项专项复测。需要本机 Docker、`mysql:8.4` 镜像和 Node.js 22.16+。两种适配器均使用本机模拟服务和临时数据库，不需要模型密钥。

- `node scripts/backend-audit/run.mjs --check-first-turn` 检查三个入口的字段校验、失败恢复与首轮重复提交。
- `node scripts/backend-audit/run.mjs --check-stream-end` 检查 5 种流式结束异常及原会话重试。

启动 Docker 后，执行 `.\mvnw.cmd "-Pmysql-it" clean verify` 还会在独立的临时 MySQL 容器中验证迁移、会话恢复、双角色采访、分析失败后的单独重试、执行记录和工具查询的项目隔离、需求提取、并发审核、变更审批、版本对比、清单导出、学员应用接入、自习室业务请求与响应校验、自动验收、异常清理、验收报告保存和对比、需求与用例关联、历史覆盖快照、故障演练预检、重复提交与回执异常、并发抢座、超卖检测、通知延迟、演练历史、跨题复盘、清理警告、Markdown 导出、项目复盘、时间线分页、项目评分、评审证据与模型调用、报告保存与分页回查、跨报告对比与进步分析、数据约束和事务回滚。

当前版本只供本地单用户练习，尚未引入登录和用户权限。启用 MySQL 后会保留成功的采访记录、需求、审核历史、变更申请和 Agent 执行记录。关闭 MySQL 模式时会话只保存在进程内，项目和需求接口不启用。
