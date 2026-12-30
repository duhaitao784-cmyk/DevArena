# 自习室故障演练目录与项目预检

顾客点了两次预约，店员要查清究竟订了几笔。另一位顾客说，他和朋友几乎同时选中了同一个座位，想知道最终谁能入座。两个问题都和预约有关，但排查时需要的证据不同。

自习室有三道演练题。预检读取项目已有数据，不调用模型、不联系学员应用，也不会生成验收报告或改动项目。V0.6.4 支持[重复提交](incident-run.md)、[并发抢座](seat-race.md)和[预约通知延迟](notification-delay.md)。只有主动启动演练才会向学员应用发送本轮的预约请求。

| 题目 | 难度 | 学员需要查清的问题 |
| --- | --- | --- |
| `booking-01` 我到底订了几次？ | 初级 | 顾客重试后，两次提交分别收到了什么回执？最终有几笔有效预约？ |
| `booking-02` 最后一张靠窗座位 | 中级 | 两个人同时选座，双方看到的结果和实际归属是否一致？ |
| `booking-03` 预约结果还没到 | 高级 | 确认消息迟迟没到时，预约是否已经生效？ |

想在同一次正常验收下执行三题并查看证据，请直接运行 [incident-review.http](../dev-arena-server/incident-review.http)。[综合复盘](incident-review.md)分别展示未执行、通过、失败和阻塞。只完成预检、尚未启动演练的题目会标为未执行。

## 在浏览器里体验

V1.1.7 起，按[首次验收](../dev-arena-web/README.md#第一次跑通)接入示例并完成一轮自动验收。在项目的「故障演练」中选择题目，先看[前置检查](images/incidents-v1.1.7.png)。即使从一份较早的验收报告点「演练预检」，平台仍按项目最近一轮验收检查。

确认连接的是训练应用后，点「开始演练」并核对地址和版本，再点「确认演练」。在「演练历史」点「查看基准验收」可以回到执行当时引用的那一轮。详见[浏览器练习与异常处理](../dev-arena-web/README.md#故障演练中心与前置检查)。V1.1.8 起，点「综合复盘」可合并三题结果并导出 Markdown，也可从任一已保存的报告点「复盘至此」[回看当时的结果](incident-review.md#在浏览器里体验)。

## 在 IDEA 中体验

1. 用 JDK 21 启动后端。只看题目时使用 `demo` 即可。在 [incidents.http](../dev-arena-server/incidents.http) 运行第 1 至 3 步，查看目录、第一题详情和茶饮店的空目录。
2. 要体验预检，请先[启动 MySQL](database.md)，使用 `demo,mysql` 或原有的 `deepseek,mysql` 启动后端。在仓库根目录另开终端执行 `java .\dev-arena-examples\learner-app\LearnerApp.java`。
3. 第 4 至 8 步创建新的训练项目、绑定应用并检查连接。第 9 步执行一次[正常验收](acceptance.md)，会在示例应用中创建并取消测试预约。第 10、11 步核对预检结果和报告数量。
4. 如果想保留就绪状态，在第 11 步停下。可选的第 12、13 步会重新检查连接，演示接入版本更新后旧证据失效。重新执行第 9、10 步可以为新版本补充证据。

| 预检时机 | 就绪 | 待处理 | 缺少环境支持 | 主要原因 |
| --- | ---: | ---: | ---: | --- |
| 第 5 步，刚创建项目 | 0 | 3 | 0 | 还没绑定学员应用 |
| 第 8 步，刚检查连接 | 0 | 3 | 0 | 有能力清单，还没有实际验收结果 |
| 第 10 步，新版示例应用正常通过验收 | 3 | 0 | 0 | 三项演练均具备前置条件 |
| 第 13 步，重新检查连接 | 0 | 3 | 0 | 最新报告对应上一次接入版本 |

## API

| GET 路径 | 说明 |
| --- | --- |
| `/api/v1/scenarios/{scenarioId}/incidents` | 按 YAML 声明顺序返回题目摘要、业务场景版本、演练目录版本和验收套件版本 |
| `/api/v1/scenarios/{scenarioId}/incidents/{incidentId}` | 返回当前场景中一道题的公开说明，含排查任务 `brief.task` |
| `/api/v1/projects/{projectId}/incidents/preflight` | 仅在 `mysql` 下可用。读取项目、上次保存的接入清单和最近保存的一轮验收，逐题判断前置条件 |

已有项目只需调用第三个接口。项目预检返回 `integrationVersion`、`latestRunId`、统计数和逐题结果。需要原始证据时，可用 `latestRunId` 查询[验收历史](acceptance-history.md)。预检期间应用即使已关停，仍会看到上次保存的数据。更换代码或应用后，请主动检查连接并重新验收。

逐题的 `READY` 表示前置条件已满足。它不能证明应用此刻在线、演练已经触发或通过。`BLOCKED` 表示有可处理的项目条件，`UNSUPPORTED` 表示当前训练环境缺少所需能力。

| 哪里返回 `executionEnabled` | 为 `true` 时的含义 |
| --- | --- |
| 目录中的单题、题目详情 | 当前后端已启用这道题的执行逻辑。只启用 `demo` 时均为 `false` |
| 项目预检中的单题 | 该逻辑已启用，且本项目对这道题的前置检查为 `READY` |
| 目录或预检顶层 | 对应列表中至少一道题的该字段为 `true` |

新版自习室示例默认声明 `RESERVATION_NOTIFICATION`。旧应用只有四项预约动作时，正常验收仍可通过，预检会显示两项 `READY`，第三项为 `UNSUPPORTED`。收到执行请求后，后端重新核对项目、接入版本、目录版本和最近验收编号。

| `reason` | 下一步 |
| --- | --- |
| `PREREQUISITES_MET` | 前置检查已满足，检查该题的 `executionEnabled`，为 `true` 时可发起演练 |
| `DEPENDENCY_UNAVAILABLE` | 已连接的应用未声明 `RESERVATION_NOTIFICATION`。按[通知协议](notification-delay.md)接入后重新检查连接并验收 |
| `PROJECT_ARCHIVED` | 恢复项目后再检查 |
| `INTEGRATION_NOT_BOUND`、`INTEGRATION_NOT_CONNECTED` | 绑定应用并检查连接，核对协议、场景版本和应用状态 |
| `MISSING_CAPABILITIES` | 按 `missingCapabilities` 补齐缺少的接口，再重新检查清单 |
| `NO_ACCEPTANCE_RUN` | 先运行一轮正常验收 |
| `STALE_ACCEPTANCE` | 接入、应用、业务场景、验收套件或[项目预约上限及其审批来源](booking-window-changes.md)与报告不符，请重新验收 |
| `CLEANUP_REQUIRED` | 检查原始报告的 `cleanup.pending` 和 `seatCheck`，处理后再验收 |
| `CASES_NOT_PASSED` | 按 `unpassedCaseIds` 核对失败、阻塞、跳过或缺少结果的前置检查 |

预检只看本项目最近保存的一轮，不从更早的报告拼凑通过记录。每题分别检查所需的用例。比如预约日期窗口边界失败，若选座、下单、重试和清理的证据都完整，仍可满足第一题的前置条件。整轮失败及其原因仍保留在验收报告中。预检不依赖[需求与用例关联](coverage.md)，缺少需求快照的旧报告也可以提供逐项证据。

已存在且没有演练目录的场景返回空列表。不存在的场景、题目或项目分别返回 HTTP 404 和 `SCENARIO_NOT_FOUND`、`INCIDENT_NOT_FOUND`、`PROJECT_NOT_FOUND`。项目原来的业务场景版本已不可用时，预检返回 HTTP 409 和 `PROJECT_SCENARIO_UNAVAILABLE`。

## 如何维护题目

[incidents.yml](../dev-arena-scenarios/study-room/incidents.yml) 是业务场景目录下的可选文件，与原有三个 YAML 文件一起由后端读取。目前只为自习室提供演练动作。如果一个场景没有演练题目，可以直接省略该文件。修改外部文件后重新启动后端。指定外部场景目录时，缺少演练文件的场景保持空目录，不会使用 JAR 中的同名题目。

| 字段 | 维护规则 |
| --- | --- |
| `schemaVersion` | 演练文件格式版本，目前为 1 |
| `scenarioId`、`scenarioRevision` | 对应同目录 `scenario.yml` 的 `id` 和 `revision`。自习室仍为 `study-room` 第 2 版 |
| `revision` | 演练目录自己的版本，初始为 1。调整题目、动作或判定依据时递增，不用为此改变业务场景版本 |
| `suiteVersion` | 必须匹配当前验收清单，现为 `"0.5.3"` |
| `incidents[].id` | 在本场景中唯一，以小写字母开头，使用小写字母、数字和分隔用的短横线 |
| `brief` | 学员可读的标题、难度、现象和任务。不要在此写入答案或内部参数 |
| `baselineCaseIds` | 本题所需的正常验收用例。包含选座、创建、回查、取消、核对取消和释放座位，按动作补充其他检查 |
| `plan` | 平台内部的预定义动作、唯一适用的参数、需采集的证据和预期。预期文本供维护者核对，不作为可执行代码 |

所有题目都要求记录请求回执、实际预约状态与清理结果。下表给出演练计划的其余约束。

| 动作 | 唯一的数值参数 | 还需核对的内容 |
| --- | --- | --- |
| `RETRY_CREATE` | `attempts` 为 2 至 3 次，含首次提交 | 正常验收已通过 `REPLAY_CREATE`。执行时核实每次回执、预约回查结果和座位状态，检查是否指向同一笔有效预约 |
| `RACE_SEAT` | `participants` 为 2 至 4 人 | 正常验收已通过 `HIDE_OCCUPIED`、`REJECT_OVERLAP`。执行时核对所有请求的共同在途时间、一条创建回执、其余座位冲突回执、预约归属和空位变化。顺序提交不能通过 |
| `DELAY_NOTIFICATION` | `delayMs` 为 100 至 5000 毫秒，默认题目为 3000 毫秒 | 实际接收学员应用通知，延迟送达，分别回查等待期间及送达后的预约。未收到通知时演练阻塞 |

启动时会检查版本、引用、必需证据、参数范围、重复编号和未知字段。场景文件不接受自定义 URL、脚本或任意动作。公开接口只返回指定的题面字段，甲方提示词不读取演练计划。仓库和 JAR 中的示例配置可以直接阅读，真实考题请放在自行管理的外部目录。
