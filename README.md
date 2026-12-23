<p align="center">
  <img src="图标/知返-1024.png" width="88" alt="知返图标" />
</p>

<h1 align="center">知返（Zhifan）</h1>

<p align="center">
  面向理论课程、考前冲刺与长时记忆的离线原生 Android 主动回忆复习应用<br />
  <strong>纯 Java 8 · Android View / Canvas · 零第三方 UI 框架依赖</strong>
</p>

<p align="center">
  当前版本：<strong>v2.1.6</strong>（<code>versionCode 34</code>） · 最低 Android 8.0（API 26） ·
  <a href="CHANGELOG.md">版本记录</a> ·
  <a href="recall-study/native/README.md">原生版开发说明</a> ·
  <a href="recall-study/README.md">网页版工程说明</a>
</p>

---

## 核心特性

### 1. FSRS-4.5 动态记忆调度与防假熟练
- **难度与稳定性追踪**（`Planner.java`）：为每道题独立维护难度（`d`）与稳定性（`s`），熟卡遗忘或标为「有点模糊」不再简单归零；考前模式自动抬高目标留存率（临考 ≤5 天升至 `0.95`）并对高风险薄弱卡做考前截断。
- **流畅度与上下文校准**：根据 EMA 自适应单题耗时判断秒答与卡顿，支持同考点健康兄弟卡当日避让与错题连带回拉、到期/薄弱分组按章节交错排题。
- **防假熟练交互**（`Practice.java`）：四选一重复或复习时自动打乱选项顺序（首次作答与含「以上/上述/皆/均正确」等固定语序选项保持原序）；选择/判断答对后可一键降档为「模糊」；查看提示或单独遮回填空会自动折算稳定性并提前复测；错题按扩展间隔（没记住 `+4` 题与轮末、模糊 `+7` 题）复练。
- **巩固与回顾**（`Pages.java`、`Recap.java`）：首页在完成今日计划或出现弱项时提供「睡前 5 分钟巩固」；学习记录页展示考前/当前预计留存率与高风险题速练；回顾日历按月点亮并支持按日期/类别重练。

### 2. 多题型主动回忆与助记
- 支持 **名词解释、挖空速记、记忆闪卡、选择练习、判断辨析、计算题**。
- 挖空题支持逐空揭晓、单独遮回，最后一空揭晓后自动进入核对与自评；长名词/闪卡提供自动首词骨架提示，计算题支持分步公式提示。
- 答案区内置 `GlassSheet` **个人助记**（随 v1 JSON 备份导出/导入）、`Motion.Fold` **同考点对照卡**，以及可缩放原图查看器。

### 3. AI 直接制题与离线多格式导入
- **OpenAI 兼容接口直连**（`AiMaker.java`）：在「我 → 我的题库 → AI 直接制题（API）」支持豆包方舟、DeepSeek（默认 `deepseek-flash`，支持看图/PDF）、硅基流动、OpenAI 等 HTTPS 接口。
- **图片与 PDF 流水线**：支持多图自然排序与原生 `PdfDocument` 一键合并导出 PDF；原生 `PdfRenderer` 导入 PDF 并指定页码范围、每 5 页自动分批（第 1 批锁定课程与章节，后续 2 路并发，随时可停止并保留已生成题目）。
- **离线导入与迁移**（`BankIO.java`、`Backup.java`、`FilesHub.java`）：支持标准 JSON、AI JSON、三列 TSV 导入（自动剥离 `<think>`、容错尾逗号、映射 `"提示"` 字段），支持 v1 JSON 学习记录跨版本迁移（可选保留 `d`/`s`、`notes`、`timing`）。

### 4. 纯原生液态玻璃光学与动效系统
- **冷启动流光开屏**（`LaunchSplash.java`）：仅冷启动播放一次，轻点或返回键可跳过；清亮水晶片质感、左上角一笔贯通至回环箭头、`saveLayerAlpha` 离屏单层均匀淡出，并与主页内容块及底栏交错上浮衔接。
- **切题海浪与翻卡反馈**（`SwipeEdge.java`、`QuestionPager.java`、`ClozeText.java`、`ClozeFlame.java`、`FrameLight.java`）：松手确认后两束电光蓝沿周界分裂汇合成斜向海浪完成旧→新揭晓；挖空遮住原地冰青溶解、揭晓拉开蓝色光幕；答对反馈支持「辉光 / 礼花 / 关闭」三选一。
- **玻璃材质与底栏弹簧**（`GlassFinish.java`、`GlassRail.java`、`ButtonLens.java`、`Liquid.java`、`Motion.java`、`DockRefraction.java`、`CompletionMark.java`）：按钮按压在触点附近弧面隆起并随机改变入光方向与宽度；底栏支持按住预览与拖回取消，Android 13+ 通过 AGSL 着色器实现曲面折射，Android 12 使用 RenderNode 分区采样；完成页采用纯平镜面翡翠玻璃徽章。
- **外观与无障碍降级**：支持浅色 / 深色 / 跟随系统，可独立关闭液态玻璃，并严格遵循系统「关闭动画」设置。

---

## 图标与近期版本

<p align="left">
  <img src="图标/知返-新旧对比.png" width="420" alt="知返新旧图标对比" />
</p>

> 完整 22 个版本归档记录（`1.2.0 → 2.1.6`）见 [CHANGELOG.md](CHANGELOG.md)。为保持仓库轻量且不泄露个人课程数据，大型 `.apk` 安装包、工程归档 `.zip`、本地演示录屏、测试报告与私人题库/原图已通过 `.gitignore` 排除，不在 Git 仓库中托管。

| 版本 | versionCode | 核心变更摘要 |
| :--- | :---: | :--- |
| **2.1.6** | 34 | 新增离线定时消息通知系统；统一全应用液态按压交互与动态呼吸追踪光效，无边框列表行普及悬浮液态外框并修复窄圆角折痕；升级 3D 玻璃管液柱、去雾清透语义玻璃与双层翡翠「本轮完成」徽章 |
| **2.1.5** | 33 | 新增冷启动液态玻璃流光开屏动画；统一全应用背景渐变真源与浅色 `colorAccent`（`#0062CC`）；图标由左上角一笔贯通至回环箭头，双 Pass 渲染消除接头缝隙与圆帽溢光，`saveLayerAlpha` 统一淡出并错峰上浮进入主页 |
| **2.1.4** | 32 | 更新书页与回环箭头桌面图标（含 Android 13+ 单色主题图层）；玻璃按钮触点局部形变与随机方向反光；自评栏接续按钮形变与光线 |
| **2.1.3** | 31 | 海浪切题轻点仅结束转场防误触；切后台/历史题自动暂停计时；末题回看解析与模糊重练日历逻辑；停止 AI 制题时取消排队批次并保留已生成题目 |
| **2.1.2** | 30 | 周界分裂斜向海浪切题与双图层透明快照揭晓；填空原地冰青溶解与全题型翻卡统一；纯平镜面翡翠完成徽章 |
| **2.1.0** | 28 | 深度记忆提效（流畅度校准、助记、同考点对照、睡前巩固、留存率仪表盘）；AI 直接制题（API）与原生 PDF 分批闭环 |
| **2.0.10** | 27 | 挖空蓝色光幕、答对反馈三选一、蓄光切题、统一玻璃弹层 `GlassSheet` 与页间联动反光 `TabLight` |

---

## 仓库结构

```text
.
├── README.md                  # 项目总览与快速开始
├── CHANGELOG.md               # 1.2.0 → 2.1.6 完整版本改动历史
├── 图标/                      # 正式应用图标 SVG/PNG 及新旧对比图
└── recall-study/
    ├── native/                # 原生 Android 工程（当前主线，包名 cn.zhifan.nativeapp）
    │   ├── app/src/main/      # Java 源码、Manifest、矢量图标与主题资源
    │   ├── tests/             # 设备端回归测试 Verify 与动效对拍脚本
    │   ├── build.ps1          # 离线签名打包脚本（支持 -Course / -KeyDir / -TestBuild）
    │   ├── THIRD_PARTY_NOTICES.txt
    │   └── README.md          # 原生版架构、构建、测试与复用详述
    ├── content/               # 通用示例课程、题库模板、TSV 示例与制题提示词
    ├── src/                   # 历史网页版源码（1.x，同时作为动效数值对照）
    ├── android/               # 历史 WebView 包装壳工程
    ├── tests/                 # 网页版 Node 测试
    ├── 题库使用说明.md
    └── README.md              # 网页版工程说明
```

---

## 快速开始与构建

### 环境要求
- **JDK 17**（设置 `JAVA_HOME`）
- **Android SDK Platform 34** 与 **Build Tools 34.0.0**（设置 `ANDROID_HOME`）
- 构建与源码中必须保持 `recall-study/content` 与 `recall-study/native` 的并列关系。

### 1. 使用示例课程离线签名打包
本仓库不包含私人课程 `course.json` 与原图；首次从 Git 克隆后可直接传入仓库自带的 [example.json](recall-study/content/example.json)（或你自己的课程 JSON）：

```powershell
cd recall-study\native
.\build.ps1 -Course ..\content\example.json -Output .\ZhifanExample.apk
```

- 默认会在 `recall-study/native/.local-signing/` 自动生成独立签名（已加入 `.gitignore`，切勿提交私钥或密码）。
- 后续若要对同一包名覆盖升级并保留学习记录，必须持续通过 `-KeyDir` 传入同一个签名目录。

### 2. Gradle 调试包与 Android Studio
- 用 Android Studio 直接打开 `recall-study/native/`，同步 Gradle 8.7 后运行 `app`（调试包使用 `.debug` 后缀，与正式版数据隔离）。
- 命令行也可执行 `.\gradlew.bat :app:assembleDebug`（若需离线构建且已备齐内置 `content/course.json`，可加 `--offline`）。

### 3. 设备端自动化回归测试
```powershell
cd recall-study\native
.\build.ps1 -TestBuild -Course ..\content\example.json -Output .\test.apk
adb -s <设备序列号> install -r .\test.apk
adb -s <设备序列号> shell am instrument -w cn.zhifan.nativeapp.tests/cn.zhifan.nativeapp.Verify
```

独立测试包 `cn.zhifan.nativeapp.tests` 与正式版/调试版数据完全隔离，测试完成后卸载即可。更多测试模式（`-e motion true`、`-e audit true`、`-e buttons true`、`-e lightDemo true` 等）见 [原生版开发说明](recall-study/native/README.md#安卓回归测试)。

### 4. 复用模板与文档
- [原生版开发说明](recall-study/native/README.md) · [网页版工程说明](recall-study/README.md) · [题库使用说明](recall-study/题库使用说明.md)
- [示例课程 example.json](recall-study/content/example.json) · [题库模板.json](recall-study/content/题库模板.json) · [知返通用制题提示词.txt](recall-study/content/知返通用制题提示词.txt) · [题库导入示例.tsv](recall-study/content/题库导入示例.tsv)

---

## 隐私、权限与第三方声明

- **核心复习完全离线**：学习记录、助记、计划与导入题库均保存在本机私有存储，不进行云端同步。
- **网络权限说明**：`android.permission.INTERNET` 仅在你主动使用「AI 直接制题（API）」请求自行配置的 HTTPS 接口时使用；API Key 仅存本机且不会随记录备份导出。
- **第三方致谢**：底栏交互、边光及液态玻璃实现参考与致谢见 [THIRD_PARTY_NOTICES.txt](recall-study/native/THIRD_PARTY_NOTICES.txt)。
