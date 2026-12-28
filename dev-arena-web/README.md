# DevArena Web 工作台

用 `demo` 启动后端，可以在场景详情向店主试问一轮。V1.1.1 增加[训练项目管理](#管理训练项目)，使用 `demo,mysql` 可以保存问答、继续访谈、归档和恢复项目。

![工作台里的训练项目](../docs/images/projects-v1.1.1.png)

## 第一次启动

准备 Node.js 22.16 及以上的 22.x、24.x 或 26 及以上版本，推荐 24.x。需要本地回答时再准备 JDK 21。下面两个 PowerShell 终端都从仓库根目录开始。

**终端一，启动本地演示后端。** 如果已有后端在 8080 端口运行，确认它的模型配置后可以直接复用。

```powershell
Set-Location .\dev-arena-server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
```

也可以在 IDEA 中运行 `DevArenaApplication`，在这次运行的程序参数里填 `--spring.profiles.active=demo`。这样可以临时覆盖后端 `.env` 里的 Profile，无需改动密钥。`demo` 在本机回答，不需要 MySQL。使用真实模型会消耗额度，启用 MySQL 时新的试访会创建练习，完成后会保存问答。

**终端二，启动工作台。** 保留完整的仓库目录，前端还会读取同级目录里的场景简介和流式聊天模块。

```powershell
Set-Location .\dev-arena-web
npm ci
npm run dev
```

打开 [场景大厅](http://localhost:5173/scenarios)。首次安装或锁文件更新时运行 `npm ci`，日常开发运行 `npm run dev` 即可。在对应终端按 Ctrl+C 停止服务。

1. 按 `/` 聚焦搜索框，输入“自习室”，点击「进入场景」。
2. 点击示例问题填入输入框。点击「发送问题」或按 Ctrl+Enter 提交，macOS 可用 ⌘+Enter。使用 `demo` 时能看到“【本地演示】”和“已完成”。
3. 展开「试访编号」复制会话和执行编号。用这些编号可以[核对执行记录](../dev-arena-server/executions.http)。启用 MySQL 时还能看到项目编号。
4. 返回大厅，进入茶饮店，试着问林店长“如果顾客想取消订单，店里怎么处理？”。

只启动前端也能预览。后端不可用时，页面显示离线提示，仍可搜索、看简介和收藏，不能发送问题。后端就绪后点「重新连接」即可。顶栏的连接状态反映最近一次场景列表请求的结果，不能用来判断模型密钥是否有效。

## 管理训练项目

项目功能需要启用 MySQL。第一次使用先按[数据库指南](../docs/database.md#首次启动)准备 Docker 和后端 `.env`。如果已启动纯 `demo` 后端，先停止该实例。下面的命令从仓库根目录执行，前端继续用上面的终端二。

```powershell
docker compose --env-file dev-arena-server/.env -f deploy/compose.yaml up -d --wait mysql
Set-Location .\dev-arena-server
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo,mysql"
```

也可在 IDEA 的程序参数中指定 `--spring.profiles.active=demo,mysql`。后端默认使用本机 13306 端口的 MySQL。V1.1.1 使用现有的数据库 V10，V9 库启动时由 Flyway 补建项目评审报告表，无需重建数据卷。

1. 在[我的项目](http://localhost:5173/projects)点「新建项目」，或从场景详情点「新建项目」预选场景。名称最多 128 个字符，创建后场景和版本固定。单独创建项目不会调用模型。
2. 在项目详情发送一个问题。点击「继续访谈」会回查已保存的消息。刷新浏览器或重启后端后，可以在同一段会话里继续追问。启用 MySQL 后，单轮试访也会绑定项目，可通过「进入项目」找到对应记录。
3. 点击「新会话」开始一个独立话题，发送首个问题时才绑定新会话。切换会话前请先保存需要的内容，未发送的问题不会持久化。历史较长时用「加载后续记录」读到最新消息再追问。
4. 用状态、项目名称和场景组合查找练习，搜索在后端分页前执行。可以在详情页重命名，或从列表和详情页归档项目。归档不会删除记录。在「已归档」里点恢复即可重新打开。

![同一项目下的访谈和已保存的问答](../docs/images/project-detail-v1.1.1.png)

截图中的会话标题通过[会话接口](../dev-arena-server/projects.http#L20)创建。工作台用编号前缀区分未命名会话。原场景下架或版本改变时，仍可看历史。继续访谈需要恢复原版场景，或在新版本另建练习。

**异常恢复** 如果创建请求中断，请先重新读取列表确认项目是否已经生成。若首轮回答中断，允许用原问题和会话编号重试。后续追问没有首轮防重保护，遇到断线请先「核对会话记录」。服务端可能仍在处理，请勿连续重发。

## 页面与数据

| 地址 | 可以做什么 | 数据来源 |
| --- | --- | --- |
| `/scenarios` | 按关键词与难度筛选，切换网格和列表，收藏场景 | `GET /api/v1/scenarios` |
| `/scenarios/:id` | 查看公开任务，发送或停止一次试访 | `GET /api/v1/scenarios/{id}` 和 `POST /api/v1/chat/stream` |
| `/projects` | 按名称、场景和状态筛选项目，创建、归档或恢复 | `GET` 和 `POST /api/v1/projects`，`PATCH /api/v1/projects/{id}` |
| `/projects/:id` | 查看项目、改名、切换会话、查历史和追问 | [项目和会话接口](../docs/projects.md)与流式聊天 |
| `/favorites`、`/recent` | 重新找到收藏或最近打开的场景 | 本地编号与当前场景列表 |
| `/agents` | 查看服务当前提供的角色和能力 | `GET /api/v1/agents` |
| `/guide` | 查看操作提示和联调入口 | 随应用发布 |

- `src/stores/preferences.ts` 只把主题、布局、侧栏状态、收藏编号和最近 20 个场景编号存到当前来源的 `localStorage`。清除最近访问只影响当前浏览器。已保存的问答来自后端，浏览器地址中可能含有筛选词、项目号和会话号。当前平台面向本机单人练习，请勿在项目名或问答中填写密钥和客户隐私。
- `scripts/scenarios.ts` 在开发服务启动或构建时读取 `../dev-arena-scenarios/*/scenario.yml`。`src/api/catalog.ts` 只选出 `id`、`revision` 和 `brief` 里的名称、摘要、任务、难度。线上列表为空时展示空列表。更新场景后重启 Vite 或重新构建，才能刷新离线简介。
- `src/content.ts` 按场景编号提供封面、联系人和一个示例问题。新场景没有专属插图时会用通用封面。插图来源和生成提示词见[工作台插图](../docs/web-artwork.md)。

## 一次请求怎样完成

[场景详情](src/views/ScenarioView.vue)与[项目详情](src/views/ProjectView.vue)共用[访谈组件](src/components/InterviewPanel.vue)。新会话首次提交时生成会话编号，已有会话沿用原编号。[访谈接口](src/api/interview.ts)只在试访和空会话附上 `firstTurnOnly: true`，通过[共用的 SSE 解析器](../dev-arena-examples/web-client/chat.mjs)发出 POST 请求。[项目请求](src/api/projects.ts)通过 [Axios 封装](src/api/http.ts)处理。

- 收到 `delta` 时追加文字。收到 `done` 且会话、场景编号相符时，才标记完成。项目访谈还需核对项目编号。是否已写入数据库以回查消息为准。
- 开流前的 JSON 错误、开流后的 `error`、断线、超时和手动停止都会提示结果待核对。停止接收后，服务端仍可能完成写入。
- 「用原会话重试」沿用原问题和编号。后端已确认提交时不会再提供重试按钮。「重新试访」会生成新会话。详见[首轮保护](../docs/projects.md#first-turn)。

## 地址和部署

默认由 Vite 将同源的 `/api/v1/` 请求转发到 `http://127.0.0.1:8080`，无需前端 `.env`。如果本机后端端口为 18080，可在前端终端这样启动。

```powershell
$env:DEVARENA_BACKEND_PORT = '18080'
npm run dev
```

跨域直连时，按 [.env.example](.env.example) 在 `dev-arena-web/.env.local` 设置 `VITE_API_ORIGIN`，如 `http://127.0.0.1:8080`。只填协议、主机和端口，按[跨域指南](../docs/web-integration.md)允许网页的来源。改动后重启 Vite 或重新构建。**`VITE_` 开头的变量会进入浏览器。模型密钥和数据库密码只保留在后端。**

运行 `npm run build` 后，`npm run preview` 可在 [4173 端口](http://localhost:4173/scenarios)预览 `dist/`。正式部署时将 `dist/` 放在站点根目录。为前端路由配置 `index.html` 回退，单独将 `/api/v1/` 原路径转发给后端，保留状态码、响应头和 SSE 分块，关闭流式响应缓冲。请勿把整个仓库当作静态文件目录。

## 质量检查

```powershell
npm run format:check
npm test
npm run build
npm run test:e2e
```

`npm test` 包含 Vitest 单元测试和共用 SSE 解析器的 Node.js 测试。构建会检查 Vue 组件、应用和工具脚本的类型。Playwright 使用独立端口 5187 并拦截 API，请求不会进入开发数据库或真实模型。Windows 默认使用已安装的 Microsoft Edge，其他系统首次运行前执行 `npx playwright install chromium`。
