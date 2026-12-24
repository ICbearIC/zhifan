<p align="center">
  <img src="图标/知返-1024.png" width="96" alt="知返图标" />
</p>

<h1 align="center">知返（Zhifan）</h1>

<p align="center">
  面向理论课程、考前冲刺与长时记忆的<strong>离线原生 Android 主动回忆复习应用</strong><br />
  纯 Java 8 · Android View / Canvas · 零第三方 UI 框架依赖 · 纯原生 Liquid Glass 光学动效
</p>

<p align="center">
  <a href="https://github.com/ICbearIC/zhifan/actions/workflows/android-ci.yml"><img src="https://github.com/ICbearIC/zhifan/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" /></a>
  <img src="https://img.shields.io/badge/version-v2.2.3-0062CC?style=flat" alt="Version v2.2.3" />
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-34A853?style=flat" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Java-8-E76F00?style=flat" alt="Java 8" />
  <img src="https://img.shields.io/badge/UI%20Deps-Zero-5B6B82?style=flat" alt="Zero UI Dependencies" />
  <img src="https://img.shields.io/badge/Offline--First-100%25-12663B?style=flat" alt="Offline First" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MITNC--1.0%20%2B%20NC-blue?style=flat" alt="MITNC-1.0 + NC License" /></a>
</p>

<p align="center">
  <a href="#界面预览">界面预览</a> ·
  <a href="#核心特性">核心特性</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#导入自己的课程">导入课程</a> ·
  <a href="CHANGELOG.md">版本记录</a> ·
  <a href="CONTRIBUTING.md">参与贡献</a>
</p>

---

## 界面预览

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/screenshots/stats-light.png" alt="学习记录（浅色）" /><br />
      <sub><b>学习记录 · 浅色</b><br />3D 圆柱玻璃管与发光液柱</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/stats-dark.png" alt="学习记录（深色）" /><br />
      <sub><b>学习记录 · 深色</b><br />动态追踪高光与留存率仪表</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/quiz-dark.png" alt="选择练习作答（深色）" /><br />
      <sub><b>选择练习 · 深色</b><br />去雾清透语义玻璃与水晶圆标</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/screenshots/complete-light.png" alt="本轮完成徽章（浅色）" /><br />
      <sub><b>本轮完成 · 浅色</b><br />双层翡翠水晶徽章与脆弹入场</sub>
    </td>
  </tr>
</table>

> 以上截图取自真机/模拟器实拍（`v2.1.6`），浅色与深色均支持独立关闭液态玻璃与系统动画降级。

---

## 核心特性

### 1. FSRS-4.5 动态记忆调度与防假熟练
- **难度与稳定性追踪**（`Planner.java`）：每道题独立维护难度（`d`）与稳定性（`s`），熟卡遗忘或标为「有点模糊」不会粗暴归零；临考模式自动抬高目标留存率（≤5 天升至 `0.95`）并对高风险卡做考前截断。
- **流畅度与上下文校准**：根据 EMA 自适应单题耗时判断秒答与卡顿，支持同考点健康兄弟卡当日避让与错题连带回拉、分组按章节交错排题。
- **防假熟练机制**（`Practice.java`）：四选一重复/复习自动打乱选项顺序（保护「以上/上述/皆正确」等固定语序选项）；答对后可一键降档为「模糊」；查看提示或单独遮回填空会自动折算稳定性并提前复测。
- **睡前巩固与留存仪表**（`Pages.java`、`Recap.java`）：首页动态生成「睡前 5 分钟巩固」；学习记录展示考前/当前预计留存率、3D 玻璃管七日活跃图与高风险题速练。

### 2. 多题型主动回忆与离线定时提醒
- 完整支持 **名词解释、挖空速记、记忆闪卡、选择练习、判断辨析、计算题**。
- 挖空题支持逐空揭晓与单独遮回；长名词/闪卡提供首词骨架提示，计算题支持分步公式提示；答案区内置 **个人助记**、**同考点对照折叠卡** 与可缩放原图查看器。
- **完全离线定时通知**（`Notifier.java`、`ReminderReceiver.java`、`ReminderBootReceiver.java`、`TimeSheet.java`）：提供每日复习、睡前 5 分钟巩固、考前与断签保护、AI 制题完成提醒，支持重启、改时区及覆盖升级自恢复，点击直达对应巩固队列。

### 3. AI 直接制题（OpenAI 兼容）与多格式离线导入
- **直连 API 制题**（`AiMaker.java`）：在「我 → 我的题库 → AI 直接制题（API）」兼容豆包方舟、DeepSeek（默认 `deepseek-flash`）、硅基流动、OpenAI 等 HTTPS 接口。
- **图片与 PDF 流水线**：多图自然排序 + 原生 `PdfDocument` 合并导出 PDF；原生 `PdfRenderer` 按页码范围导入 PDF，每 5 页自动分批并发生成，随时可暂停并保留已生成题目。
- **容错导入与迁移**（`BankIO.java`、`Backup.java`、`FilesHub.java`）：支持标准 JSON、AI JSON、三列 TSV 导入（自动剥离 `<think>`、容错尾逗号、映射 `"提示"` 字段），支持 v1 JSON 学习记录完整迁移。

### 4. 纯原生 Liquid Glass 光学与动效引擎
- **全局呼吸与追踪光效**（`GlassLight.java`、`Surface.java`、`ButtonLens.java`、`Liquid.java`）：单一 `Choreographer` 驱动全屏慢呼吸与指尖/滚动追踪高光；全应用按钮、胶囊、分段滑块、无边框菜单项与选择弹层统一为同源 `ButtonLens + Liquid + GlassPress.swell` 按压形变，按需懒分配消除滚动与展开尖峰。
- **流体转场与反馈**（`LaunchSplash.java`、`SwipeEdge.java`、`QuestionPager.java`、`ClozeText.java`、`ClozeFlame.java`、`CompletionMark.java`）：冷启动水晶流光开屏；周界分裂斜向海浪切题；挖空原地冰青溶解与蓝色光幕；双层翡翠水晶「本轮完成」徽章（`560–720 ms` 脆弹落位）；答对反馈支持「辉光 / 礼花 / 关闭」。
- **跨版本折射适配**：Android 13+ 使用 AGSL 着色器实现底栏曲面折射（`DockRefraction.java`），Android 12 使用 RenderNode 分区采样，Android 8–11 平滑回退至轻量光学底色。

---

## 原生架构速览

| 模块 | 核心文件 | 职责 |
| :--- | :--- | :--- |
| 记忆调度与练习 | `Planner.java` `Learn.java` `Practice.java` `Library.java` `Recap.java` | FSRS-4.5 调度、按章先看后测与派生变式联动、防假熟练、搜索卡库、日历回顾与留存仪表 |
| 光学与动效引擎 | `GlassLight.java` `ButtonLens.java` `Liquid.java` `Surface.java` `GlassFinish.java` `GlassRail.java` `DockRefraction.java` | 全局呼吸光、按压网格形变、语义薄片玻璃、底栏 AGSL 折射 |
| 转场与仪式反馈 | `LaunchSplash.java` `SwipeEdge.java` `QuestionPager.java` `ClozeText.java` `ClozeFlame.java` `CompletionMark.java` `Confetti.java` | 开屏动画、斜向海浪切题、填空光幕、完成徽章与答对反馈 |
| 通知与时间弹层 | `Notifier.java` `ReminderReceiver.java` `ReminderBootReceiver.java` `TimeSheet.java` `DateSheet.java` | 离线闹钟调度、开机/升级恢复、滚轮时间与日期选择器 |
| 题库与 AI 流水线 | `AiMaker.java` `BankIO.java` `FilesHub.java` `Backup.java` `Photos.java` | OpenAI 兼容 API、PDF/图片处理、JSON/TSV 解析与记录备份 |

---

## 快速开始

### 环境要求
- **JDK 17**（配置 `JAVA_HOME`）
- **Android SDK Platform 34** 与 **Build Tools 34.0.0**（配置 `ANDROID_HOME`）
- 保持 `recall-study/content/` 与 `recall-study/native/` 的并列关系。

### 方式一：Gradle / Android Studio（开箱即编译）
公开仓库不包含个人课程 `course.json`；首次克隆后，Gradle 会**自动回退使用自带示例题库** [example.json](recall-study/content/example.json)：

```bash
cd recall-study/native
./gradlew :app:assembleDebug
```

也可直接用 Android Studio 打开 `recall-study/native/` 同步 Gradle 8.7 后运行 `app`（调试包后缀 `.debug`，与正式包数据隔离）。

### 方式二：Windows 离线签名打包（`build.ps1`）
不依赖 Gradle 联网缓存，仅使用本机 JDK 与 Android SDK；未传 `-Course` 且不存在 `content/course.json` 时同样自动使用 `example.json`：

```powershell
cd recall-study\native
.\build.ps1 -Output .\ZhifanExample.apk
.\build.ps1 -Course path\to\your-course.json -Output .\MyCourse.apk
```

- 首次运行会自动在 `recall-study/native/.local-signing/` 生成独立签名（已加入 `.gitignore`，切勿提交私钥）。
- 后续覆盖升级同一包名时，请持续通过 `-KeyDir` 传入同一个签名目录以保留学习记录。

### 设备端自动化回归测试
```powershell
cd recall-study\native
.\build.ps1 -TestBuild -Output .\test.apk
adb -s <设备序列号> install -r .\test.apk
adb -s <设备序列号> shell am instrument -w cn.zhifan.nativeapp.tests/cn.zhifan.nativeapp.Verify
```

更多专项测试参数（`-e buttons true`、`-e audit true`、`-e motion true -e glass true` 等）见 [原生版开发说明](recall-study/native/README.md#安卓回归测试)。

---

## 导入自己的课程

知返不绑定任何单一学科，可通过三种方式填入自己的题库：

1. **应用内 AI 直接制题**：进入「我 → 我的题库 → AI 直接制题（API）」，填入兼容接口与 Key 后上传讲义图片或 PDF 自动分批生成。
2. **外部 AI + 粘贴导入**：复制 [知返通用制题提示词.txt](recall-study/content/知返通用制题提示词.txt)，连同课件发给任意大模型，再在应用内「粘贴 AI 结果」。
3. **手动编写 JSON / TSV**：参考 [example.json](recall-study/content/example.json)、[题库模板.json](recall-study/content/题库模板.json)、[题库导入示例.tsv](recall-study/content/题库导入示例.tsv) 与 [题库使用说明.md](recall-study/题库使用说明.md)。

---

## 仓库结构

```text
.
├── LICENSE                    # MITNC-1.0 + NC 协议（禁止 Claude / Anthropic，且仅限非商业用途）
├── CONTRIBUTING.md            # 贡献指南与工程约定
├── CHANGELOG.md               # 1.2.0 → 2.2.3 完整 26 版演进记录
├── .github/                   # Android CI 工作流、Issue 与 PR 模板
├── docs/screenshots/          # README 展示用实机截图
├── 图标/                      # 应用图标 SVG/PNG 及新旧对比图
└── recall-study/
    ├── native/                # 原生 Android 工程（当前主线，cn.zhifan.nativeapp）
    │   ├── app/src/main/      # Java 8 源码、Manifest、矢量图标与主题资源
    │   ├── tests/             # 设备端回归测试 Verify 与动效对拍脚本
    │   ├── build.ps1          # 离线签名打包脚本
    │   ├── THIRD_PARTY_NOTICES.txt
    │   └── README.md          # 原生版架构、测试与构建详述
    ├── content/               # 示例课程、题库模板、TSV 示例与制题提示词
    ├── src/                   # 历史网页版源码（1.x，兼作动效数值对照）
    ├── android/               # 历史 WebView 包装壳工程
    ├── tests/                 # 网页版 Node 测试
    └── 题库使用说明.md
```

---

## 近期版本演进

> 完整 26 个版本归档记录（`1.2.0 → 2.2.3`）见 [CHANGELOG.md](CHANGELOG.md)。大型 `.apk`、工程 `.zip`、私人题库与原图已通过 `.gitignore` 排除，不在 Git 仓库中托管。

| 版本 | versionCode | 核心变更摘要 |
| :--- | :---: | :--- |
| **2.2.3** | 38 | 学习模式全面复用 `Practice` 反馈链与原生 `GlassSheet.preference` 开关（原地刷新）；修复 `AnswerFeedback` 被 `move(1)` 取消的时序 Bug 与 `TabHost` 学习态漏判；协议切换为 MITNC-1.0 + NC（禁止 Claude/Anthropic 且限非商业用途） |
| **2.2.2** | 37 | 补齐学习填空点击光幕动画；题库行清爽化并改为长按菜单（切换/重命名/含图导出/删除）；修复 Android 16 Mali Vulkan 滑动时底栏偶现红色闪斑 |
| **2.2.1** | 36 | 默认移出储能内置数据（APK 瘦身至 361 KB）；新增本地题库删除、一次性 `inbox/` 自动导入与应用内手动检查更新 |
| **2.2.0** | 35 | 新增「按章学习（先看后测）+ 到期复习」双模式与首页动态双卡；落地考点地图、跨批回马枪、答错再编码与睡前新学全刷；支持派生分支变式联动、制题提示词升级与 `ref` 页码自动提取 |
| **2.1.6** | 34 | 新增离线定时消息通知系统；统一全应用液态按压与动态呼吸追踪光效，无边框行普及悬浮液态外框并修复窄圆角折痕；升级 3D 玻璃管液柱、去雾语义玻璃与双层翡翠「本轮完成」徽章 |
| **2.1.5** | 33 | 冷启动液态玻璃流光开屏动画；统一背景渐变真源与浅色 `colorAccent`（`#0062CC`）；双 Pass 轮廓裁剪与分层上浮进主页 |
| **2.1.4** | 32 | 新版书页与回环箭头图标（含 Android 13+ 单色主题图层）；玻璃按钮触点局部形变与随机方向反光 |
| **2.1.3** | 31 | 海浪切题防误触；切后台/历史题自动暂停计时；末题回看解析与模糊重练日历逻辑；AI 制题停止取消排队批次 |
| **2.1.2** | 30 | 周界分裂斜向海浪切题与双图层透明快照揭晓；填空原地冰青溶解与全题型翻卡统一 |
| **2.1.0** | 28 | 深度记忆提效（流畅度校准、助记、同考点对照、睡前巩固、留存仪表）；AI 直接制题与原生 PDF 分批闭环 |

---

## 隐私、权限与安全

- **核心复习完全离线**：学习记录、助记、计划与导入题库均仅存于本机应用私有目录，无任何遥测或云端同步。
- **权限清单**：
  - `INTERNET`：仅在你主动使用「AI 直接制题（API）」请求自行配置的 HTTPS 接口，或手动点击「检查更新」拉取版本信息时使用；API Key 仅存本机且不随记录备份导出。
  - `POST_NOTIFICATIONS`：仅用于发送你开启的本地学习与制题完成通知。
  - `RECEIVE_BOOT_COMPLETED`：仅用于在重启、修改时间/时区或覆盖升级后恢复本地定时提醒。

---

## 参与贡献

欢迎提交 Issue 或 Pull Request！开始前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 了解环境准备、Java 8 / 无 `R.*` 约定与真机回归测试方式。

---

## 开源协议与致谢

- 本项目源码基于 [MITNC-1.0 + NC License](LICENSE) 发布（禁止 Anthropic / Claude 及其关联爬取与训练，且仅限非商业用途；商业使用需事先获得书面授权）。
- 液态玻璃引擎与交互参考致谢见 [THIRD_PARTY_NOTICES.txt](recall-study/native/THIRD_PARTY_NOTICES.txt)。
