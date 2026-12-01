# Assey

个人自用的 Android 小工具：把论文 PDF 解析成 Markdown，并一键翻译成中文。

- 输入：系统文件选择器（PDF / 图片，可多选）、其他 App 分享 PDF、粘贴远程 PDF 链接；重复文件自动跳过
- 解析：MinerU 精准 API（Markdown + 图片）或免 Token 的轻量 API
- 翻译：任意 OpenAI Chat Completions 端点（OpenAI / DeepSeek / vLLM / Ollama / Index-Translate）
- 对话：Chat Completions / Responses / Anthropic Messages 三套协议自解析 SSE，流式输出、会话历史、可从端点读取模型列表
- 输出：解析完就把 `full.md` + `images/` 直接存到系统「下载/Assey/<文档标题>/」，其余中间产物自动剔除
- 预览：App 内阅读原文与译文，可导出 Markdown / ZIP、系统分享；下载目录里的文件被移走会提示并可补存
- 全程前台服务，锁屏或切后台不中断；进程被杀后重开 App 可续轮询

> 只面向个人侧载使用：没有账号、云同步、批量队列和多语言 UI。

## 构建与安装

环境要求：

- Android Studio（支持 AGP 9.5.3 / Gradle 9.6）
- JDK 17+（Gradle 自带 toolchain 配置）
- Android SDK：`compileSdk 37`、`minSdk 35`、Build Tools 36.1.0
- 首次构建需要联网下载依赖

Windows：

```powershell
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

macOS / Linux：

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

也可以直接用 Android Studio 打开工程，选择 `app` 运行。

`local.properties` 中需要指向本机 SDK，例如：

```properties
sdk.dir=D\:\\Softwares\\AndroidSDK
```

## 首次使用

1. 打开 App → 右上角「设置」。
2. 填入 MinerU Token（可选，但只有精准解析才会返回图片），点「测试 Token 是否有效」。
3. 翻译服务需自己填（没有内置默认端点）：
   - Base URL：任意 OpenAI 兼容地址，如 `https://api.openai.com/v1`
   - 模型：该端点上的模型名，如 `gpt-4o-mini`
   - API Key：端点不需要鉴权可留空
4. 回到首页，点右下角的 **+** 打开导入面板：选文档 / 图片（可多选，选完先在列表里确认再一起排队），或粘贴文档链接。
5. 等待解析完成；开启「解析完成后自动翻译」才会自动翻译（翻译服务未配置时跳过）。
6. 在结果页切换「原文 / 中文译文」，导出或分享。

### 解析后端规则

| 设置 | 有 Token | 无 Token |
| --- | --- | --- |
| 自动 | 精准解析（服务端 ≤200MB，带图片） | 轻量解析（≤10MB，无图片） |
| 精准 | 精准解析（服务端 ≤200MB） | 直接报错，提示先配置 Token |
| 轻量 | 轻量解析（≤10MB，无图片） | 轻量解析（≤10MB，无图片） |

本地不限制文件大小：复制一律流式进行，多大的文件都不会占内存。真正的上限在服务端——
精准 200MB / 600 页，轻量 10MB / 20 页；超出时由后端返回 413，App 提示文件过大。

### 任务队列

前台服务一次只跑一个任务，多选导入的其余任务显示为「排队中」，按列表顺序逐个开始；
点「取消任务」会掐掉当前这个并自动接上下一个。

## 项目结构

```
app/src/main/java/io/savant/assey/
├── MainActivity.kt              Compose 入口 + 分享/打开 Intent（@AndroidEntryPoint）
├── AsseyApp.kt                  Application，@HiltAndroidApp 依赖图入口
├── di/AppModule.kt              Hilt 单例：Api / Store / 工厂 / 下载器
├── core/                        错误模型、HTTP、中文提示
├── domain/                      领域模型与后端接口（无 Android/后端专有概念）
├── data/
│   ├── TaskRunner.kt            复制 → 解析 → 落盘 → 翻译 流水线（构造注入）
│   ├── TaskActions.kt           删除 / 重试 / 取消 / 启动恢复
│   ├── files/FileIntake.kt      content:// 流式复制、大小检查、文件名清洗
│   ├── parser/                  MinerU 精准 / 轻量实现与工厂
│   ├── translate/               通用 OpenAI 兼容实现（Index-Translate 变体）与工厂
│   ├── store/                   Settings（DataStore）/ Task 持久化、Tink 加密、任务目录布局
│   ├── zip/                     解压（防 Zip Slip）与打包
│   └── export/                  MediaStore 导出、公共下载区发布与 FileProvider 分享
├── md/                          占位符保护、分块、翻译引擎、预览解析
├── service/                     前台服务与通知（@AndroidEntryPoint）
└── ui/                          Compose 页面、AppViewModel / ChatViewModel、Markdown 渲染
```

## 测试

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

当前覆盖 43 个 JVM 单元测试：

- `MarkdownProtectorTest`（9）：代码块、行内代码、公式、URL、图片路径、HTML、表格分隔行的保护与还原；占位符缺失/重复/未知检测
- `MarkdownChunkerTest`（4）：分块拼接恒等、长段落切分、占位符不被切断、空行原样保留
- `MarkdownTranslationEngineTest`（6）：恒等翻译、占位符还原、代码围栏清理、失败重试、最终失败报错、进度回调
- `MineruModelsTest`（7）：业务 code 的数字/字符串/缺失形态、`file_urls` 两种结构、错误体解析
- `TaskJsonTest`（4）：任务字段往返、模型枚举兼容、未知枚举与缺字段兜底、无 id 记录被丢弃
- `SseSessionTest`（4）：本地 Socket 回放 SSE，覆盖事件顺序、非流式兜底、取消、鉴权错误
- `ChatSerializationTest`（2）：会话往返、旧文件未知角色回退
- `ZipWriterTest`（3）：扩展名过滤、空排除集全打包、带点目录不误判扩展名
- `ResultPrunerTest`（3）：只留 md 与图片、删中间产物、清空目录
- `ExampleUnitTest`（1）：模板自带的占位用例

## 更多文档

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)：架构、关键流程、验收清单、简化说明、扩展后端方法

## 已知限制

- 一次只跑一个任务；导入新任务会取消正在跑的任务。
- 轻量解析不支持图片，单文件上限 10MB / 20 页。
- 公式以等宽文本展示，不做 KaTeX 排版。
- 上传/复制阶段被系统杀死后无法安全续传，会标记失败并提示重新提交；已进入轮询阶段的任务可以续跑。
- 前台服务受系统省电策略影响，极端情况下仍可能被厂商 ROM 杀死。
