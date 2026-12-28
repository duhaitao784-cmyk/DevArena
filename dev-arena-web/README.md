# DevArena Web 工作台

在浏览器里选一个业务场景，阅读任务，向店主试问一个问题。V1.1.0 只支持单轮试访。项目列表、历史消息和多轮追问暂时通过[后端接口](../docs/backend-api.md)使用。

![场景大厅中的自习室与茶饮店](../docs/images/workspace-v1.1.0.png)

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

## 页面与数据

| 地址 | 可以做什么 | 数据来源 |
| --- | --- | --- |
| `/scenarios` | 按关键词与难度筛选，切换网格和列表，收藏场景 | `GET /api/v1/scenarios` |
| `/scenarios/:id` | 查看公开任务，发送或停止一次试访 | `GET /api/v1/scenarios/{id}` 和 `POST /api/v1/chat/stream` |
| `/favorites`、`/recent` | 重新找到收藏或最近打开的场景 | 本地编号与当前场景列表 |
| `/agents` | 查看服务当前提供的角色和能力 | `GET /api/v1/agents` |
| `/guide` | 查看操作提示和联调入口 | 随应用发布 |

- `src/stores/preferences.ts` 只把主题、布局、侧栏状态、收藏编号和最近 20 个场景编号存到当前来源的 `localStorage`。清除最近访问只影响当前浏览器。问题、回答和试访编号仅在当前详情页显示，请在离开前复制需要的编号。
- `scripts/scenarios.ts` 在开发服务启动或构建时读取 `../dev-arena-scenarios/*/scenario.yml`。`src/api/catalog.ts` 只选出 `id`、`revision` 和 `brief` 里的名称、摘要、任务、难度。线上列表为空时展示空列表。更新场景后重启 Vite 或重新构建，才能刷新离线简介。
- `src/content.ts` 按场景编号提供封面、联系人和一个示例问题。新场景没有专属插图时会用通用封面。插图来源和生成提示词见[工作台插图](../docs/web-artwork.md)。

## 一次请求怎样完成

[场景详情](src/views/ScenarioView.vue)先读取公开简介。[试访组件](src/components/InterviewTrial.vue)在首次提交时生成会话编号。[试访接口](src/api/interview.ts)附上 `firstTurnOnly: true`，通过[共用的 SSE 解析器](../dev-arena-examples/web-client/chat.mjs)发出 POST 请求。普通 JSON 请求由 [Axios 封装](src/api/http.ts)处理。

- 收到 `delta` 时追加文字。收到 `done` 且会话、场景编号相符时，才标记完成。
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
