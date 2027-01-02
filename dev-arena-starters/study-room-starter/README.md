# 自习室预约 · Java 实战模板

王经理收到了一笔十天后的预约。你的第一份交付是修好预约时间校验，让查空位和创建预约执行同一条规则。

**从 [BookingWindow.java](src/main/java/com/devarena/studyroom/BookingWindow.java) 开始。** 只需改 `allows(now, start)`。打开 [BookingWindowExercise.java](src/test/java/com/devarena/studyroom/BookingWindowExercise.java) 就能在 IDEA 中自测。模板带有 Spring Boot、Maven Wrapper 和独立的内存日程表，可以单独复制这个目录练习。无需启动 DevArena、安装 MySQL 或配置模型密钥。

## 先问王经理

使用工作台时，在自习室新项目里问「最多可以提前几天预约？」留意最后一天的计算方式。独立练习时，直接看下面的交付标准。

| 边界 | 应有的结果 |
| --- | --- |
| 昨天，或者今天已经过去的开始时间 | 拒绝 |
| 开始时间正好是现在 | 允许 |
| 今天到第 7 天，包含最后一天的晚间时段 | 允许 |
| 第 8 天及以后 | 拒绝 |

传入的两个参数都是上海门店的当地时间。王经理按**自然日**计算，从今天算第 0 天。例如现在是 12 月 29 日上午 10:30，次年 1 月 5 日晚上 21:00 仍在窗口内。考虑跨月和跨年，不要在方法里重新读取系统时间。营业时间另由 [TimeSlot](src/main/java/com/devarena/studyroom/TimeSlot.java) 校验。

## 在 IDEA 中编写和自测

1. 在 IDEA 选择「打开」，选这个目录的 [pom.xml](pom.xml)，作为独立 Maven 项目导入。选 JDK 21 或 17，等待依赖下载完成。
2. 运行 `BookingWindowExercise`。初始代码暂时接受所有开始时间，8 项中有 4 项失败。先看每项的输入和预期，再修改 `BookingWindow.allows`。
3. 重新运行练习，目标为 8 项全通过。再运行基础测试，确保预约、冲突、取消和通知仍然正常。测试会启动随机本机端口，不占用 8081。

也可以在本目录使用终端。首次运行需联网下载 Maven 和依赖。

| 操作 | Windows PowerShell | macOS 或 Linux |
| --- | --- | --- |
| 16 项基础测试 | `.\mvnw.cmd test` | `sh ./mvnw test` |
| 8 项练习自测 | `.\mvnw.cmd "-Dtest=BookingWindowExercise" test` | `sh ./mvnw -Dtest=BookingWindowExercise test` |
| 修复后一起跑 | `.\mvnw.cmd "-Dtest=*Test,BookingWindowExercise" verify` | `sh ./mvnw '-Dtest=*Test,BookingWindowExercise' verify` |

已经安装 Maven 时可以用 `mvn` 替代 Wrapper。默认 `test` 只运行基础测试，允许你在做题前确认工程正常。练习自测需单独点名。**练习自测和平台验收应当都通过**，工作台的 15 项业务检查没有逐一验证过去的时间。

## 用工作台复现与复测

### 方式一　完整仓库和 Docker

在 DevArena 仓库根目录运行以下命令。需要支持 Linux 容器、`--wait` 和 `!override` 的 Docker Compose。首次构建会联网下载镜像和依赖。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait
```

1. 打开 [Java 实战五步练习](http://127.0.0.1:8091/guide#study-room)，新建自习室项目。到「接入验收」保留预填地址，点「绑定应用 → 检查连接」。初始应用版本应为 `1.3.5`，Java 自测应通过 **4/8**。工作台上的「练习步骤」可以复制命令，遇到困难可逐条查看「分级提示」。
2. 点「开始验收 → 确认验收」。初次应有 **14/15** 通过。展开「超出预约窗口」，检查为什么平台预期 `422 OUTSIDE_BOOKING_WINDOW`，实际却收到成功响应。确认两笔测试预约已经清理。
3. 修改当前仓库中 `dev-arena-starters/study-room-starter` 下的代码。完成自测后，在**仓库根目录**执行下方命令。Docker 读取的是这个目录里的源码，保持 IDEA 中的独立进程关闭即可。
4. 等应用重新就绪，回原项目点「检查连接」，再开始验收。目标为 **Java 自测 8/8、平台验收 15/15 且清理已确认**。在验收历史中选首轮，点「设为基准」，打开新报告并点「与基准对比」。预期修复 1 项、退化 0 项。接着可练习重复提交、并发抢座和通知延迟。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait --no-deps study-room
```

**如何读报告**　模板每次启动时在独立日程表上运行与 IDEA 自测相同的 8 项检查。工作台读取运行中应用的结果，不读取本机文件或 IDEA 测试日志。只修复预约上限时，平台可能已通过 15/15，但昨天和今天已过去的时段仍有问题，自测只通过 6/8。展开报告中的「Java 边界自测」核对输入和预期。自测不计入项目评分。

如果某项显示「异常」，请在 IDEA 运行 `BookingWindowExercise` 看具体错误和行号。工作台只接收各项结果，调试信息留在本机。修好后重建应用、检查连接，再验收。

**进阶练习**　通过初始练习后，打开[王经理来信](../../docs/client-tasks.md)，先问清已有订单如何处理，选择已确认的预约上限需求，提交并[批准把上限改到 10 天](../../docs/booking-window-changes.md)。给新版需求重新关联两项边界用例，用原来 7 天的应用先验收。预期「预约窗口末日」失败。把 [BookingRules.java](src/main/java/com/devarena/studyroom/BookingRules.java) 中的 `MAX_DAYS_AHEAD` 改为 10，并让 `BookingWindow.allows` 使用它。自测和 HTTP 示例会按新值检查第 10 天和第 11 天。重建后重新检查连接再验收，目标为 8/8、15/15 且清理已确认。修改学员代码不会更改平台上限。回到来信点「向王经理交付」。[王经理会实际试订](../../docs/client-delivery.md)，确认两个边界、重复提交和原单回查。若收到返工意见，修复后复测，用新合格报告重交。通过后可以继续练习恢复 7 天和缩短到 3 天。

**回归练习**　收到返工意见后生成[项目评审](../../docs/delivery-review.md)。如果评审建议复测「最后一天订座」，修复并重建应用，点「检查连接」，再从评审中启动练习。平台只执行这一项和必要的前置检查，例如先查第 10 天的空位，再实际订座。试订后平台会尝试取消并核对清理结果。若提示清理待复核，先在原进程中按请求编号核对，暂勿重启或重复下单。练习通过不会改写原交付回执。仍需重新验收，拿到新的合格报告后再向王经理交付。

**交付前复测**　有多个返工项时，在[回归清单](../../docs/regression-batches.md)勾选要复测的题目，核对当前上限和模板版本，确认后按顺序执行。对比上次批次，确认原来失败的题目已经修复。清理存疑时会暂停，未开始的题不计练习次数。

**保留旧单**　模板在独立日程表中为原上限 1 至 30 天分别准备一笔已确认预约，用 `find` 和原请求的 `create` 检查回查与重放。交付按变更前的上限选取 `bookingWindow.existingOrders` 中的一项。比如 10 天缩短到 7 天时，第 10 天的旧预约仍然有效，但不能新订。旧单回归练习只读取对应的自测样本，不会新建预约。样本独立于基础练习的 8 项自测，服务重启仍会清空练习中的内存订单。

**重新练习**　点「重新练习」创建同场景的新项目。旧项目中的记录和成绩保留，新项目需要重新绑定应用。实战项目共用同一份学员代码。如果要还原本题，先另存自己的解答，下载弹窗里的初始文件，替换 `src/main/java/com/devarena/studyroom/BookingWindow.java`，将 `BookingRules.MAX_DAYS_AHEAD` 调回 7，确认测试预约已清理后再重建。

**关闭和恢复**　用以下命令停止服务并保留项目、访谈、验收历史和评审。下次用首次启动命令即可。不要删除数据卷或单独删除凭据卷。

```sh
docker compose -f compose.yaml -f compose.practice.yaml stop
```

- 练习版默认使用 `devarena-practice` 和端口 8091。如有冲突，可在当前 PowerShell 执行 `$env:DEVARENA_PRACTICE_PORT = '8092'`，随后用相同配置启动并访问新端口。保留默认项目名可与 8090 的演示版分别保存练习。
- 8090 演示版使用已经完成的参考应用。两个环境里的 8081 都是容器内的地址。若要给 IDEA 里的应用打断点，使用方式二。
- 日程表、预约和请求去重信息只在学员进程内保存。停止、重建或重启学员应用会清空这些数据。遇到「清理待复核」时，先在原进程中按请求编号核对。

### 方式二　独立运行和调试

运行 [StudyRoomApplication](src/main/java/com/devarena/studyroom/StudyRoomApplication.java)，或在模板目录执行 `.\mvnw.cmd spring-boot:run`（macOS、Linux 用 `sh ./mvnw spring-boot:run`）。打开[应用清单](http://127.0.0.1:8081/dev-arena/v1/manifest)核对 `study-room`、版本 `1.3.5` 和 `bookingWindow.results`。

- **单独调试**　用 IDEA 的 HTTP Client 顺序执行 [study-room.http](study-room.http)。第 1 步生成独立项目编号和日期。第 8 步的断言在初始模板中失败。改完代码重启后，再从第 1 步开始。
- **接入开发工作台**　另行启动本机 DevArena 后端（`demo,mysql`）和前端。在自习室项目中绑定 `http://127.0.0.1:8081`，检查连接后运行验收。端口冲突时可用 IDEA 程序参数 `--server.port=9090`，在平台后端配置 `DEVARENA_INTEGRATION_ALLOWED_PORTS=8081,9090` 并重启，再绑定新端口。不要同时在同一端口启动参考应用和模板。
- **通知延迟演练**　默认把通知发往本机后端 8080。后端用其他端口时，在模板的 IDEA 程序参数中指定例如 `--learner.notification-port=18080`。设为 `0` 会移除可选通知能力，仍可运行正常验收和前两项演练。更换应用或变更清单后应重新检查连接并验收。

## 一次请求经过哪些类

| 入口 | 职责 |
| --- | --- |
| [StudyRoomController](src/main/java/com/devarena/studyroom/StudyRoomController.java) 和 [RequestFields](src/main/java/com/devarena/studyroom/RequestFields.java) | 读取能力清单、训练项目编号、GET 查询参数或 POST 表单。无效输入按协议拒绝 |
| [ReservationService](src/main/java/com/devarena/studyroom/ReservationService.java) | 每个项目有独立的日程表。在同一把锁内核对请求编号、查冲突并写入预约。重放返回同一预约的当前状态 |
| [TimeSlot](src/main/java/com/devarena/studyroom/TimeSlot.java) 和 [BookingWindow](src/main/java/com/devarena/studyroom/BookingWindow.java) | 查询空位和首次创建都会调用 `checkBookable`，由 `allows` 判断预约窗口 |
| [BookingWindowSelfTest](src/main/java/com/devarena/studyroom/BookingWindowSelfTest.java) | 与 IDEA 自测共用时间样例，在独立日程表上验证查询、创建和旧单兼容性。只在启动时运行，不写入练习项目 |
| [ReservationReceipt](src/main/java/com/devarena/studyroom/ReservationReceipt.java) 和 [BookingException](src/main/java/com/devarena/studyroom/BookingException.java) | 成功返回预约详情，拒绝时返回约定的 HTTP 状态与业务错误码 |
| [NotificationSender](src/main/java/com/devarena/studyroom/NotificationSender.java) | 仅在首次创建且收到演练标识时，离开锁后异步通知本机模拟服务 |

这是本机单用户练习。使用虚构顾客编号，保留 [application.yml](src/main/resources/application.yml) 中的回环监听设置。
