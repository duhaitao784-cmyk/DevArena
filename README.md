# <img src="dev-arena-web/public/arena.svg" alt="" width="36" height="36" align="middle"> DevArena

DevArena 是一个在本地运行的软件工程实战平台。你可以向 AI 甲方追问业务规则，确认需求后动手写代码，再通过验收报告找出遗漏。

- **自习室预约**　运行 15 项自动验收用例，演练重复提交、并发抢座和通知延迟。
- **茶饮店自提点单**　练习需求访谈和应用清单检查。

## 用 Docker 一键启动

下载并解压仓库，启动 Docker。首次构建需要联网，无需配置模型密钥。Windows 用户可双击 [demo.cmd](demo.cmd)，各平台也可在仓库根目录运行以下命令。

```sh
docker compose up -d --build --wait
```

打开 [场景大厅（8090）](http://127.0.0.1:8090/)，跟着[自习室五步练习](http://127.0.0.1:8090/guide#study-room)新建项目。向王经理提问「最多可以提前几天预约？」再根据回答确认需求，关联用例并运行验收。

演示版使用参考应用。运行 `docker compose stop` 可停止服务并保留练习记录。

## 用 Java 修好第一条预约规则

门店规定最多提前 7 天预约，系统却接受了第 8 天的请求。试着修复 [`BookingWindow.allows`](dev-arena-starters/study-room-starter/src/main/java/com/devarena/studyroom/BookingWindow.java)。

- **IDEA 自测**　用 JDK 17 或 21 打开 [Spring Boot 学员模板](dev-arena-starters/study-room-starter/README.md)，运行 [BookingWindowExercise](dev-arena-starters/study-room-starter/src/test/java/com/devarena/studyroom/BookingWindowExercise.java)。
- **工作台验收**　修改代码前，先在仓库根目录启动练习版。它与演示版分别保存项目和报告。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait
```

打开 [Java 实战指南（8091）](http://127.0.0.1:8091/guide#study-room)，新建自习室项目，问王经理「能不能预约下个月的座位？」跟着工作台的任务指引复现问题，卡住时逐条查看[分级提示](docs/images/study-room-hints-v1.2.2.png)。修改后[重建学员应用](docs/local-demo.md#启动-java-实战环境)，回到原项目点「检查连接」，再验收。

| 练习阶段 | Java 边界自测 | 平台验收 |
| --- | --- | --- |
| 初始模板 | 4/8 | 14/15 |
| 只修好预约上限 | 6/8 | 15/15 |
| 同时正确处理过去的时间与可预约的最后一天 | 8/8 | 15/15 |

两组检查全部通过并确认清理后，工作台会显示「练习完成」。可以[对比修复前后的两轮报告](docs/images/study-room-comparison-v1.2.2.png)，也可以点「重新练习」，旧项目和成绩会保留。

![自习室初始模板的 Java 自测和平台验收结果](docs/images/study-room-practice-v1.2.2.png)

## 接到王经理的来信

自习室项目通过验收、确认清理后，王经理会主动发来新需求。使用 Java 实战模板时，还需要 **自测 8/8**，应用上限与项目一致。点「查看任务」，问问王经理为什么要改、之前订好的座位怎么办。选择已确认的预约上限需求，写明变更原因和影响分析，再决定是否批准。

![自习室项目收到王经理的寒假订座来信和任务进度](docs/images/client-letter-v1.3.1.png)

读完[甲方来信与三轮交付](docs/client-tasks.md)，可以在同一个实战项目里练习把上限从 7 天延长到 10 天、恢复到 7 天，再缩短到 3 天。每次都要重新关联边界用例、修改应用、验收并交付。

## 平台验收 15/15，王经理为什么还要返工？

如果只把查空位的上限改成 10 天，顾客能看到第 10 天的空位，点「预约」却会收到超限提示。点「向王经理交付」，王经理会在训练应用里实际试订，告诉你在哪一步遇到了问题。修好后重新验收，再次交付，就能对照两轮回执。

![第 10 天能查到空位却订不了，王经理给出返工意见和复测入口](docs/images/client-rework-v1.3.2.png)

跟着[交付验收与反馈练习](docs/client-delivery.md)可以在 8090 复现这个例子，也可以用 8091 的 Java 模板检查旧预约是否仍然有效。演示和实战都能离线给出反馈，无需模型密钥。

## 这次返工，学到了什么？

收到返工意见时，在「项目复盘 → AI 评审」生成一份本地评审。修好下单并再次交付后，再生成一份。打开「评审对比」，看看「最后一天订座」在哪次试订通过、下次该补哪条测试。两次平台验收都可以是 15/15，甲方的结论和练习建议却不同。

![甲方交付表现，首次未通过，重新交付后解决了一个问题](docs/images/delivery-performance-v1.3.3.png)

跟着[甲方交付复盘与 AI 项目评审](docs/delivery-review.md)回查两次回执、理解首次和最终通过率，导出成长报告。交付表现独立统计，项目评分沿用原有规则。

## 修完代码，先把这一题跑一遍

在 AI 评审的「交付练习建议」中点 **开始回归练习**。例如「最后一天订座」会先查空位，再用同一座位下单。修复前可以复现超限错误，修复后能核对下单成功和试订清理结果。练习不调用模型。

[项目错题本](docs/regression-practice.md)会保留原来的失败证据，按当前审批和接入版本重新出题。可以反复练习，确认修复后再用合格的平台报告向王经理交付。

![第 2 次练习中，查询和订座均已通过，试订已取消，王经理来信仍待交付](docs/images/regression-verified-v1.3.4.png)

## 这次修复，影响了以前通过的题吗？

交付前从王经理来信打开[回归清单](docs/regression-batches.md)，勾选「最后一天订座」和「超限订座」等曾经返工的题目，按顺序批量复测。普通失败会继续下一题，试订清理存疑时会暂停。对比上次批次，可以看到修复结果和两次使用的应用版本。

[查看手机上的失败回执](docs/images/regression-batch-mobile-v1.3.5.png) · [查看修复后的批次对比](docs/images/regression-batch-v1.3.5.png)

## 让一次需求变更改变验收结果

假期将至，王经理希望把预约上限从 7 天延长到 10 天。在自习室项目选中已确认的需求，点「申请变更」，勾选「同步调整预约上限」。批准后，平台会查询第 10 天的空位，并检查第 11 天是否被拒绝。

同一份 7 天代码会从 **15/15 变为 14/15**。打开[进阶练习](docs/booking-window-changes.md)，先用参考应用复现，再用 Java 模板修好新边界。[升级已有项目](docs/local-demo.md#停止恢复与升级)时保留原来的数据卷。

![调整上限后，对比报告将两项新边界标为验收规则变化](docs/images/booking-window-comparison-v1.3.0.png)

## 文档

- **练习** · [本地启动与排错](docs/local-demo.md) · [工作台操作](dev-arena-web/README.md) · [从访谈到项目评审](docs/workbench-acceptance.md)
- **开发** · [后端与模型配置](dev-arena-server/README.md) · [接口索引](docs/backend-api.md) · [接入自己的应用](docs/integration.md) · [更新日志](CHANGELOG.md)
