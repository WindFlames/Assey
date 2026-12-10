# 更新日志

本项目的所有重要变更都会记录在这个文件里。

格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，
版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [2.5.0] - 2026-12-10

### 新增

- 界面文案迁入 string 资源（`values/strings.xml`，约 200 条），并补全英文版 `values-en/`，
  为多语言打基础
- 设置页新增「外观」分组：可手动切换主题模式（跟随系统 / 浅色 / 深色）与界面语言
  （跟随系统 / 中文 / English）；语言切换走系统 per-app language，主题即时生效
- 会话记录改用 Room 持久化：会话与消息两张表，消息级联删除，靠 orderIndex 稳定排序

### 变更

- 设置页视觉重构：入口行图标加色调圆底，子页字段按语义分卡片；卡片内下拉改
  「标签 ······ 值 ›」扁平行样式（组件新增 `flat` 参数，首页用法不受影响）；
  保存栏只在有未保存修改时出现
- 时间源统一毫秒截断（`core/Time.kt`），内存精度与 tasks.json / sessions.json 的
  磁盘精度对齐，列表排序不再抖动

### 构建

- Gradle wrapper 升 9.9.3；补 material3 1.5.0、Room 2.8.5、datastore 等依赖

## [2.4.0] - 2026-12

### 变更

- 去掉 Anthropic 官方 SDK，三套对话协议（Chat Completions / Responses / Messages）
  全部自行解析 SSE，并支持从端点读取模型列表

## [2.3.0] - 2026-12

### 变更

- 网络层收敛到 Retrofit 语义（baseUrl + 相对路径）；Anthropic 短暂改官方 SDK；
  设置存储迁 Preferences DataStore

## [2.2.0] - 2026-12

### 新增

- 支持 Word / PPT 解析；多选改待上传列表；任务串行队列（一次只跑一个任务）

### 构建

- 合并 release workflow 的构建与发布两个 job

## [2.1.0] - 2026-12

### 新增

- 冷启动检查 GitHub Release，有新版本只提示一次

### 变更

- 设置改「列表 + 子页」结构；任务可重命名、滑动删除；Markdown 图片改 Coil 加载

## [2.0.0] - 2026-12

### 变更

- 界面大改版与配置更新

## [1.5.0] - 2026-12

### 新增

- 四页统一 UiState 状态机；设置页支持服务商预设；下拉菜单选项说明改长按弹出

## 早期版本

1.0.0 ~ 1.4.x 为项目起步阶段，变更细节见对应 tag 的提交历史。
