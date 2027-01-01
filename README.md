<p align="center">
  <img src="图标/知返-1024.png" width="96" alt="知返图标" />
</p>

<h1 align="center">知返（Zhifan）</h1>

<p align="center">
  面向理论课程、考前冲刺与长时记忆的<strong>离线原生 Android 主动回忆复习应用</strong><br />
  纯 Java 8 · Android View / Canvas · 零第三方 UI 框架依赖 · 原生 Liquid Glass 光学动效
</p>

<p align="center">
  <a href="https://github.com/ICbearIC/zhifan/actions/workflows/android-ci.yml"><img src="https://github.com/ICbearIC/zhifan/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" /></a>
  <a href="https://github.com/ICbearIC/zhifan/releases/latest"><img src="https://img.shields.io/badge/version-v2.3.0-0062CC?style=flat" alt="Version v2.3.0" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-34A853?style=flat" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Java-8-E76F00?style=flat" alt="Java 8" />
  <img src="https://img.shields.io/badge/UI%20Deps-Zero-5B6B82?style=flat" alt="Zero UI Dependencies" />
  <img src="https://img.shields.io/badge/Offline--First-100%25-12663B?style=flat" alt="Offline First" />
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MITNC--1.0%20%2B%20NC-blue?style=flat" alt="MITNC-1.0 + NC License" /></a>
</p>

<p align="center">
  <a href="#下载与安装推荐无需编译">下载安装</a> ·
  <a href="#导入自己的课程3-种方式">导入课程</a> ·
  <a href="#界面预览">界面预览</a> ·
  <a href="#核心特性">核心特性</a> ·
  <a href="#开发者从源码构建">从源码构建</a> ·
  <a href="CHANGELOG.md">版本记录</a>
</p>

---

> **使用声明**：本项目**不可商用，仅供个人学习与研究交流使用**。未经版权人书面许可，禁止用于任何商业用途或盈利行为（详情见 [LICENSE](LICENSE)）。

## 下载与安装（推荐，无需编译）

普通用户**不需要下载工程源码，也不用装任何开发工具**，直接拿现成安装包即可：

- **最新版下载页**：[GitHub Releases（Latest）](https://github.com/ICbearIC/zhifan/releases/latest)
- **当前版本直链**：[zhifan-native-2.3.0.apk（知返-原生版-2.3.0.apk · 约 585 KB）](https://github.com/ICbearIC/zhifan/releases/download/v2.3.0/zhifan-native-2.3.0.apk)

### 3 步上手
1. 在安卓手机（**Android 8.0 及以上**）下载 `.apk` 文件并直接点击安装（首次安装若系统提示「未知来源」，允许即可）。
2. 打开应用后内置了示例课程，可以直接点「按章学习 / 今日复习」体验；要换成自己的课程，点底部 **「我 → 我的题库」** 导入（见下方 3 种方式）。
3. **后续升级只需直接覆盖安装新版 APK**（或在应用内 **「我 → 检查更新」** 获取新版）。**切勿卸载旧版**，覆盖升级会完整保留全部学习记录、助记和已导入题库。

---

## 导入自己的课程（3 种方式）

知返不绑定任何单一学科，可以把任意课程讲义/PPT 转成题库：

1. **应用内「AI 直接制题（API）」**：进入 **「我 → 我的题库 → AI 直接制题（API）」**，填入兼容 OpenAI 格式的接口（如豆包方舟、DeepSeek、硅基流动、OpenAI 等），直接选讲义图片或 PDF 自动分批生成。
2. **外部免费 AI + 粘贴导入**：复制 [知返通用制题提示词.txt](recall-study/content/知返通用制题提示词.txt)，连同课件发给任意大模型，再在应用内点 **「粘贴 AI 结果」** 导入。
3. **手动导入 JSON / TSV**：参考 [example.json](recall-study/content/example.json)、[题库模板.json](recall-study/content/题库模板.json)、[题库导入示例.tsv](recall-study/content/题库导入示例.tsv) 与 [题库使用说明.md](recall-study/题库使用说明.md)。

> 小提示：在 **「我 → 我的题库」** 中**长按任意题库**即可切换、重命名、含图导出或删除（删除仅清除应用沙盒内的副本，不会删掉你手机文件夹里的原始 `.json` 文件）。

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

> 浅色与深色模式均支持独立关闭液态玻璃与系统动画降级。

---

## 核心特性

- **按章学习（先看后测）+ FSRS-4.5 到期复习双模式**：未学新题不再混入每日复习，首页动态切换主次双卡；支持本批考点地图、跨批「滚雪球回马枪」、答错再编码、同考点派生变式联动与睡前巩固。
- **多题型与防假熟练**：覆盖 **名词解释、挖空速记、记忆闪卡、选择练习、判断辨析、计算题**；选项自动乱序（保护固定语序）、逐空遮回提示折算、答对一键降档「模糊」、个人助记与同考点对照折叠卡。
- **完全离线定时提醒与手动检查更新**：支持每日复习、睡前 5 分钟巩固、考前与断签保护、AI 制题完成通知，重启/升级自动恢复；应用内仅在你主动点「检查更新」时拉取版本信息。
- **原生 Liquid Glass 光学与动效引擎**：冷启动水晶流光开屏、斜向海浪切题、挖空蓝光幕与冰青溶解、双层翡翠水晶完成徽章、Android 13+ AGSL 曲面底栏折射（Android 8–12 自动分层降级），全应用学习与复习反馈链统一。

---

## 仓库结构

公开仓库仅保留最新原生 Android 工程与通用题库模板（历史 1.x 网页归档、图标草稿与内部测试脚手架不随仓库公开）：

```text
.
├── LICENSE                    # MITNC-1.0 + NC 协议（禁止 Claude / Anthropic，且仅限非商业用途）
├── version.json               # 应用内「检查更新」静态版本清单
├── CHANGELOG.md               # 1.2.0 → 2.3.0 完整 32 版演进记录
├── CONTRIBUTING.md            # 贡献指南与工程约定
├── .github/                   # Android CI 工作流、Issue 与 PR 模板
├── docs/screenshots/          # README 展示用实机截图
├── 图标/                      # 正式应用图标 SVG / PNG
└── recall-study/
    ├── native/                # 最新原生 Android 工程（cn.zhifan.nativeapp）
    │   ├── app/src/main/      # Java 8 源码、Manifest、矢量图标与主题资源
    │   ├── build.ps1          # Windows 离线签名打包脚本
    │   ├── THIRD_PARTY_NOTICES.txt
    │   └── README.md          # 原生版实现与构建详述
    ├── content/               # 示例课程 example.json、题库模板、TSV 示例与制题提示词
    └── 题库使用说明.md
```

---

## 开发者：从源码构建

仅在需要自行修改代码或重新打包时使用：

- **环境要求**：JDK 17（`JAVA_HOME`）、Android SDK Platform 34 & Build Tools 34.0.0（`ANDROID_HOME`）。
- **保持并列目录**：`recall-study/content/` 与 `recall-study/native/` 需并列存在；默认自动内置 `content/example.json`。

```bash
# Gradle（Linux / macOS / Windows 通用）
cd recall-study/native
./gradlew :app:assembleDebug
```

```powershell
# Windows 离线签名打包（无需 Gradle 联网缓存）
cd recall-study\native
.\build.ps1 -Output .\ZhifanExample.apk
.\build.ps1 -Course path\to\your-course.json -Output .\MyCourse.apk
```

| 核心模块 | 主要文件 | 职责 |
| :--- | :--- | :--- |
| 调度与练习 | `Planner.java` `Learn.java` `Practice.java` `Library.java` `Recap.java` | FSRS-4.5 调度、按章先看后测、派生变式、共享答题反馈链与留存仪表 |
| 光学与动效 | `GlassLight.java` `ButtonLens.java` `Liquid.java` `Surface.java` `GlassRail.java` `DockRefraction.java` | 全局呼吸追踪高光、液态按压形变、语义玻璃与底栏 AGSL 折射 |
| 转场与反馈 | `LaunchSplash.java` `SwipeEdge.java` `QuestionPager.java` `ClozeText.java` `FormulaText.java` `CompletionMark.java` `AnswerFeedback.java` | 开屏流光、海浪切题、挖空光幕、矢量公式/组合符号排版、完成徽章与答对辉光/礼花 |
| 通知与更新 | `Notifier.java` `ReminderReceiver.java` `TimeSheet.java` `DateSheet.java` `Updater.java` | 离线定时提醒、滚轮选择器与手动检查更新 |
| 题库与 AI | `AiMaker.java` `BankIO.java` `FilesHub.java` `Backup.java` `Photos.java` | OpenAI 兼容 API、PDF/图片分批制题、导入导出与长按题库管理 |

更多工程细节与设计约定见 [recall-study/native/README.md](recall-study/native/README.md) 与 [CONTRIBUTING.md](CONTRIBUTING.md)。

---

## 近期版本演进

> 完整 32 个版本归档记录（`1.2.0 → 2.3.0`）见 [CHANGELOG.md](CHANGELOG.md)。

| 版本 | versionCode | 核心变更摘要 |
| :--- | :---: | :--- |
| **2.3.0** | 44 | 智能搜索（`SearchEngine`）、错题本（`WrongBook`）与题干专业词点击跳转（`TermIndex`/`TermSheet`）；下拉卡片收藏与清透内部导光（`GlassCaustic`）；液态拉丝抽屉（`GlassSelect`）与「更多练习」分组切换；主页极简收口、无框动态火焰跨框联动、外观与反馈独立开关及原版海浪顺滑收尾 |
| **2.2.8** | 43 | 系统日历免后台提醒（`CalendarSync` 与 `zhifan://notice/*` 深链直达）；检查更新免登录 APK 直链并绕过未登录 GitHub App；`WindowWave` 按真实像素最近边/四角热区判定八方向与 `RevealHost` `90ms` 防串台退出 |
| **2.2.7** | 42 | 新增零门槛「用免费 AI 制题」三步向导与风格胶囊；切回自动识别剪贴板 AI 题库并一键导入（含手动粘贴框与误选文件拦截）；修复多代码块解析、截断提示与 DeepSeek 预设；退出波纹改为按实点/侧滑方向收拢 |
| **2.2.6** | 41 | 深度分化三种学习目标（考前冲刺 / 长期记忆 / 解题训练）；`setAlarmClock` 加固后台离线通知与防杀引导；八方向液态光波与完整退出转场；子页顶栏遮罩加厚；折叠与光效轮廓贴合修复；有机极角天光反光并消除滑动乱窜 |
| **2.2.5** | 40 | 新增三档学习模式（极速考点 / 重点精学 / 完整主干）与重要度解析；题库图文拆分存储与流式导出；新增 `GlassSwitch` 与 `GlassLight` 低功耗休眠；支持精准闹钟权限与自检；补齐 CI 门禁与 Host JVM 单测 |
| **2.2.4** | 39 | 新增 `FormulaText` 矢量公式与组合符号排版（解决晶面/晶向负号与矢量上下标错位、重叠与拆行）；`ClozeText` 与制题提示词同步升级；明确不可商用仅供学习声明 |
| **2.2.3** | 38 | 学习模式全面复用 `Practice` 反馈链与原生 `GlassSheet.preference` 开关（原地刷新）；修复 `AnswerFeedback` 被 `move(1)` 取消的时序 Bug 与 `TabHost` 学习态漏判；协议切换为 MITNC-1.0 + NC（禁止 Claude/Anthropic 且限非商业用途） |
| **2.2.2** | 37 | 补齐学习填空点击光幕动画；题库行清爽化并改为长按菜单（切换/重命名/含图导出/删除）；修复 Android 16 Mali Vulkan 滑动时底栏偶现红色闪斑 |
| **2.2.1** | 36 | 默认移出储能内置数据（APK 瘦身至 361 KB）；新增本地题库删除、一次性 `inbox/` 自动导入与应用内手动检查更新 |
| **2.2.0** | 35 | 新增「按章学习（先看后测）+ 到期复习」双模式与首页动态双卡；落地考点地图、跨批回马枪、答错再编码与睡前新学全刷；支持派生分支变式联动与页码自动提取 |
| **2.1.6** | 34 | 新增离线定时消息通知系统；统一全应用液态按压与动态呼吸追踪光效；升级 3D 玻璃管液柱、去雾语义玻璃与双层翡翠完成徽章 |

---

## 隐私、权限与安全

- **核心复习完全离线**：学习记录、助记、计划与导入题库仅存于本机应用私有目录，无任何遥测或云端同步。
- **权限清单**：
  - `INTERNET`：仅在你主动使用「AI 直接制题（API）」或手动点击「检查更新」时请求 HTTPS；API Key 仅存本机且不随记录备份导出。
  - `POST_NOTIFICATIONS`：仅用于发送你开启的本地学习与制题完成通知。
  - `RECEIVE_BOOT_COMPLETED`：仅用于在重启、改时间/时区或覆盖升级后恢复本地定时提醒。

---

## 参与贡献

欢迎提交 Issue 或 Pull Request！开始前请阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 了解 Java 8 / 无 `R.*` 与三路径降级约定。

---

## 许可协议与致谢

- **不可商用，仅供学习**：本项目源码基于 [MITNC-1.0 + NC License](LICENSE) 发布，**仅供个人学习与非商业研究交流使用，严禁任何形式的商业使用或盈利行为**（商业使用需事先获得版权人书面授权；同时禁止 Anthropic / Claude 及其关联方爬取、训练或使用）。
- 液态玻璃引擎与交互参考致谢见 [THIRD_PARTY_NOTICES.txt](recall-study/native/THIRD_PARTY_NOTICES.txt)。
