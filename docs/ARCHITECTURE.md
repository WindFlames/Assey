# Assey 架构说明

## 1. 目标与边界

Assey 是一个个人自用的单文档工具：**PDF → Markdown → 中文**。

明确不做：

- 账号、云同步、跨设备同步
- 批量队列、并发多任务
- 多语言 UI、主题市场
- 在线协作、版本管理

明确要做：

- 系统文件选择器、分享菜单、远程链接三种入口
- MinerU 精准解析（带图片）与免 Token 轻量解析，输入支持 PDF / Word / PPT / 图片
- 前台服务保障锁屏/切后台不中断，进程被杀后可续轮询
- 原文与译文都保留，可预览、导出、分享
- 后端可替换，新增后端不改 UI / ViewModel / 流水线

## 2. 分层

```
┌─────────────────────────────────────────────┐
│ UI（Compose）                                │
│ MainActivity / AsseyRoot（NavHost）/ Home /   │
│ Task / Settings / Chat / Markdown 渲染       │
└───────────────────┬─────────────────────────┘
                    │ 只读 StateFlow + 调 ViewModel
┌───────────────────▼─────────────────────────┐
│ ViewModel（Hilt 注入）                        │
│ AppViewModel：导航/导入/导出 + 首页、任务页状态   │
│ SettingsViewModel：设置草稿、保存、联网自检      │
│ ChatViewModel：会话、流式输出、对话页状态        │
└───────────────────┬─────────────────────────┘
                    │
┌───────────────────▼─────────────────────────┐
│ Hilt 单例（di/AppModule）                     │
│ SettingsStore / TaskStore / TaskActions /    │
│ ParserFactory / TranslatorFactory / TaskRunner│
└───────────────────┬─────────────────────────┘
                    │
┌───────────────────▼─────────────────────────┐
│ TaskService（前台服务，dataSync）             │
│ 通知进度、取消、进程重启恢复                   │
└───────────────────┬─────────────────────────┘
                    │
┌───────────────────▼─────────────────────────┐
│ TaskRunner（领域流水线）                      │
│ 复制 → 选后端 → 解析 → 落盘 → 翻译             │
└──────────┬───────────────────────┬──────────┘
           │                       │
┌──────────▼─────────┐   ┌─────────▼──────────┐
│ DocumentParser      │   │ Translator         │
│ MinerU 精准 / 轻量   │   │ Index / OpenAI 兼容 │
└────────────────────┘   └────────────────────┘
```

### 为什么这样分

| 决策 | 理由 |
| --- | --- |
| 单 Activity + 类型化路由（Navigation Compose） | 4 个目的地集中在 `AsseyRoot` 的 `NavHost` 里声明；`task/{taskId}` 用 `navArgument` 约束类型，返回栈与进程重建恢复都交给 NavController |
| Hilt + KSP（`di/AppModule`） | 依赖图写在构造签名里，缺依赖编译期就报错；`TaskService` 也能直接注入 `TaskRunner`，不必再伸手去 Application 里掏容器 |
| ViewModel 持有 UI 状态 | 旋转屏幕不再依赖「Activity 重建时把路由存进 Bundle」这类手工接力；协程跟随 `viewModelScope` 自动取消 |
| 一页一份 UiState | 首页、任务页、设置页、对话页各只有一份不可变状态，组合函数只渲染状态、只发意图；「有没有改动」「能不能保存」「是不是在看译文」这类派生量在状态里算，界面不再用 `rememberSaveable` 拼表单、也不再分别 collect 四五个 StateFlow |
| StateFlow + JSON 文件持久化 | 任务数量少，不需要 Room；400ms 节流原子写足够 |
| 前台服务承载流水线 | Activity 销毁不影响任务，通知栏可取消 |
| 后端接口 + 工厂 | 后端专有参数（`batch_id`、`chat_template_kwargs`）不进入领域模型和 UI |
| 翻译引擎与 HTTP 解耦 | 保护/分块/校验可用纯 JVM 单测覆盖，不依赖 Android |
| Markdown 交给 huarangmeng 引擎 | CommonMark 0.31.2 全量 + GFM + 代码高亮 + LaTeX + 流式增量，自研那套只能覆盖论文常见结构；`MarkdownDocument` / `MarkdownBubble` 两个出口分别管整页与气泡 |
| Markdown 图片交给 Coil | 引擎自带的默认实现把 Markdown 里的原始路径直接丢给 `AsyncImage`，而 MinerU 产出的是 `images/0.jpg` 这种相对路径，Coil 只会去进程工作目录找，于是全挂。1.8 起引擎取消了 `MarkdownComponents.image` 插槽，改用渲染能力注册表：注册一个 `MarkdownDirectivePlugin`，把 `MarkdownRenderKeys.Image` 换成自己的实现——先按 md 所在目录解析成绝对文件再交给 Coil，网络图/`data:` 原样通过 |
| 原文/译文用胶囊开关 | 二选一的场景不需要 `TabRow` 的整行宽度和下划线；`PillSwitch` 把可选的 `PillSwitchOption(label, icon)`（图标可选）摆在一颗药丸里，越界索引自动收口，段数不限 |

### UI 状态约定（UiState）

每个页面只有一份 UI 状态，界面是它的纯函数：

```
XxxUiState     不可变 data class：页面用到的全部数据 + 派生量（isDirty / canSave / busy）
XxxIntent      sealed interface：用户动作。组合函数只发意图，不做判断
XxxEffect      sealed interface：一次性副作用（提示、导航），走 Channel，重组与旋转不重放
XxxViewModel   StateFlow<XxxUiState> 是唯一写入口，协程跟随 viewModelScope 取消
```

四个页面都是这一套，状态归属按「谁真正拥有这些动作」划分：

| 页面 | 文件 | 状态持有者 |
| --- | --- | --- |
| 首页 | `ui/home/HomeUiState.kt`、`HomeScreen.kt` | `AppViewModel`（导入要建任务、要跳转，本来就是它的职责） |
| 任务页 | `ui/tasks/TaskUiState.kt`、`TaskScreen.kt` | `AppViewModel`（由任务列表 + 页内 tab/确认框 + 发布状态 combine 出来） |
| 设置页 | `ui/settings/SettingsUiState.kt`、`SettingsViewModel.kt`、`SettingsScreen.kt` | 自己的 `SettingsViewModel`（纯表单 + 自检，自成一体） |
| 对话页 | `ui/chat/ChatUiState.kt`、`ChatViewModel.kt`、`ChatScreen.kt` | 自己的 `ChatViewModel`（会话与流式，随目的地销毁） |

每个页面都是 `XxxRoute`（接线：collect 状态、收 Effect、转发 Intent）+ `XxxScreen`（纯渲染，可直接 Preview）。

几条落地规则：

- **草稿与已保存分开**：`form` 是用户正在敲的原始值，`saved` 是 `SettingsStore` 里的快照；
  `isDirty` 用 `form != SettingsForm.from(saved)` 一次结构相等算出来，不维护逐字段脏标记。
- **清洗只在落盘时做**：`SettingsForm.toSettings()` 负责 trim 与「语言留空回落 `ch`」，
  保存成功后把清洗结果写回草稿，避免首尾空白让页面一直显示「有未保存的修改」。
- **派生量进状态，别在界面里拼**：任务页的「有没有译文、是不是在看译文、该渲染哪个文件」
  都是 `TaskUiState` 的 getter，`tab` 的归一化（译文没了退回原文）在 ViewModel 里做，
  界面不用再拿 `LaunchedEffect` 纠正状态。
- **需要确认的动作归 ViewModel**：有未保存修改时按返回，ViewModel 只置 `discardPrompt`，
  界面渲染确认框；系统返回键用 `BackHandler` 转发同一个 `SettingsIntent.Back`。
- **副作用不进状态**：提示与导航走 `Channel`，避免旋转屏幕后重放弹窗或重复返回。
- **页内开关也进状态**：导入面板、历史会话面板、删除确认框这些「纯视觉」开关同样放进 `UiState`，
  好处是旋转屏幕不丢、返回栈重建后与业务状态一致；只有真正的瞬时渲染细节（滚动位置、
  `AnimatedVisibility` 的中间帧）才留在组合函数里。
- **设置页分两层**：`section` 决定渲染根列表还是某个子页。解析 / Token / 翻译 / 对话各占一页，
  根列表只放四行摘要（当前值），「哪块没配好」一眼可见；`Back` 在子页先回列表，只有列表上
  有未保存修改时才弹放弃确认，改到一半点进另一页不会丢草稿。
- **列表项的操作也进状态**：首页长按选中的任务、重命名草稿、待确认删除的 id 都放在 `HomeUiState`，
  旋转屏幕或从任务页返回时不会把正在编辑的重命名弄丢。

## 3. 关键数据模型

### TaskRecord

一条任务同时保存「输入、进度、结果、错误」：

- 输入：`sourceKind`、`sourceUri` / `remoteUrl`、`sizeBytes`、`options`
- 进度：`status`、`stageLabel`、`pagesDone/pagesTotal`、`bytesDone/bytesTotal`
- 续跑：`backendId`、`resumeToken`
- 结果：`markdownPath`、`assetsPath`、`translatedPath`、`translateStatus`
- 错误：`errorKind`、`errorMessage`（中文）

### 状态机

```
DRAFT
  └─ COPYING ── UPLOADING ── PARSING ── DOWNLOADING ── EXTRACTING ── DONE
                                                        │
                                                        └─ TRANSLATING ── DONE
任意运行态 ── CANCELED
任意运行态 ── FAILED（可重试）
```

- `DONE` 表示解析完成；翻译状态单独用 `TranslateStatus` 表示，翻译失败不会把原文结果弄丢。
- `CANCELED` 会删除任务目录；**翻译阶段取消是例外**：保留已解析的 Markdown 与图片，只回退翻译状态。

## 4. 导入流程

### 待上传列表（首页多选）

首页不「选完就传」，而是先把文件摆进一张列表，确认后再统一入队：

1. 选择器返回 `List<Uri>` → `HomeIntent.AddFiles`。
2. `AppViewModel.addFiles` 在 IO 上逐个读名字 / MIME / 大小（`inspect`），写成
   `PendingFile(uriString, name, sizeBytes, problem)`；`problem` 非空表示这份文件传不了
   （格式不支持、已在任务列表中），原因直接显示在列表行里。
3. 列表按「名字+大小」去重（同一份文件可能拿到不同的 content URI），可逐条移除、可清空。
4. 点「开始解析」→ `startPending`：只提交 `ready` 的那部分，其余留在列表里；
   关面板、清空列表、按列表顺序建任务并入队。

### 本地文件 / 分享

1. `MainActivity` 处理 `ACTION_SEND` / `ACTION_VIEW`，取出 `Uri`。
2. `AppViewModel.importUri` / `importUris`：单文件直通，跳过待上传列表。
   - 尝试 `takePersistableUriPermission`，保证后台服务仍能读。
   - 读取文件名、MIME、大小；**本地不设体积上限**（早期那个 20MB 只是随手写的占位，
     精准接口本身能吃 200MB），能不能传由后端能力决定。
   - 重复判定：同一文档 URI，或「文件名 + 大小」一致的任务已存在时**不解析**，提示并跳到已有任务；
     失败/取消的任务不算重复。
   - 创建 `TaskRecord(QUEUED)`，写入 `TaskStore`，然后 `TaskService.startParse` 入队。
3. `TaskRunner.parse`：
   - `FileIntake.copyTo` 以 64KB 为单位流式复制 `content://` 到任务目录，边复制边回调字节进度；
     全程不进内存，也不设中断阈值。
   - `ParserFactory.select` 根据 Token、设置、文件大小选择后端，并按文件名后缀校验格式
     是否落在该后端的能力范围内（`.doc` / `.ppt` 只有精准能解析）。
   - 调用 `DocumentParser.parse`，通过 `ParseProgress` 更新状态与 `resumeToken`。
   - 结果统一落成 `full.md` + 可选资源目录。

### 任务队列（`TaskService`）

前台服务一次只跑一个任务，其余排队：

- `onStartCommand` 只负责入队（`PendingJob(taskId, mode)`，同 id 同模式不重复），
  队列泵 `drain()` 在主线程逐个取队首，任务本身在 IO 协程里跑，`join()` 完再取下一个。
- 早期版本没有队列：每来一个新的 start 就 `cancel()` 上一个，多选导入时只有最后一个能跑完，
  前面几个全被判成「已取消」，看起来就是「只传成功了最后一个」。
- 为什么必须串行：复制、解析、翻译都会写 `tasks.json` 与同一份任务目录，并发只会互相踩。
- 取消：正在跑的掐协程（`TaskRunner` 负责标已取消并清目录）；还在排队的直接从队列摘掉，
  由服务补一次 `CANCELED`——它从来没开始过，`TaskRunner` 不会碰它。
- 通知栏跟着当前任务，并在文案里补「还有 N 个排队」；队列空了才 `stopForeground` + `stopSelf`。
- 进程退出会丢掉整个队列，冷启动时 `TaskActions.recoverInterrupted` 把 `QUEUED` 标成
  「未开始 / 可重试」，不会假装还在跑。

### 远程链接

- 不做预下载，直接把 URL 交给解析后端（MinerU 支持 URL 输入）。
- 仍然创建任务、走同一个前台服务与状态机。

## 5. 解析后端

### 精准解析（`MineruPrecisionParser`）

1. `POST /api/v4/file-urls/batch` 获取预签名上传地址。
2. 对预签名 URL 做流式 `PUT`：**不加 `Authorization`，不设 `Content-Type`**。
3. `POST /api/v4/extract/task/batch` 提交解析任务。
4. 轮询 `GET /api/v4/extract-results/batch/{batch_id}`，把 `batch_id` 写入 `resumeToken`。
5. 下载结果 zip 到任务目录（临时文件，解压后即删）；系统下载方式落 `Android/data/.../Download/`
   中转，复制回任务目录后立刻 `remove`，不留在公共目录。
6. `ZipExtractor` 解压，带 Zip Slip 防护；紧接着 `ResultPruner` 删掉 `*_content_list.json`、
   `*_middle.json`、`*_layout.pdf` 等中间产物，只留 `*.md` 与图片，并清理空目录。
7. `TaskRunner.finishParse` 把结果目录发布到公共下载区（见第 8 节），路径写进 `TaskRecord.publishedPath`。

### 轻量解析（`MineruLiteParser`）

1. `POST /api/v1/agent/parse/file` 或 `POST /api/v1/agent/parse/url`。
2. 轮询 `GET /api/v1/agent/parse/{task_id}`。
3. 取 `data.markdown_url` 下载 Markdown。
4. 限制：单文件 ≤10MB、≤20 页、无图片；格式只认 PDF / 图片 / docx / pptx。
5. 与精准的差异：`.doc`、`.ppt` 这两个老二进制格式轻量接口不认，`ParserFactory.select`
   会直接拦下并提示配置 Token 或另存为 docx / pptx，不必等上传完再让服务端回 -60002。

### 错误归一化

所有后端必须把 HTTP / 业务错误转换成 `core/Errors.kt` 中的类型：

- `AuthError`：401/403、Token 无效
- `FileTooLarge`：请求体超过后端限制（本地不再预判大小）
- `PageLimitExceeded`：页数超限
- `RateLimited`：429
- `NetworkError`：超时、断网、DNS
- `BackendError`：其余后端错误

UI 只展示 `userMessage()`，不解析后端原始 JSON。

## 6. 续跑与进程恢复

`TaskStore` 会把任务元数据持久化到 JSON（节流 + 临时文件原子替换）。

App 启动时 `TaskActions.recoverInterrupted()`（`AppViewModel` 初始化与 `MainActivity` 处理外部 Intent 前都会调用，进程内只执行一次）：

| 任务状态 | 条件 | 动作 |
| --- | --- | --- |
| `PARSING` / `DOWNLOADING` | 有 `resumeToken` + `backendId` | `startResume`，继续轮询 |
| `TRANSLATING` | `markdownPath` 文件仍存在 | `startTranslate`，重新翻译 |
| 其他运行态 | — | 标记失败，提示重新提交 |

上传/复制阶段无法安全续传，因此不会假装恢复。

## 7. 翻译流程

### 7.1 保护不可翻译片段

`MarkdownProtector` 在翻译前把以下内容替换成 `[[n]]`：

- 围栏代码块（含未闭合围栏，保护到文末）
- 行内代码
- 块级公式 `$$...$$`、行内公式 `$...$`（带金额误判保护）
- Markdown 图片 / 链接整体（图片路径与 URL 逐字不变）
- 裸 URL、HTML 标签 / 注释
- 引用式链接定义行
- 表格分隔行 `|---|---|`

翻译后 `restore` 会校验：

- 占位符缺失 → 报错
- 占位符重复 → 报错
- 出现未知占位符 → 报错

校验失败不会写出损坏的译文。

### 7.2 分块

`MarkdownChunker` 按空行切块，并保证：

```kotlin
chunks.joinToString("") { it.text + it.joiner } == source
```

即块与块之间的空行、缩进不会被吞掉或重复。长块会优先在换行、句末标点、空格处切分，并且不会把 `[[n]]` 切断。

### 7.3 调用与校验

`MarkdownTranslationEngine`：

1. 保护 → 分块。
2. 逐块调用 `ChatClient`。
3. 清理模型可能包上的 ```markdown 围栏。
4. 校验占位符、标题层级、反引号数量、表格分隔行。
5. 失败重试（最多 3 次，退避 500ms/1000ms）。
6. 仍失败则把块对半拆开递归翻译（最多两层）。
7. 最终失败抛 `TranslationError`，不写文件。
8. 全部成功后拼接并 `restore`，写入 `translated.md`。

### 7.4 后端选择

`TranslatorFactory` 不预设厂商默认值：设置页填的 Base URL + 模型名 + Key 就是全部配置，
没填齐时直接抛 `TranslationError`（手动重试会先被 `translatorReady` 拦下并提示）。

设置页的「服务商」下拉（`domain/ModelProviders.kt`）只是**填写助手**：选中后把端点与推荐模型写进草稿，
落盘仍然只有 Base URL / 模型 / Key 三个显式字段。当前选中的服务商由地址反推（忽略大小写、末尾斜杠与
可选的 `/v1`），所以手改地址后界面会自动回到「自定义」，不会出现「写着 DeepSeek、地址却是别家」的
自相矛盾状态。翻译的候选里没有 Anthropic——翻译链路只有 OpenAI 兼容一种实现，摆上去只会配出必然失败的组合。

- Base URL 含 `index-translate` → `IndexTranslateTranslator`
  - 必须自定义 `User-Agent`（否则 412）
  - `Authorization: Bearer EMPTY`（未填 Key 时，由 `blankKeyToken` 覆盖）
  - `chat_template_kwargs.enable_thinking = false`
  - `max_tokens = 4096`
- 其他 → `OpenAiCompatibleTranslator`（标准 `/chat/completions`；Key 留空则不发 Authorization 头）

### 7.5 对话（Chat）

`ChatApi` 是协议中间层，上层只看到「送一轮上下文，收文本增量」。
**三套协议都自己解析 SSE，不引厂商 SDK**：

| 协议 | 请求 | 地址 | 增量来源 |
|---|---|---|---|
| Chat Completions | `messages` + `max_tokens` | 相对路径 `chat/completions` | `choices[].delta.content`（也认 `message.content` 与分段数组） |
| Responses | `input` + `instructions` + `max_output_tokens` | 相对路径 `responses` | `response.output_text.delta`，`response.completed` 收流 |
| Anthropic Messages | `system` 顶层 + `max_tokens` 必填 | 相对路径 `v1/messages`（base 归一成域名根） | `content_block_delta`（`text_delta`）与 `content_block_start` |

- 解码器是**纯函数**（`StreamDecoders.kt`：`ChatCompletionsDecoder` / `ResponsesDecoder` /
  `AnthropicDecoder`），输入一帧字符串、输出「文本 / 结束 / 无关」，因此能直接单测，
  不用伪造事件流。三种协议的循环体（含非流式兜底）收在 `SseChatBackend` 里，只写一遍。
- 为什么不用 Anthropic 官方 SDK：`anthropic-java-core` 单个 jar 48.8MB（含整套 beta / bedrock
  模型类与 native-image 元数据），R8 之后安装包仍要多 3.3MB（v2.2.0 → v2.3.0 实测），
  而这里真正用到的只有一条 SSE 流。手写下来是三类事件、两个 header。
- 协议由设置里的 `ChatProtocol` 决定，`AUTO` 时按地址猜（含 `anthropic` / `claude` 走 Messages，
  其余走 Chat Completions）。选了 Anthropic 预设时协议会被一起切到 `ANTHROPIC`，
  换回 OpenAI 兼容的服务商时又回到 `AUTO`，免得「端点换了、协议还留在 Messages」。
- **Responses 侧不发 `temperature`**：那一侧多是推理模型（o 系列、gpt-5），传了直接 400；
  Chat Completions 侧照旧发，因为那边的用户常常真要调。
- 「测试对话服务」真发一条极短消息（不带 System Prompt，测的是端点而不是人格设定）。
  不能拿翻译服务的测试代替：协议与鉴权头不同，模型也可能不同，翻译能通不代表对话能通。
- **模型列表**（`ChatModelCatalog`）：「读取模型列表」按钮按协议取
  `GET models`（OpenAI 兼容 / Responses）或 `GET v1/models`（Anthropic，必须带
  `limit=1000` 并按 `last_id` 翻页，默认只回 20 条）。解析成 `data[].id` /
  `models[].name` / 裸数组三种形状，结果灌进模型下拉框；换端点、协议或 Key 时清空候选。
- `ChatTurns.kt` 统一裁剪上下文：丢掉错误/空占位、合并连续同角色、丢掉开头的 assistant
  （Anthropic 要求首条是 user）。
- 事件流交给 `okhttp-sse`（多行 `data:` 合并、注释/心跳、`retry` 都由它处理）；
  `Api.sse()` 把回调式 `EventSourceListener` 包成挂起式 `SseSession`，
  取消时 `call.cancel()` + 关闭 Channel，不会留下悬挂的 socket。
- 中转站忽略 `stream:true` 返回整段 JSON 时，`SseFrame.Plain` 把响应体原样交给上层走非流式解析。
- `Auth.Token(name)` 把凭据放进任意 header（Anthropic 的 `x-api-key` 走这条），
  `Authorization` 不再是唯一选择。

## 8. 保存、导出与分享

**解析结果本身就落在公共下载区**：`ResultPublisher` 用 `MediaStore.Downloads` 把
`full.md` + `images/` 逐条写进 `下载/Assey/<文档标题>/`，相对路径不变，Markdown 里的
图片引用不用改写。App 内仍保留一份私有副本用于预览、翻译与导出——公共目录不适合做
随机读写的「工作区」，但必须是用户能直接打开的那一份。

- 结果放在 App 外面，用户可能挪走或清理：打开历史任务时校验
  `下载/Assey/<标题>/full.md` 是否还在（只查这一个文件），缺失时页面顶部提示并给出
  「重新保存到下载目录」，用私有副本重新发布。
- 删除任务、重新解析会同步清掉已发布的目录；目录名沿用标题，与导出的 md 同名。
- **重命名会连目录一起改**：`TaskActions.rename` 改标题后调 `ResultPublisher.renameRoot`，
  把该目录下所有文件的 `RELATIVE_PATH` 前缀换掉（MediaStore 里没有「文件夹」实体，只能逐条改）。
  全部成功才算成功，中途失败会把已改的改回去——半套目录名比不改更难找。个别 ROM 不允许改
  这个字段时只改显示名，界面上明说「下载目录未能同步改名」。
- 首页任务卡片：左滑触发删除确认，长按弹出「重命名 / 删除任务与文件」。滑动本身不把卡片划走，
  确认且数据删除后列表项自然消失；否则松手回弹，避免出现「卡片没了但文件还在」的错觉。
- 导出统一走 `MediaStore.Downloads`，目录 `下载/Assey`；`minSdk 35` 无需存储权限。
- 单 Markdown：`<标题>.md` / `<标题>.zh.md`。
- ZIP：包含 `full.md`、可选的 `translated.md`、`images/` 等资源，保持相对路径。
- 分享：复制到 `cache/share`，通过 `FileProvider` + `ACTION_SEND` 发出。
- 写入使用 `IS_PENDING`，失败时删除占位记录，避免下载目录出现半截文件。

## 9. 安全与工程细节

- **网络层只有两处**：`core/net/Api`（Retrofit）负责一切请求；`core/net/Sse`（okhttp-sse）
  负责 OpenAI 兼容侧的流式事件。Retrofit 的用法是「baseUrl + 相对路径」：
  每个 `BackendProfile` 给出归一化好的 baseUrl（补 scheme、补末尾斜杠），接口方法里只写
  `chat/completions`、`api/v4/...` 这样的相对路径；用户把整条接口地址填进设置时，先用
  `BackendProfile.stripEndpoint` 摘掉尾巴。只有**预签名地址**（上传/下载）用 `@Url` 传完整 URL，
  因为它本来就跟 baseUrl 无关。鉴权与超时按 `BackendProfile` 派生 OkHttpClient
  （`ProfileInterceptor` 在请求时现取 Token），所以接口本身不带任何 header 参数。
  非 2xx、反序列化失败、`IOException` 统一在 `Api.call()` 里翻成 `AppError`，
  协程取消仍然是取消（不误报网络错误）。上传（`@PUT` + 自定义 RequestBody）与下载
  （`@Streaming` + `ResponseBody`）也走 Retrofit，进度从字节流里数出来。
- **设置存 DataStore**：`data/store/DataStores.kt` 里声明两个 Preferences DataStore
  （设置、更新提示标记），并挂了 `SharedPreferencesMigration`，老版本的
  `SharedPreferences` 数据在第一次读时自动搬过来、搬完删旧文件。
  `SettingsStore` 对外仍是同步 `snapshot()`（前台服务、解析器、翻译器都在任意线程读它），
  内部用 `MutableStateFlow` 做内存副本，DataStore 的 Flow 负责刷新，写盘异步进行；
  冷启动会同步读一次，避免首屏短暂显示「未配置」。
- **MinerU 只有一个站点**：`https://mineru.net/` 写死在 `MineruApi` 里，不做成可配置项；
  它的预签名上传/下载地址仍然单独走。
- Token / API Key 用 Tink 加密后落盘：AES-256-GCM 数据密钥（keyset）经 Android Keystore
  里的 Master Key 加密，密文带字段 AAD，界面脱敏。
- Token 输入在保存时只去首尾空白（`SettingsForm.toSettings()`），不猜测前缀；界面只露出首尾几位。
- Token 的结论只有一处出口：输入框的 `supportingText`。本地先认「明显有误」（带 `Bearer ` 前缀、
  填成链接、混入中文/空白、长度过短），联网检测由右侧图标按钮手动触发，结论同样落在这行提示里，
  不另开结果卡片。改了 Token 就把旧结论收回（`SettingsIntent.TokenChanged` 重置 TOKEN 探针），
  避免「改过还显示有效」。
- 预签名上传不带鉴权头与 `Content-Type`，避免签名不匹配。
- 上传、下载、`content://` 复制全部流式处理，不整文件进内存。
- 解压前规范化路径，拒绝 `../` 越界（Zip Slip）。
- Android 14+ 声明 `dataSync` 前台服务与 `FOREGROUND_SERVICE_DATA_SYNC` 权限。
- Android 13+ 启动时请求 `POST_NOTIFICATIONS`。
- 任务取消会清理临时文件；翻译阶段取消保留解析结果。
- 所有用户可见错误为中文。
- 更新检查（`data/update/UpdateChecker`）：冷启动请求 GitHub 的 `releases/latest`，单独压
  8 秒总超时（共享 client 的 120 秒读超时是给 SSE 的）；非 2xx、断网、限流、被墙一律返回
  「没有更新」，不弹错误。版本比较用 `core/Version.kt` 的 `compareVersions`：去 `v` 前缀、
  按数字逐段比、段数不足补 0、预发布后缀（`1.3.0-rc1`）不算更新。
- 「只提示一次」按版本记：`assey_update` 里存 `prompted_version`，值与 release 版本相同就不再弹；
  记账发生在弹出之前，进程被杀也不会下次再弹。提示框挂在 `AsseyRoot` 的 NavHost 之外，
  停在哪个页面都浮得上来。

## 10. 验收清单

### 导入

- [ ] 文件选择器选 PDF 能创建任务并开始解析
- [ ] 多选多份文件：列表里逐条显示名称/大小，可单条移除，点「开始解析 N 个」后才开始
- [ ] 多选多份文件：全部依次跑完（不是只有最后一个），前面的不会被判成已取消
- [ ] 队列中的任务显示「排队中」，可在任务页取消，取消后自动接上下一个
- [ ] 再选同一份 PDF 时列表里标记「已在任务列表中」，不产生第二条任务
- [ ] 从其他 App 分享 PDF 能进入并自动开始
- [ ] 粘贴 `https://...pdf` 能创建远程任务
- [ ] 大文件（>20MB）在本地不被拦截；超出后端能力时由后端提示
- [ ] 分享进来的 `content://` 在切后台后仍可读

### 解析

- [ ] 有 Token 时使用精准解析，结果含图片
- [ ] 无 Token 时自动使用轻量解析，并提示无图片
- [ ] 精准解析支持 pipeline / vlm / MinerU-HTML
- [ ] 页码范围、OCR、公式、表格开关生效
- [ ] 进度显示已处理页/总页与阶段
- [ ] 锁屏/切后台任务继续
- [ ] 通知栏可取消，取消后临时文件清理
- [ ] 进程被杀后重开 App，轮询中的任务继续
- [ ] 401 显示「Token 无效」类中文提示
- [ ] 429 显示限流提示

### 结果

- [ ] 标题、列表、表格、图片预览正确
- [ ] 图片相对路径能加载
- [ ] 解析完成后「下载/Assey/<标题>/」下只有 full.md 与 images/，没有 json / layout pdf
- [ ] 在系统文件管理器里能直接打开该目录，图片正常显示
- [ ] 手动删掉该目录后重进任务，顶部提示「结果不见了」并可一键重新保存
- [ ] 导出单 Markdown 到「下载/Assey」
- [ ] 导出 ZIP 含 Markdown 与 `images/`
- [ ] 分享 Markdown / ZIP 能打开系统分享面板

### 翻译

- [ ] 默认解析完成后自动翻译
- [ ] 设置里可关闭自动翻译
- [ ] 结果页可手动重译
- [ ] 原文与译文都保留，可切换
- [ ] 代码块、行内代码、公式、URL、图片路径逐字不变
- [ ] 长文分块后不丢不重
- [ ] 模型丢占位符时明确报错，不写损坏文件
- [ ] 翻译失败后原文仍可查看、导出

### 设置

- [ ] Token 加密保存，重装前不丢失
- [ ] Token 输入框脱敏，可切换显示
- [ ] 「测试 Token 是否有效」（输入框右侧图标）给出明确结果
- [ ] 翻译 Base URL / 模型 / Key 可修改
- [ ] 选服务商会自动填端点与推荐模型，改地址后回落到「自定义」
- [ ] 模型可从候选里选，也可直接手填
- [ ] 「测试翻译服务」能返回示例译文
- [ ] 「测试对话服务」能返回模型回复；改了端点/模型/Key 后旧结论自动消失
- [ ] 改了没保存就返回（含系统返回键），会先提示「放弃未保存的修改？」

### 更新

- [ ] 有比当前版本更新的 release 时，冷启动弹一次提示，显示当前/最新版本与摘要
- [ ] 点「以后再说」后，同一版本不再弹；换新版本后还会再弹一次
- [ ] 断网、GitHub 不可达时没有任何报错或弹窗

## 11. 简化说明

| 简化 | 影响 | 何时需要升级 |
| --- | --- | --- |
| 单任务 | 导入新任务会取消旧任务 | 需要批量时改成任务队列 + 多通知 |
| JSON 持久化 | 任务多时全量读写 | 任务数上百时换 Room |
| 无深层链接 | 只能从 App 内进入页面 | 需要分享/外链直达时给 NavHost 加 deepLinks |
| Markdown 引擎拉高工具链 | 库用 Kotlin 2.4.21 编译，项目必须跟到 2.4.21 + KSP 2.3.14 | 依赖回落时必须整体降版本，不能只降其中一个 |
| 图表渲染用不熟 | 引擎自带 Mermaid/PlantUML，体积偏大 | 包体敏感时可排除 `diagram-render` |
| 翻译按空行分块 | 极端长表格可能被拆 | 可改成按 AST 分块 |
| 无多语言 | 只有中文 UI | 需要英文 UI 时抽 strings |
| 无账号 | Token 只在本机 | 需要多设备时加同步服务 |

## 12. 新增解析后端

1. 在 `data/parser/` 新建实现：

```kotlin
class MyParser(private val http: Http) : DocumentParser {
    override val id = ID
    override val supportsImages = true

    companion object {
        const val ID = "my-parser"
    }

    override suspend fun parse(
        request: ParseRequest,
        onProgress: (ParseProgress) -> Unit
    ): ParseResult {
        // 1. 上传 / 提交
        // 2. onProgress(ParseProgress(ParseStage.PARSING, resumeToken = taskId))
        // 3. 轮询
        // 4. 下载并解压，返回 markdown + assetsDir
        // 所有错误转换成 AppError.*
    }

    override suspend fun resume(
        resumeToken: String,
        dataId: String,
        options: ParseOptions,
        onProgress: (ParseProgress) -> Unit
    ): ParseResult {
        // 用 resumeToken 继续轮询
    }
}
```

2. 在 `ParserFactory` 中注册：

```kotlin
private val mine: DocumentParser by lazy { MyParser(http) }

fun byId(id: String?) = when (id) {
    MyParser.ID -> mine
    // ...
}
```

3. 如果需要在设置页暴露新选项，只加 `ParserKind` 枚举值与文案；`TaskRunner`、`TaskRecord`、UI 结果页都不用改。

## 13. 新增翻译后端

1. 实现 `Translator`：

```kotlin
class MyTranslator(
    private val http: Http,
    private val baseUrl: String,
    private val model: String,
    private val apiKey: String
) : Translator {
    override val id = "my-translator"

    override suspend fun translate(
        markdown: String,
        target: String,
        onProgress: (done: Int, total: Int) -> Unit
    ): String {
        // 复用 MarkdownTranslationEngine，只提供 ChatClient
        val engine = MarkdownTranslationEngine(
            chat = MarkdownTranslationEngine.ChatClient { prompt ->
                // 调用你的 HTTP 接口，返回纯文本
            }
        )
        return engine.translate(markdown, target, onProgress)
    }
}
```

2. 在 `TranslatorFactory.create` 中按 Base URL / 设置选择实现。

3. UI 与 `TaskRunner` 不需要任何改动。
