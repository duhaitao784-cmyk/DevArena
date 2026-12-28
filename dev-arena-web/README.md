# DevArena Web 工作台

用 `demo` 启动后端，可以在场景详情向店主试问一轮。使用 `demo,mysql` 可以[管理训练项目](#管理训练项目)、[连续访谈](#连续访谈)，并在 V1.1.3 的[需求工作台](#提取和审核需求)核对原话、审核草稿和导出清单。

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

也可在 IDEA 的程序参数中指定 `--spring.profiles.active=demo,mysql`。后端默认使用本机 13306 端口的 MySQL。从 V1.1.1 升级时，先用 JDK 21 重新构建并启动同一版本的后端，再在 `dev-arena-web` 运行 `npm ci` 和 `npm run dev`。数据库仍为 V10，保留现有数据卷和后端 `.env` 即可。

1. 在[我的项目](http://localhost:5173/projects)点「新建项目」，或从场景详情点「新建项目」预选场景。名称最多 128 个字符，创建后场景和版本固定。单独创建项目不会调用模型。
2. 点击项目卡片，打开最近的会话。启用 MySQL 后，单轮试访也会绑定项目，可通过「进入项目」找到对应记录。
3. 用状态、项目名称和场景组合查找练习，搜索在后端分页前执行。可以在详情页重命名，或从列表和详情页归档项目。归档不会删除记录。在「已归档」里点恢复即可重新打开。原场景下架或版本改变时，仍可看历史。继续访谈需要恢复原版场景，或在新版本另建练习。

## 连续访谈

![王经理在第二轮谈到一次重复预约，输入框已可继续追问](../docs/images/interview-v1.1.2.png)

1. 点「新会话」开始独立话题。可以点击示例问题填入输入框，按回车换行，用 Ctrl 或 ⌘ 加回车发送。回答会逐段显示。看到「已保存」后直接追问，后端最多带上最近 10 轮完整问答。刷新页面或重启后端仍能续聊。
2. 点标题旁的铅笔可先命名或事后改名，最多 160 个字符。保存新名称会创建空会话，仅点「新会话」不会写入。直接提问时，新会话从首个成功保存的问题生成标题，过长时取前 28 个 Unicode 码点并加省略号。已有历史的未命名会话仍以编号前缀显示。
3. 点击左侧会话切换话题，手机上点「项目会话」展开列表。未发出的草稿只在当前项目页面内按会话保留，刷新浏览器或离开项目会清空。消息旁的复制按钮只复制正文，右上角的 `#` 可查看、复制项目和会话编号，以及当前页面最近一轮返回的执行编号。
4. 长会话先展示最近 40 条消息，可以直接追问。滚到聊天区顶部点「加载更早记录」回看，阅读旧消息时不会被新片段拉回底部。点击「回到最新」恢复跟随。参见[手机深色界面](../docs/images/interview-mobile-v1.1.2.png)和[分页示例](../docs/projects.md#会话详情与双向翻页)。

**异常恢复**　创建项目或命名会话时断线，先刷新列表检查操作结果。提问中断或停止接收后，点「核对会话记录」只会读数据。已写入的回答会恢复显示。若未找到本轮记录，可以点「取回问题」把原文放回输入框。服务器可能仍在处理，确认记录后再决定是否提交。首轮可以用原问题和编号受保护地重试，追问没有自动防重。角色引导显示「未写入历史」时，本轮仅临时展示，下一次提问或切换会话会清除。

## 提取和审核需求

从 V1.1.2 升级时，用 JDK 21 重新构建、重启后端，确保启用 `mysql`。本地演示可用 `demo,mysql`，数据库仍为 V10。前端按[第一次启动](#第一次启动)重新安装依赖并启动。无需修改后端 `.env`。

1. 在自习室项目里问“最多可以提前几天预约？”，再问“顾客需要提前多久取消预约？这个时间能商量吗？”。两轮都显示「已保存」后，点击「分析需求」或项目顶部的「需求管理」。
2. 核对分析员旁边的会话名和待分析轮数。点击「提取需求」才会分析，真实模型可能产生费用。一次最多处理这段会话最早的 10 轮新问答，有剩余时手动点「继续提取」。进度按会话记录，重复原话在整个项目内去重。即使本批只有重复内容或没有候选，也会显示处理结果。
3. 清单汇总项目的所有会话。按草稿、已确认或已驳回筛选，选择一条需求后点「核对问答」。页面会按来源会话、消息序号、角色、回答编号和引文核对，再高亮对应原话。点「打开来源会话」可继续追问。同一项目页内切换工作台会保留各会话输入框中未发送的问题。
4. 先区分硬性约束与可协商偏好。草稿可编辑标题、描述和类型，也可以直接确认或写明原因驳回。已审核的需求可以填原因「重新打开」为草稿。重新打开已确认需求会把它移出清单，再次确认后需要重新[关联验收用例](../docs/coverage.md)。有待审变更申请时先处理申请。
5. 「版本记录」按新到旧展示操作、快照和原因。「导出已确认」下载整个项目的 Markdown 清单，和当前筛选或分页无关。归档或原场景版本不可用时仍可查阅。参见[桌面界面](../docs/images/requirements-v1.1.3.png)和[手机深色界面](../docs/images/requirements-mobile-v1.1.3.png)。

**分析后没有草稿**　在茶饮店演示中，林店长对制作中退单的答复是“还没定”，这段回答不会生成规则。若项目尚无需求且当前会话已分析完，可以点「将示例填入访谈」，再手动发送问题。示例不会覆盖未发送的提问。

**冲突和断线**　提取响应丢失时，点「刷新并核对」查询当前进度和清单，服务端可能仍在处理。审核提交使用打开弹窗时的版本号。如果有其他页面抢先保存，或提交结果不确定，弹窗会保留输入，点「查看最新版本」可对照最新内容。需要保留的文字请先复制，关闭并刷新后重新核对。页面不会自动重发写请求。

## 页面与数据

| 地址 | 可以做什么 | 数据来源 |
| --- | --- | --- |
| `/scenarios` | 按关键词与难度筛选，切换网格和列表，收藏场景 | `GET /api/v1/scenarios` |
| `/scenarios/:id` | 查看公开任务，发送或停止一次试访 | `GET /api/v1/scenarios/{id}` 和 `POST /api/v1/chat/stream` |
| `/projects` | 按名称、场景和状态筛选项目，创建、归档或恢复 | `GET` 和 `POST /api/v1/projects`，`PATCH /api/v1/projects/{id}` |
| `/projects/:id?session=…` | 可选会话编号，打开指定会话、改名、向前翻页、连续追问 | [项目和会话接口](../docs/projects.md)与流式聊天 |
| `/projects/:id?view=requirements&session=…` | 从所选会话提取，按项目核对、审核、查看版本和导出 | [需求接口](../docs/requirements.md)，省略会话编号时选最近的会话 |
| `/favorites`、`/recent` | 重新找到收藏或最近打开的场景 | 本地编号与当前场景列表 |
| `/agents` | 查看服务当前提供的角色和能力 | `GET /api/v1/agents` |
| `/guide` | 查看操作提示和联调入口 | 随应用发布 |

- `src/stores/preferences.ts` 只把主题、布局、侧栏状态、收藏编号和最近 20 个场景编号存到当前来源的 `localStorage`。清除最近访问只影响当前浏览器。已保存的问答来自后端，浏览器地址中可能含有筛选词、项目号和会话号。当前平台面向本机单人练习，请勿在项目名或问答中填写密钥和客户隐私。
- `scripts/scenarios.ts` 在开发服务启动或构建时读取 `../dev-arena-scenarios/*/scenario.yml`。`src/api/catalog.ts` 只选出 `id`、`revision` 和 `brief` 里的名称、摘要、任务、难度。线上列表为空时展示空列表。更新场景后重启 Vite 或重新构建，才能刷新离线简介。
- `src/content.ts` 按场景编号提供封面、联系人和一个示例问题。新场景没有专属插图时会用通用封面。插图来源和生成提示词见[工作台插图](../docs/web-artwork.md)。

## 一次请求怎样完成

[需求工作台](src/components/RequirementBoard.vue)打开时只读取[概览和清单](src/api/requirements.ts)。选中需求后读取最新详情，展开问答或版本记录时再按需查询。提取只提交 `sessionId`，正文从后端已保存的访谈中读取。[审核请求](src/requirements.ts)只提交原版本、原因和实际改动的字段。原话、需求正文和审核输入均不写入浏览器存储。

[单轮试访](src/components/InterviewPanel.vue)与[项目访谈](src/components/ProjectSession.vue)共用[流式接收逻辑](src/composables/useInterviewStream.ts)。未提前命名的新会话首次提交时由浏览器生成会话编号，已命名或已有记录的会话沿用原编号。[访谈接口](src/api/interview.ts)只在试访和空会话附上 `firstTurnOnly: true`，通过[共用的 SSE 解析器](../dev-arena-examples/web-client/chat.mjs)发出 POST 请求。[项目请求](src/api/projects.ts)通过 [Axios 封装](src/api/http.ts)处理。

- 收到 `delta` 时追加文字。收到 `done` 且会话、场景编号相符时，才确认回答完整。[项目访谈](src/composables/useProjectInterview.ts)还会核对项目编号，按 `after` 读取本轮新增消息。只有匹配提问和回答且序号、角色连续时，页面才显示「已保存」。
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
