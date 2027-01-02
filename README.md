# <img src="dev-arena-web/public/arena.svg" alt="" width="36" height="36" align="middle"> DevArena

DevArena 是一个在本地运行的**软件工程实战平台**，适合想练习独立交付项目的开发者。你负责和甲方沟通、确认需求、编写代码并交付应用。AI 分别扮演甲方、需求分析员和项目评审员。

比如，自习室的王经理想把手工登记改成线上预约。顾客最多能提前几天订座？两个人同时抢一个座位怎么办？假期调整预约规则后，已经订好的座位还算数吗？你可以带着这些问题访谈王经理，把谈妥的规则写进程序，再让平台向你的应用发起真实请求，验证它的行为。

## 可以练什么

| 环节 | 你要做的事 |
| --- | --- |
| 需求访谈 | 向 AI 甲方追问业务细节，对照访谈原文审核[需求草稿](docs/requirements.md)，分清哪些规则已确定、哪些还要协商。 |
| 开发与验收 | 使用 Java 模板或[接入自己的应用](docs/integration.md)，把需求关联到验收用例，对照预期和实际响应排查问题。 |
| 需求变更 | 收到[甲方来信](docs/client-tasks.md)后分析影响。预约上限变更获批后，平台会按[新规则验收](docs/booking-window-changes.md)。 |
| 交付与复盘 | 向甲方交付应用，查看[试订反馈](docs/client-delivery.md)。根据 [AI 评审建议](docs/delivery-review.md)练习薄弱环节，再次交付前按[回归清单](docs/regression-batches.md)复测。 |

## 练习场景

- **自习室预约**　推荐从这里开始。你可以走完从访谈到交付的全过程，还可以通过[故障演练](docs/incidents.md)排查重复提交、并发抢座和通知延迟。
- **茶饮店自提点单**　适合练习需求访谈和应用清单检查，暂不提供自动验收。

<details>
<summary>查看场景大厅</summary>

![DevArena 场景大厅中的自习室预约和茶饮店自提点单项目](docs/images/scenario-library.png)

</details>

## 快速开始

下载并解压仓库，启动 Docker，然后在仓库根目录选择一种方式运行。首次构建需要联网，默认使用本地演示模式，无需模型密钥。

### 体验完整流程

使用内置参考应用，无需先写代码。Windows 用户也可以双击 [demo.cmd](demo.cmd)。

```sh
docker compose up -d --build --wait
```

打开[场景大厅（8090）](http://127.0.0.1:8090/)，按[自习室五步练习](http://127.0.0.1:8090/guide#study-room)新建项目。第一轮访谈可以问王经理「最多可以提前几天预约？」

### 动手写 Java

使用 [Spring Boot 学员模板](dev-arena-starters/study-room-starter/README.md)，从实现预约时间规则开始。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait
```

打开 [Java 实战指南（8091）](http://127.0.0.1:8091/guide#study-room)，跟着工作台的提示修改代码、运行自测并提交验收。两个环境分别保存项目和报告。

## 使用与开发文档

- [本地启动、停止与排错](docs/local-demo.md) · [工作台操作](dev-arena-web/README.md) · [自习室完整练习](docs/workbench-acceptance.md)
- [后端开发与模型配置](dev-arena-server/README.md) · [接口索引](docs/backend-api.md) · [学员应用接入协议](docs/integration.md)

## 版本更新

各版本的新增功能、问题修复和升级步骤见[更新日志](CHANGELOG.md)。
