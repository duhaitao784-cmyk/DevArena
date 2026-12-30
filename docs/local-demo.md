# DevArena 本地演示

V1.2.0 提供一套独立的 Docker 练习环境。它适合在自己的电脑上体验完整训练，默认只监听本机，未配置公网登录或多用户隔离。需要连接自己的 Java 应用、调用真实模型或调试源码时，请看[开发模式](#切换到开发模式)。

**V1.2.1 加入 [Java 学员实战](../dev-arena-starters/study-room-starter/README.md)。** 下面的 8090 演示始终使用参考实现。想亲手修复预约窗口，请使用 [8091 练习环境](#启动-java-实战环境)。

## 第一次启动

准备支持 Linux 容器的 Docker 和带有 `--wait` 的 Docker Compose。Windows 用户可直接启动 Docker Desktop。首次构建需要联网下载基础镜像、Maven 和 npm 依赖。电脑上无需另外安装 JDK、Node.js、Maven 或 MySQL，也无需复制 `.env`、填写密码或申请模型密钥。

下载并解压仓库，或在终端执行以下命令。

```sh
git clone https://github.com/duhaitao784-cmyk/DevArena.git
cd DevArena
```

**Windows**　双击仓库根目录的 [demo.cmd](../demo.cmd)。窗口显示 `DevArena is ready` 后会打开浏览器。在 PowerShell 里执行 `.\demo.cmd start` 则只启动服务并打印网址。

**其他平台和命令行**　在包含 [compose.yaml](../compose.yaml) 的仓库根目录执行以下命令。Windows 也能使用。

```sh
docker compose up -d --build --wait
```

等命令成功退出后，打开[场景大厅](http://127.0.0.1:8090/)。顶栏应显示「服务已连接」，大厅有「自习室五步练习」入口。首次运行由 Flyway 自动建表，以后启动沿用原来的记录。

![本地演示的场景大厅](images/scenario-library.png)

## 从第一次访谈到验收

1. 打开[自习室五步练习](http://127.0.0.1:8090/guide#study-room)，点「打开自习室场景 → 新建项目」。在项目里问「最多可以提前几天预约？」。
2. 看到「已保存」后点「分析需求 → 提取需求」。核对第 7 天能否预约，确认需求。点「查看需求覆盖 → 关联用例」，勾选「预约窗口末日」和「超出预约窗口」，保存关联。
3. 点「前往验收」。保留预填地址，点「绑定应用 → 检查连接」。看到应用版本和清单后，点「开始验收 → 确认验收」。正常示例应有 15 项通过，两笔测试预约清理已确认。
4. 按[完整练习](workbench-acceptance.md#在工作台手动复现)继续做变更、复测和三项演练。演示版的访谈、提取和项目评审均在本地运行，不消耗模型额度。

![接入验收页直接绑定预填的示例地址](images/local-demo-learner-v1.2.0.png)

工作台会按场景选择应用。[窄屏下的绑定入口](images/local-demo-mobile-v1.2.0.png)也在「接入验收」中。下表的地址由容器内的后端访问，无需在宿主机上打开这些端口。

| 项目场景 | 内置地址 | 可以练习的内容 |
| --- | --- | --- |
| 自习室预约系统 | `http://127.0.0.1:8081` | 连接检查、自动验收、重复提交、并发抢座、通知延迟 |
| 茶饮店自提点单系统 | `http://127.0.0.1:8082` | 检查连接和场景清单。当前没有自动验收套件 |

## 停止、恢复与升级

以下命令都在仓库根目录执行。关闭浏览器或终端后容器仍会运行。

| 操作 | 通用命令 | Windows 快捷命令 |
| --- | --- | --- |
| 查看服务状态 | `docker compose ps -a` | `.\demo.cmd status` |
| 看最近的日志 | `docker compose logs --tail 60` | `.\demo.cmd logs` |
| 停止并保留练习 | `docker compose stop` | `.\demo.cmd stop` |
| 使用现有镜像继续 | `docker compose up -d --wait` | `.\demo.cmd start` 会同时检查构建 |
| 更新源码后重新构建 | `docker compose up -d --build --wait` | `.\demo.cmd start` |

从 V1.1.13 升级时，更新仓库后执行首次启动命令即可。已有开发库仍是 V10，原来的 `dev-arena-server/.env` 和 [开发用 MySQL](../deploy/compose.yaml) 不需要改动。**演示库初次打开时没有开发库里的项目**。要查看以前的记录，请继续使用原来的开发环境。

- 默认的 Compose 项目名是 `devarena-demo`。MySQL 数据保存在 `data` 卷。首次启动时[初始化脚本](../deploy/demo/mysql-init.sh)分别为应用账号和管理员生成随机密码，保存在 `app-key` 和 `admin-key` 卷。后端只读挂载应用凭据。
- `docker compose down` 会移除容器和网络，保留这三个卷。**不要加 `-v` 或 `--volumes`**，这会一起删除练习和凭据。备份或恢复时请先停止服务，保留同一批的三个卷。
- 访谈、需求、验收、演练和评审记录保存在 MySQL。学员应用中的模拟预约是内存数据，应用重启后会重置。主题与收藏保存在浏览器，换端口或改用 `localhost` 会使用另一份浏览器存储。

## 端口与排错

只有工作台对本机发布端口。默认是 `127.0.0.1:8090`。如果端口被占用，可以只在当前终端换一个，保留原服务。下次执行启动命令时继续使用相同的端口设置。

PowerShell 示例

```powershell
$env:DEVARENA_DEMO_PORT = '8091'
.\demo.cmd start
```

macOS 或 Linux 示例

```sh
DEVARENA_DEMO_PORT=8091 docker compose up -d --build --wait
```

改完后打开 [http://127.0.0.1:8091/](http://127.0.0.1:8091/)。用 `docker compose port web 8088` 可查询实际入口。

| 现象 | 处理方法 |
| --- | --- |
| 找不到 Docker 或无法连接引擎 | 运行 `docker info` 和 `docker compose version`，确认已启动 Docker，使用 Linux 容器。若不识别 `--wait`，更新 Compose。 |
| 下载镜像、Maven 或 npm 依赖失败 | 查看失败的构建阶段，确认 Docker 能访问对应镜像仓库、Ubuntu 软件源、Maven Central 和 npm。恢复网络后重跑启动命令，已有构建缓存可复用。 |
| 服务未就绪或工作台离线 | 用 `docker compose ps -a` 检查五个服务。看 `docker compose logs --tail 80 mysql server`，确认数据库就绪并完成迁移。服务恢复后点工作台顶栏的「重新检测」。 |
| 提示已有数据库缺少凭据卷 | 检查是否更换过 Compose 项目名、Docker 环境或只还原了数据卷。恢复与数据配套的凭据，避免覆盖旧库。 |
| 连接学员应用失败 | 查看 `docker compose logs --tail 60 study-room tea-shop`，确认相应容器健康。保留预填地址再检查连接。重新检查会产生新的接入版本，后续演练前需重新验收。 |

## 服务如何连接

[多阶段构建](../deploy/demo/Dockerfile)用 JDK 21、Maven Wrapper 和 Node.js 24 打包。构建上下文由 [.dockerignore](../.dockerignore) 筛选，排除本机密钥、依赖目录和构建产物。浏览器通过 [Nginx](../deploy/demo/nginx.conf) 同源访问 `/api/v1/`，流式回答关闭代理缓冲。刷新场景和项目详情会重新加载前端入口。

`server`、`study-room` 和 `tea-shop` 共享 `web` 的网络空间。Spring Boot 仍绑定 `127.0.0.1:8080`，两个示例通过回环地址与它通信。这样既保留原有的学员端口限制和通知回调检查，也无需把后端和示例应用发布到宿主机。数据库只在 Compose 网络内供应用使用。

## 启动 Java 实战环境

在根目录用 [compose.practice.yaml](../compose.practice.yaml) 叠加 [compose.yaml](../compose.yaml)。使用支持 `!override` 的 Compose。默认的 `devarena-practice` 使用单独的数据库和凭据卷，两个环境可以同时运行。若自定义了 `COMPOSE_PROJECT_NAME`，请确保两个环境使用不同项目名。首次启动练习版无需先启动参考演示。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait
```

打开 [Java 实战五步练习](http://127.0.0.1:8091/guide#study-room)。按[模板指南](../dev-arena-starters/study-room-starter/README.md)完成练习。初始验收仅「超出预约窗口」失败，展开后可看到要修改的文件和自测类。练习版只替换自习室应用，茶饮店依旧提供清单检查。

![Java 实战的访谈、复现、修改、重建与复测步骤](images/study-room-starter-v1.2.1.png)

工作台运行时，以下命令只重建学员应用。重建会丢弃学员应用里的临时预约，项目和报告仍在练习库中。

```sh
docker compose -f compose.yaml -f compose.practice.yaml up -d --build --wait --no-deps study-room
```

完成复测后，用 `docker compose -f compose.yaml -f compose.practice.yaml stop` 停止练习版。

## 切换到开发模式

希望在 IDEA 中调试或接入自己开发的服务时，按[前端开发指南](../dev-arena-web/README.md#第一次启动)单独启动后端和前端。要保存项目，按[开发数据库指南](database.md#首次启动)准备开发库。真实模型只需在开发环境按[模型配置说明](../dev-arena-server/README.md#接入真实模型)启用。不要把个人密钥写进镜像或提交到 Git。

## 自动验收

仅开发者复测需要这一步。另准备 Node.js 24 和浏览器。Windows 使用 Microsoft Edge，其他平台在安装依赖后执行 `npx playwright install chromium`。在仓库根目录运行以下命令。

```sh
cd dev-arena-web
npm ci
npm run test:demo
```

[验收脚本](../dev-arena-web/scripts/demo.mjs)创建随机命名的独立 Compose 项目，使用系统分配的回环端口，先确认项目库为空。它检查场景大厅刷新、封面加载和内部接口隔离，再由浏览器完成自习室全流程、回包丢失后的恢复和茶饮店清单检查。保留卷重建容器后，通过原链接核对两份报告。结束时只清理本次测试创建的容器、卷、网络和项目镜像。无需预先在宿主机打包后端。

验证 Java 实战时，在 `dev-arena-web` 中按当前代码选一条命令。两条命令都只读取本地源码，使用独立的临时项目，不修改练习答案。

| 命令 | 适用范围 |
| --- | --- |
| `npm run test:practice` | 未修改的初始模板。核对 14/15、唯一失败项、清理回执和重建后的报告链接 |
| `npm run test:practice -- --solved` | 学员完成预约窗口后。用学员应用跑两轮验收、三项演练、两份本地评审和历史恢复 |
