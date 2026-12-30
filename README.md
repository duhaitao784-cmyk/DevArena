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

打开 [Java 实战指南（8091）](http://127.0.0.1:8091/guide#study-room)，复现「超出预约窗口」失败，修复后[重建学员应用](docs/local-demo.md#启动-java-实战环境)并复测。对照[两轮报告](docs/images/study-room-comparison-v1.2.1.png)，确认通过项从 **14/15** 变为 **15/15**。

![DevArena 场景大厅中的自习室预约和茶饮店自提点单](docs/images/scenario-library.png)

## 文档

- **练习** · [本地启动与排错](docs/local-demo.md) · [工作台操作](dev-arena-web/README.md) · [从访谈到项目评审](docs/workbench-acceptance.md)
- **开发** · [后端与模型配置](dev-arena-server/README.md) · [接口索引](docs/backend-api.md) · [接入自己的应用](docs/integration.md) · [更新日志](CHANGELOG.md)
