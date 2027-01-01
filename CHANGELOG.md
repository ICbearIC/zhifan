# 知返 · 版本改动历史（CHANGELOG）

本文件基于工作区内实际留存的 **32 个版本归档**（网页 / WebView 版 `1.2.0–1.7.1`、原生 Android 版 `2.0.0–2.3.0`），结合 APK 元数据（`aapt2 dump badging`）、工程压缩包逐文件 SHA-256 差异、各版 `README.md` 与 `classes.dex` 比对整理。

> **归档说明**
> 1. **`1.2.0` → `1.6.3` 无中间归档**：`1.2.0`（`versionCode 5`）至 `1.6.3`（`versionCode 14`）之间未留存中间版本包，`1.6.3` 条目汇总了相对 `1.2.0` 的累积变更。
> 2. **`2.0.0` 架构切换**：自 `2.0.0`（`versionCode 17`）起，由 WebView 包装壳（`cn.zhifan.recall`）切换为纯原生 Java / Android View / Canvas 应用（`cn.zhifan.nativeapp`），可与 1.x 并存安装，学习记录通过 v1 JSON 备份导入/导出迁移。
> 3. **`2.0.8` 仅留存 APK**：`2.0.8`（`versionCode 25`）未保留对应工程 ZIP，改动项通过比对 `2.0.7`、`2.0.8`、`2.0.9` 三个 APK 的 `classes.dex` 类名、方法名与界面字符串提取证实。

---

## 版本总览

| 版本 | versionCode | 时间（本地文件） | 形态与包名 | 核心主题 | 归档产物 |
| :--- | :---: | :--- | :--- | :--- | :--- |
| [2.3.0](#230) | 44 | 2027-01-01 12:24 | 原生 Android (`cn.zhifan.nativeapp`) | 智能搜索与错题本、题干专业词跳转、下拉收藏与清透内部导光、液态拉丝抽屉与主页极简收口、无框动态火光跨框联动及原版海浪顺滑收尾 | [APK](知返-原生版-2.3.0.apk)（无 ZIP） |
| [2.2.8](#228) | 43 | 2026-12-26 16:34 | 原生 Android (`cn.zhifan.nativeapp`) | 系统日历免后台提醒（`CalendarSync`）、更新免登录 APK 直链与绕过 GitHub App、像素最近距离波纹与防串台退出 | [APK](知返-原生版-2.2.8.apk)（无 ZIP） |
| [2.2.7](#227) | 42 | 2026-12-26 15:07 | 原生 Android (`cn.zhifan.nativeapp`) | 零门槛「免费 AI 制题」三步向导、剪贴板自动识别导入、退出动画按实点方向收拢、DeepSeek 预设与多代码块解析修复 | [APK](知返-原生版-2.2.7.apk)（无 ZIP） |
| [2.2.6](#226) | 41 | 2026-12-26 14:03 | 原生 Android (`cn.zhifan.nativeapp`) | 三种学习目标深度分化、闹钟级离线通知加固、八方向液态光波与完整退出、顶栏遮罩加厚、轮廓贴合修复与有机极角天光反光 | [APK](知返-原生版-2.2.6.apk)（无 ZIP） |
| [2.2.5](#225) | 40 | 2026-12-25 16:30 | 原生 Android (`cn.zhifan.nativeapp`) | 三档学习模式（极速考点/重点精学/完整主干）、题库图文拆存、GlassSwitch 与低功耗呼吸场、精准闹钟提醒及 CI 门禁 | [APK](知返-原生版-2.2.5.apk)（无 ZIP） |
| [2.2.4](#224) | 39 | 2026-12-24 20:09 | 原生 Android (`cn.zhifan.nativeapp`) | FormulaText 矢量公式与组合符号排版、挖空与制题提示词同步升级、明确不可商用仅供学习声明 | [APK](知返-原生版-2.2.4.apk)（无 ZIP） |
| [2.2.3](#223) | 38 | 2026-12-24 19:14 | 原生 Android (`cn.zhifan.nativeapp`) | 学习模式全套交互反馈与原生开关统一、宿主底栏/收藏键适配与 MITNC-1.0 + NC 许可切换 | [APK](知返-原生版-2.2.3.apk)（无 ZIP） |
| [2.2.2](#222) | 37 | 2026-12-24 18:49 | 原生 Android (`cn.zhifan.nativeapp`) | 学习填空点击光幕动画补齐、题库长按菜单清爽化与底栏滑动偶现红色修复 | [APK](知返-原生版-2.2.2.apk)（无 ZIP） |
| [2.2.1](#221) | 36 | 2026-12-24 17:11 | 原生 Android (`cn.zhifan.nativeapp`) | 移出储能内置瘦身至 361 KB、新增删除本地题库、应用内手动检查更新与一次性 `inbox/` 自动导入 | [APK](知返-原生版-2.2.1.apk)（无 ZIP） |
| [2.2.0](#220) | 35 | 2026-12-24 15:25 | 原生 Android (`cn.zhifan.nativeapp`) | 按章学习（先看后测）与复习双模式、4 项记忆提效、派生分支变式联动与制题/页码升级 | [APK](知返-原生版-2.2.0.apk)（无 ZIP） |
| [2.1.6](#216) | 34 | 2026-12-23 17:21 | 原生 Android (`cn.zhifan.nativeapp`) | 离线定时消息通知、全应用统一液态按压与动态呼吸光效、3D 玻璃柱/去雾语义玻璃与双层翡翠完成徽章 | [APK](知返-原生版-2.1.6.apk)（无 ZIP） |
| [2.1.5](#215) | 33 | 2026-12-22 18:05 | 原生 Android (`cn.zhifan.nativeapp`) | 冷启动液态玻璃流光开屏动画、统一色板与分层进主页过渡 | [APK](知返-原生版-2.1.5.apk)（无 ZIP） |
| [2.1.4](#214) | 32 | 2026-12-22 10:47 | 原生 Android (`cn.zhifan.nativeapp`) | 新版书页与回环箭头图标、玻璃按钮局部形变与反光、自评栏衔接 | [APK](知返-原生版-2.1.4.apk)（无 ZIP） |
| [2.1.3](#213) | 31 | 2026-12-21 21:44 | 原生 Android (`cn.zhifan.nativeapp`) | 切题防误触、题卡动效、练习计时与完成状态、AI 制题取消修复 | [APK](知返-原生版-2.1.3.apk)（无 ZIP） |
| [2.1.2](#212) | 30 | 2026-12-21 20:58 | 原生 Android (`cn.zhifan.nativeapp`) | 切题双点周界分裂斜向海浪、全题型翻卡/填空溶解动效升级与平透镜面翡翠完成徽章 | [APK](知返-原生版-2.1.2.apk)（无 ZIP） |
| [2.1.1](#211) | 29 | 2026-12-21 17:14 | 原生 Android (`cn.zhifan.nativeapp`) | 全场景长按边框裁切修复与重绘矢量自适应应用图标 | [APK](知返-原生版-2.1.1.apk)（无 ZIP） |
| [2.1.0](#210) | 28 | 2026-12-21 16:49 | 原生 Android (`cn.zhifan.nativeapp`) | 深度记忆提效 + AI 直接制题（OpenAI 兼容 API）与 PDF 闭环 | [APK](知返-原生版-2.1.0.apk) / [工程 ZIP](知返-原生安卓-2.1.0-可复用工程.zip) |
| [2.0.10](#2010) | 27 | 2026-12-21 16:15 | 原生 Android (`cn.zhifan.nativeapp`) | 挖空蓝色光幕、答对反馈三选一、蓄光切题与统一玻璃弹层 | [APK](知返-原生版-2.0.10.apk) / [工程 ZIP](知返-原生安卓-2.0.10-可复用工程.zip) |
| [2.0.9](#209) | 26 | 2026-12-21 15:09 | 原生 Android (`cn.zhifan.nativeapp`) | FSRS-4.5 动态记忆调度、防假熟练交互与 v1 备份 `d`/`s` 兼容 | [APK](知返-原生版-2.0.9.apk) / [工程 ZIP](知返-原生安卓-2.0.9-可复用工程.zip) |
| [2.0.8](#208) | 25 | 2026-12-21 12:59 | 原生 Android (`cn.zhifan.nativeapp`) | 日期选择弹层 `DateSheet`、回顾日历重构、清透玻璃按钮与光学反馈 | [APK](知返-原生版-2.0.8.apk)（无 ZIP） |
| [2.0.7](#207) | 24 | 2026-12-21 11:18 | 原生 Android (`cn.zhifan.nativeapp`) | 练习页独立单手收藏键与 `GlassFinish` 浅色玻璃材质 | [APK](知返-原生版-2.0.7.apk) / [工程 ZIP](知返-原生安卓-2.0.7-可复用工程.zip) |
| [2.0.6](#206) | 23 | 2026-12-21 10:52 | 原生 Android (`cn.zhifan.nativeapp`) | 松手确认切题、全屏边光 `SwipeEdge` 与主/我双页水平联动过渡 | [APK](知返-原生版-2.0.6.apk) / [工程 ZIP](知返-原生安卓-2.0.6-可复用工程.zip) |
| [2.0.5](#205) | 22 | 2026-12-21 10:39 | 原生 Android (`cn.zhifan.nativeapp`) | 底栏按住透镜预览与拖回取消、按钮静止去常亮描边与触点双段高光 | [APK](知返-原生版-2.0.5.apk) / [工程 ZIP](知返-原生安卓-2.0.5-可复用工程.zip) |
| [2.0.4](#204) | 21 | 2026-12-21 10:22 | 原生 Android (`cn.zhifan.nativeapp`) | 滑动切题容器 `QuestionPager` 与 Android 13+ AGSL 底栏折射 `DockRefraction` | [APK](知返-原生版-2.0.4.apk) / [工程 ZIP](知返-原生安卓-2.0.4-可复用工程.zip) |
| [2.0.3](#203) | 20 | 2026-12-20 21:55 | 原生 Android (`cn.zhifan.nativeapp`) | 外观收敛为浅色/深色/跟随系统、共享玻璃轨道 `GlassRail` 与窗口波纹开合 | [APK](历史版本/原生安卓/知返-原生版-2.0.3.apk) / [工程 ZIP](历史版本/原生安卓/知返-原生安卓-2.0.3-可复用工程.zip) |
| [2.0.2](#202) | 19 | 2026-12-20 15:17 | 原生 Android (`cn.zhifan.nativeapp`) | 弹簧物理与动效对拍（`Spring` / `FoldRim` / `FrameLight` + 60/90/120 Hz 脚本） | [APK](历史版本/原生安卓/知返-原生版-2.0.2.apk) / [工程 ZIP](历史版本/原生安卓/知返-原生安卓-2.0.2-可复用工程.zip) |
| [2.0.1](#201) | 18 | 2026-12-20 14:52 | 原生 Android (`cn.zhifan.nativeapp`) | 曲面高光与 Android 12+ RenderNode 局部磨砂、`-e motion true` 帧时间基准 | [APK](历史版本/原生安卓/知返-原生版-2.0.1.apk) / [工程 ZIP](历史版本/原生安卓/知返-原生安卓-2.0.1-可复用工程.zip) |
| [2.0.0](#200) | 17 | 2026-12-20 14:43 | 原生 Android (`cn.zhifan.nativeapp`) | 原生 Android 首版发布（Java / View / Canvas 完整重写，兼容 1.x 记录迁移） | [APK](历史版本/原生安卓/知返-原生版-2.0.0.apk) / [工程 ZIP](历史版本/原生安卓/知返-原生安卓-2.0.0-可复用工程.zip) |
| [1.7.1](#171) | 16 | 2026-12-20 13:57 | 网页 / WebView APK (`cn.zhifan.recall`) | 面板展开中途反向收起、底栏点按/拖动调优（网页线终版） | [工程 ZIP](历史版本/网页版/知返-1.7.1-可复用工程.zip) / [APK](网页版/知返-储能复习.apk) / [HTML](网页版/知返-储能记忆练习.html) |
| [1.7.0](#170) | 15 | 2026-12-20 13:34 | 网页 / WebView APK (`cn.zhifan.recall`) | 公共题干 `stem`（145 题）、移动端防长按误选与弧形亮边面板展开 | [工程 ZIP](历史版本/网页版/知返-1.7.0-可复用工程.zip) |
| [1.6.3](#163) | 14 | 2026-12-20 11:19 | 网页 / WebView APK (`cn.zhifan.recall`) | 底部双栏重构、WebGL2 液态玻璃底栏/按钮、月历练习回顾与滑动切题 | [工程 ZIP](历史版本/网页版/知返-1.6.3-可复用工程.zip) |
| [1.2.0](#120) | 5 | 2026-12-19 21:45 | 网页 / WebView APK (`cn.zhifan.recall`) | 初始归档基线（储能 7 章 287 题 + 74 张原图、每日计划、AI 批量导入与离线 WebView APK） | [工程 ZIP](历史版本/网页版/知返-储能记忆练习-可复用工程.zip) |

---

## 原生 Android 版（`cn.zhifan.nativeapp`）

## [2.3.0]

- [知返-原生版-2.3.0.apk](知返-原生版-2.3.0.apk)（`versionCode 44`，2027-01-01 12:24，598,972 字节，0 张内置原图，内置通用 `example.json`）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.8` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `3658BDCA4E31408D1EDE18B4BE313E48AF541B6C317953898BE39F179866DF65`
- **智能搜索、错题本与题干专业词跳转**（`SearchEngine.java`、`WrongBook.java`、`TermIndex.java`、`TermSheet.java`、`Library.java`、`Planner.java`）：新增多字段分词模糊检索引擎与命中高亮；新增自动归集错题本与答对自动移出策略，支持在自由练习中按错题筛选；自动提取当前课程专业名词词条并在题干/解析中高亮标注，点击即弹出词条定义与关联考点。
- **刷题手势、回看交互与原版海浪顺滑收尾**（`QuestionPager.java`、`SwipeEdge.java`、`Practice.java`、`Learn.java`）：新增下拉卡片收藏（液态玻璃圆形星标 + 进度环 + 金黄泛光与全屏液态玻璃联动）；重构历史回看底部操作栏（独立遮挡/揭示宽条与回到当前题键，支持长按卡片重新评估掌握度）；保留原版原地稳卡与紧贴屏幕四边的液态海浪置换，微调起步曲线（`560–640 ms`）、加密至 `30×46` 网格与 `22 dp` 五次水波边，并改单通道 1:1 接管 + 无尖峰柔雾汇合收尾，消除末尾双绘增白与断崖熄灭。
- **清透内部导光、液态拉丝抽屉与主页极简重构**（`GlassCaustic.java`、`GlassSelect.java`、`StreakFlame.java`、`GlassLight.java`、`GlassFinish.java`、`Pages.java`、`Ui.java`）：新增厚亚克力内部导光引擎与长卡底部柔边羽化（`FadeScrollView`），浅色卡片边框升级为清透极细冰蓝发丝边；新增 `GlassSelect` 液态拉丝抽屉（连续 $C^2$ 涌出、断颈回弹、1:1 裁切与双区折边毛玻璃）承接「更多练习」分组模式切换；主页精简为「按章学习 + 今日复习」（20:00 后自动弹出睡前巩固），右上角放置无框动态起伏火焰并经 `GlassLight.LocalEmitter` 实时照亮邻近液态玻璃框架；设置合并「外观与反馈」，新增按钮风格（图标优先 / 文字标签）、静止休眠省电与首页元素独立开关。
- **可选自建云同步客户端脱敏支持**（`AuthStore.java`、`CloudClient.java`、`SyncEngine.java`、`AccountUi.java`）：支持配置自建 HTTPS 同步服务（默认留空、零内置私有地址），核心复习仍保持 100% 离线优先。
- **验证**：`node recall-study/native/tests/ci-checks.cjs` 6/6 全过；正式签名包通过 `apksigner verify`、`zipalign`、`assets/course.json` 逐字节核验与 `classes.dex` 零私密字符串审计；MuMu「测试用」通过 `unitOnly`（含 `CloudSyncChecks`、`SearchAndWrongChecks`、`TermAndReviewChecks`、`OpticalAndFavoriteChecks`）、`swipeDemo`（2,504 项）与 `audit`（97 项）。

## [2.2.8]

- [知返-原生版-2.2.8.apk](知返-原生版-2.2.8.apk)（`versionCode 43`，2026-12-26 16:34，455,613 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.7` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `AB96FEE7B5D7A2A8257AF05841C21ACCEA9C770BE094672ED47E394DDD2BDAE0`
- **系统日历免后台提醒**（`CalendarSync.java`、`Notifier.java`、`MainActivity.java`、`Pages.java`、`AndroidManifest.xml`）：新增 `READ_CALENDAR` / `WRITE_CALENDAR` 权限与纯 Java 规划器，将未来 3 天「每日复习 / 睡前巩固 / 考前与断签保护」日程同步到系统日历（无本地日历时自动创建专属「知返复习」日历），绕过国产 ROM 自启动与后台高耗电限制。今日计划完成后自动撤回当日日程，支持「1 分钟后日历测试」、深链 `zhifan://notice/*` 直达及零权限手动写入兜底；激活后自动收起电池/准点告警卡并取消重复本地闹钟。
- **检查更新免登录 APK 直链跳转**（`Updater.java`、`Pages.java`、`AndroidManifest.xml`）：`ReleaseInfo` 完整保留 `mirrors` 列表并新增 `resolveDirectDownload(...)`（`HEAD` / `Range GET` 不跟随跳转逐跳探测，自动跳过 `/login` 重定向，直达 `release-assets.githubusercontent.com` / 对象存储直链）；新增 `<queries>` 与 `openInBrowser(...)` 显式选取非 `com.github.*` 真实浏览器打开，避开未登录 GitHub App 拦截。
- **像素最近距离八方向波纹与防串台退出**（`WindowWave.java`、`RevealHost.java`、`BankIOChecks.java`）：将 `WindowWave.direction(...)` 改为按屏幕真实像素计算距四边距离与四角热区，消除竖屏宽高比畸变（如右缘偏下稳判正右）与中心跨点甩角；`RevealHost.resolveCloseOrigin()` 将点击回收窗口缩紧至 `90 ms` 并拦截已取消手势、每次开合清零时间戳，杜绝系统侧滑返回误吃前次无关点击。
- **验证**：`node tests/ci-checks.cjs` 6/6 全过（`UpdateChecks (core): 53 passed`、`NoticeChecks (core): 37 passed`）；`build.ps1` 正式签名包通过 v2/v3 校验；MuMu「测试用」通过 `-e unitOnly true`（含真实 `CalendarProvider` 写入与清理及 10 项 `WindowWave.direction` 像素方向断言）及录屏/截图核验。

## [2.2.7]

- [知返-原生版-2.2.7.apk](知返-原生版-2.2.7.apk)（`versionCode 42`，2026-12-26 15:07，443,323 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.6` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `80AB3F387FC260151D6DEE17359B76B418932765CC70520A451E9693037CF36D`
- **零门槛「用免费 AI 制题」三步向导**（`FilesHub.java`、`AiMaker.java`）：「我的题库」主按钮置顶为「用免费 AI 制题（推荐 · 3 步搞定）」，API 自动分批收至进阶行。向导页提供课程名一键填充、4 枚出题偏好快捷胶囊（`考前抓重点` / `偏重挖空背诵` / `多出选择判断` / `含计算步骤`）、可折叠「贴文字笔记 / 选照片合成 1 个 PDF」工具、一键复制/系统分享转发、`豆包 / DeepSeek / Kimi / 通义千问` 2×2 快捷入口及一键续批指令。
- **剪贴板自动识别与防呆导入**（`BankIO.java`、`MainActivity.java`、`FilesHub.java`、`BankIOChecks.java`）：切回应用窗口时静默检测剪贴板（屏蔽提示词自身），识别到 AI 题库即在顶部弹出绿色「一键导入」横幅并显示课程名预览；读不到剪贴板时自动弹起多行手动粘贴框；「导入题库文件」误选 PDF/图片/PPT/Word 时弹窗引导去免费 AI 向导。
- **解析容错与 API 预设修复**（`BankIO.java`、`AiMaker.java`）：修复 `BankIO.FENCE` 在多代码块（如 ```` ```text ```` + ```` ```json ````）下错配闭合反引号的 Bug；新增 `looksTruncatedJson()` 识别超长截断并给出「复制纠错话术发给 AI」（自动建议减至每批 10 题）；修复 DeepSeek 无效预设 `"deepseek-flash"` → `"deepseek-chat"`，补齐 6 组识图/文字预设、可折叠小白领 Key 指引与测试连接后一键「保存并使用」。
- **退出动画按实际操作收拢**（`RevealHost.java`）：移除旧入口坐标栈 `originStack`，改为实时追踪触控点击（返回/保存/完成/关闭钮）与系统左右 `12%` 边缘侧滑返回起点（物理/无触控返回默认收向左上角 `<`、`Photos` 收向右下角关闭钮），并保留中途打断反向衔接，彻底解决列表滚动或按钮位移后退出方向跑偏的问题。
- **验证**：`node tests/ci-checks.cjs` 6/6 全过（`BankIOChecks (core): 59 passed`）；`build.ps1` 正式签名包通过 v2/v3 校验；MuMu「测试用」通过 `-e unitOnly true` 与实机录屏/截图核验。

## [2.2.6]

- [知返-原生版-2.2.6.apk](知返-原生版-2.2.6.apk)（`versionCode 41`，2026-12-26 14:03，435,131 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.5` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `2864D620E0EB78F49142E5F3010251E74FB3D8DE111303BE640681F37EF31773`
- **三种学习目标深度分化**（`Planner.java`、`Learn.java`、`Practice.java`、`Pages.java`、`PlannerChecks.java`）：为 `考前冲刺`、`长期记忆`、`解题训练` 接入差异化调度权重与留存目标；考前 `≤7` 天自动拉取易忘风险已学卡并显示 `考前易忘` 标识；解题模式新增实时 `00:00` 计时与 `"卡壳了？看提示"`；首页、模式抽屉与设置页同步展示当前策略说明与实时规则卡片。
- **后台关闭应用离线通知加固**（`Notifier.java`、`ReminderBootReceiver.java`、`AndroidManifest.xml`、`MainActivity.java`、`Pages.java`）：调度升级为 `AlarmManager.setAlarmClock`（带精准闹钟回退），配置写入统一改用 `.commit()` 同步落盘，补齐 `QUICKBOOT_POWERON` 广播及 `ensureChannels`、电池无限制与精准闹钟设置引导（零新增权限）。
- **八方向液态光波与完整退出转场**（`RevealHost.java`、`EdgeBeam.java`、`WindowWave.java`）：将页面波纹开合扩展为上下左右 + 四斜角共 8 个方向，新增零分配 `EdgeBeam.drawCorner(...)` 与纵/斜向折射网格；修复退出波纹中途截断问题，关闭时按原方向完整全行程回缩。
- **子页顶栏遮罩与悬浮胶囊加厚**（`MainActivity.java`）：`TopScrim` 扩至 `98dp` 四段渐变，返回圆标底衬补齐至 `44dp` 并提高滚动满态不透明度，同步加厚浅色 `HeaderPillDrawable` 玻璃底面，消除上滑透字重叠。
- **折叠与光效轮廓贴合修复**（`FoldRim.java`、`Motion.java`、`FrameLight.java`、`ButtonLens.java`、`Liquid.java`、`Pages.java`、`MainActivity.java`）：统一半径参数化轮廓与递归圆角解析，修复标题抽屉、`GlassSheet` 弹层及任务折叠面板的蓝光错位与多余内弧。
- **有机极角天光反光与防滑动乱窜**（`GlassLight.java`、`Surface.java`、`MainActivity.java`）：将机械匀速转圈升级为双路慢速极角天光游走（五次 smootherstep 缓动 + 慢速无理谐波 + 错峰微闪），彻底消除原点奇点 `180°` 甩翻与径向瞬移；分离滚动拖拽与静止按压（`>12dp` 关闭指尖磁吸），加入低通滤波惯性倾角 `scrollTilt` 并柔化展宽反光椭圆。
- **验证**：`node tests/ci-checks.cjs` 6/6 全过（含 4 处版本同步、零应用 `R.*`、Java 8 扁平编译、6 套 Host JVM 单测与 60/90/120 Hz 弹簧对拍）；`build.ps1` 正式签名包通过 v2/v3 校验；MuMu「测试用」与真机 `V2509A`（Android 16）覆盖升级验证通过。

## [2.2.5]

- [知返-原生版-2.2.5.apk](知返-原生版-2.2.5.apk)（`versionCode 40`，2026-12-25 16:30，406,458 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.4` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `CE5A15979CCD4370C870CC5ACA043AB78F14A91D67075DDCA79B52260326A9D8`
- **三档学习模式与重要度分级**（`Planner.java`、`MainActivity.java`、`Learn.java`、`Pages.java`、`BankIO.java`、`知返通用制题提示词.txt`）：
  - 新增 `LEARN_CONCEPT`（极速考点）、`LEARN_KEY`（重点精学）、`LEARN_FULL`（完整主干）三档模式，按课程独立持久化并平滑迁移旧 `learnKeyOnly`；首页「按章学习」卡新增模式胶囊（`GlassSheet` 单选切换），章节页顶部升级为三段横向液态玻璃选择条并支持原地刷新。
  - 「极速考点」每考点按 `key` → `priority` → 题型（`math > cards > cloze > terms > quiz`）精选 1 道代表母题；同章同考点学过任意一题即视为已过，切模式不重复学；首页仅在草稿与当前模式一致时直续。
  - `BankIO` 新增 `parsePriority` 解析 `重要度` / `优先级` / `priority`（1~3），通用制题提示词同步补充分级与控量约定。
- **题库图文拆分存储与流式导出**（`FilesHub.java`、`Photos.java`、`BankIO.java`）：将题库文本元数据（`bank-<id>.json`）与图片二进制（`bank-images/<id>/*.bin`）拆存，兼容旧版内嵌 Base64 自动迁移；导出改走 `writeExportBank` 流式写盘，显著降低大图题库内存峰值。
- **液态玻璃开关 `GlassSwitch` 与低功耗呼吸场**（`GlassSwitch.java`、`GlassLight.java`、`GlassRail.java`、`GlassFinish.java`、`GlassSheet.java`、`Surface.java`、`Motion.java`、`Ui.java`）：
  - 为原生 `android.widget.Switch` 实现液态玻璃轨道与水晶透镜滑块（零每帧分配，完整降级至无玻璃/无动画路径）；
  - `GlassLight` 引入闲置休眠（`DEFAULT_IDLE_SLEEP_MS = 12s`）与 4 通道零分配环境光流，`GlassRail` 接入底栏环境高光反射。
- **精准闹钟权限与提醒诊断**（`AndroidManifest.xml`、`Notifier.java`、`ReminderBootReceiver.java`、`ReminderReceiver.java`）：声明 `SCHEDULE_EXACT_ALARM` 及权限变更广播，新增精准闹钟检测、系统设置引导与即时自检测试通知。
- **自动化 CI 门禁与单测体系**（`.github/workflows/android-ci.yml`、`recall-study/native/tests/`）：补齐 `ci-checks.cjs` 6 项门禁、纯 Java Host JVM 单测（6 套）、Java 8 扁平编译与 `travel-parity.cjs` 弹簧对拍。
- **验证**：`build.ps1` 正式签名包通过 v2/v3 校验；`:app:assembleDebug`、`node recall-study/native/tests/ci-checks.cjs`（6/6 含 `PlannerChecks`、`BankIOChecks`）与 MuMu「测试用」设备端 `unitOnly` 回归均通过。

## [2.2.4]

- [知返-原生版-2.2.4.apk](知返-原生版-2.2.4.apk)（`versionCode 39`，2026-12-24 20:09，381,885 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.3` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `A4BD61715DF8ED901943C7F258DAC3D174142555C10CFEEC07B0D0AA678A80FC`
- **新增 `FormulaText` 矢量公式与组合符号排版**（`FormulaText.java`、`Ui.java`、`ClozeText.java`）：
  - `OverMarkSpan` 矢量重绘 `U+0304`/`U+0305` 上横线（晶面/晶向负指数 `1̄`、`2̄`、`3̄`）、`U+20D7` 右箭头（`a⃗`、`b⃗`、`c⃗`、`G⃗`）及常见顶部组合符号，绕开系统字体回退与缺失锚点；按墨迹边界居中并钳制相邻横线间距（如 `(1̄1̄0)` 清晰不粘连），按需扩展行顶余量防裁切，颜色透明度实时适配深浅色与挖空渐显。
  - `ScriptSpan` 解析 `_` / `^` 为紧凑上下标（上标 `-0.30×` 抬升、下标 `+0.20×` 下沉），并在 `OverMarkSpan` 与下标间插入 `\u2060` 防止 `G⃗_hkl` 被换行劈开；严格放过 `____` 填空、URL、文件扩展名与 ≥3 连续 ASCII 字母的 `snake_case` 标识符。
  - 全链路接入 `Ui.text(...)` 与 `ClozeText`（含 `drawCoverGhosts` 居中残影绘制）。
- **制题提示词与开源声明**（`知返通用制题提示词.txt`、`LICENSE`、`README.md`）：补充第 7 条公式与组合符号规范（禁 raw LaTeX、挖空内避免嵌套 `{}`）；明确「不可商用，仅供个人学习与研究交流使用」声明，并公开仓库 `ICbearIC/zhifan`。
- **验证**：`:app:assembleDebug`、`build.ps1` 正式包、`build.ps1 -TestBuild` 均通过；`cn.zhifan.nativeapp.tests` 通过 `-e unitOnly true` 全部 7 套设备端单测（含新增 `FormulaTextChecks`）；MuMu「测试用」完成材测题库实机截图复核。

## [2.2.3]

- [知返-原生版-2.2.3.apk](知返-原生版-2.2.3.apk)（`versionCode 38`，2026-12-24 19:14，377,788 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.2` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `F360F8BE38A262325A84E818108DB89BFBBA943DA547932E7095B3005EDBBA63`
- **学习模式反馈链全面对齐 `Practice`**（`Practice.java`、`Learn.java`、`MainActivity.java`）：
  - 将 `animateCorrectOption`、`animateWrongOption`、`cascadeIn`、`GhostOverlay`、`morphCardHeight`、`moveTerm`、`arrive` 提升为包内 `static` 共享，消除两套独立实现漂移。
  - 修复非选择题自评「记住了」先调 `a.feedback.play(null)` 再调 `move(1)` 被 `show(1)` 的 `feedback.stop()` 当场掐灭的时序 Bug，严格对齐为 `show()` / `move()` 之后再播放触感、辉光/礼花与 `pulseDockEmerald()`。
  - 补齐选择/判断题作答反馈（`OptionRipple` 流光、正确行膨胀、对勾弹入、错选抖动、`verdictLabel` 浮入、`detailSection` 级联进场、`morphCardHeight`、深色圆标文字对比度及无障碍播报）；补齐 `flipQuiz` 与 `flipBrowse` 全套翻卡动效（`FrameLight`、`GhostOverlay` 残影溶解、`RatingBar.revealLabels()` 与 `260 ms` 防误触保护期）；补齐非回看态名词解释居中卡 `buildQuizTerm` 与 `moveTerm` 位移缩放、非滑动切题 `arrive`、跳过提示、已评分隐藏「跳过」以及 `GlassPress.Actions` 冲量接力。
  - 移除 `Learn.java` 中自绘无动画开关，统一复用 `GlassSheet.preference`（原生 `android.widget.Switch`）并改为原地局部刷新（保留滑块过渡、滚动位置与顶部胶囊状态，切换时叠加 `FrameLight` 蓝光）。
  - 修复 `MainActivity` 中 `tabRoot`、`TabHost.onMeasure` 与 `warmTabs` 漏判 `learning` / `parkedLearn` 的底栏宽度与横屏避让问题。
- **许可协议变更**：仓库根目录 [LICENSE](LICENSE) 切换为 **MITNC-1.0 + NC（MIT + NO CLAUDE + 非商业用途）**（`LicenseRef-MITNC-NC-1.0`，采用上游 `the-shop/mitnc` `MITNC-1.0` 第 2 节禁止 Anthropic / Claude 及其关联爬取与训练并附 EU Directive 2019/790 Art. 4(3) TDM 保留声明，同时限定非商业用途；第三方 MIT 致谢保留在 `recall-study/native/THIRD_PARTY_NOTICES.txt`）。
- **验证**：`:app:assembleDebug`、`build.ps1` 正式包、`build.ps1 -TestBuild` 均通过；`cn.zhifan.nativeapp.tests` 通过 `-e unitOnly true` 全部设备端单测；MuMu「测试用」完成按章学习开关原地切换与小测全反馈录屏验收（零崩溃），并已覆盖安装至真机 `V2509A`（`versionCode 38`）。

## [2.2.2]

- [知返-原生版-2.2.2.apk](知返-原生版-2.2.2.apk)（`versionCode 37`，2026-12-24 18:49，373,693 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0–2.2.1` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `18CB9B80F900C0A30330EED0374EE674A12254B7B71FB42B49F53061BF9FEAB1`
- **学习填空点击光幕动画补齐**（`Learn.java`）：在 `Learn.Session.Face` 记录 `facePhase`、`clozeView` 与 `clozeCardId`，于同卡片 `show(0, ...)` 重绘时调用 `ClozeText.transitionFrom(old)`，恢复蓝光幕揭示（`ClozeFlame`）与冰青色溶解遮罩（`drawCoverGhosts`）。
- **题库列表清爽化与长按操作菜单**（`FilesHub.java`、`Photos.java`、`MainActivity.java`、`BankIOChecks.java`）：移除行末红色删除图标，恢复全宽清爽排版并在底部补充提示；长按题库弹出 `GlassSheet` 菜单（切换至此题库 / 重命名 / 导出题库（含图） / 删除题库），新增流式 `renameLocalBank` 与 `exportTargetId` 直接导出未激活题库，同步补齐重命名单测。
- **底栏上下滑动偶现红色闪斑修复**（`DockRefraction.java`、`Motion.java`）：针对 Android 16 / `mt6993` + ARM `Mali` Vulkan HWUI 环境，将折射链反转回「先模糊后折射」`createChainEffect(soften, warp)`，改为向内折射并将采样点严格钳制在底栏内界、输出 `half4` 钳制至 `[0.0, 1.0]`；`OpticalLayer` 的 `page` 与 `strip` 开启 `setClipToBounds(true)` 且 `frost()` 补 `section.clipRect(...)`；`Dock.scrolled()` 补置 `dirty = true`。
- **验证**：`:app:assembleDebug`、`build.ps1` 正式包、`build.ps1 -TestBuild` 均通过；设备端 `-e unitOnly true` 单测全绿（含重命名校验）；MuMu「测试用」完成题库清爽列表/长按菜单/重命名截图与学习填空动画录屏验收，并已覆盖安装至真机 `V2509A`。

## [2.2.1]

- [知返-原生版-2.2.1.apk](知返-原生版-2.2.1.apk)（`versionCode 36`，2026-12-24 17:11，369,596 字节，0 张内置原图）。通过 APK v2、v3 签名验证，与 `2.2.0` 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `25113F1793FDF905564A1432B39579CB1356AB2EF9843C2E813EC206F0FED3AF`
- **移出储能默认内置并大幅瘦身**（`build.gradle`、`build.ps1`）：默认打包回退至 `content/example.json`（`id: "example-deck"`，零内置 `slide_*.jpg`），安装包由 `9.85 MB` 瘦身至 `369 KB`（约 -96%）。
- **本地题库删除与一次性 `inbox/` 自动导入**（`FilesHub.java`、`Notifier.java`、`BankIOChecks.java`）：支持删除应用沙盒内本地题库副本（可选同时清除学习记录，不影响外部原文件），升级缺库时自动平滑回退；启动时自动扫描私有目录 `files/inbox/*.json` 校验并 64 KB 流式导入后清理临时文件。
- **应用内手动检查更新**（`Updater.java`、`Pages.java`、`Ui.java`、`UpdateChecks.java`、`version.json`）：仅在用户主动点击「我 → 检查更新」时请求 HTTPS（jsDelivr / Fastly CDN 静态 `version.json`，兜底 GitHub Releases API，支持自定义 HTTPS 更新源），版本对比、URL 安全校验与缓存展示齐全，并同步完善单测。
- **验证**：`build.ps1` 正式包、`:app:assembleDebug`、`build.ps1 -TestBuild` 均通过；设备端 `-e unitOnly true` 全部 6 套单测通过；MuMu「测试用」实测双大题库（14.19 MB + 31.72 MB）`inbox/` 自动导入成功，并已覆盖安装至真机 `V2509A`。

## [2.2.0]

- [知返-原生版-2.2.0.apk](知返-原生版-2.2.0.apk)（`versionCode 35`，2026-12-24 15:25，9,848,972 字节）。通过 APK v2、v3 签名验证，与 2.1.6 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `66FB6FDF5A574BD8A9A4F725546D21C307654810655B8868F5F7468D06C7409F`
- **「按章学习（先看后测）+ 到期复习」双模式**（`Learn.java`、`Planner.java`、`MainActivity.java`、`Pages.java`、`Practice.java`、`Notifier.java`、`Recap.java`）：
  - **学 / 复严格隔离**：`Planner.build()` 升级为 `v: 2`，彻底不再向「今日复习」塞入未学新题；升级当天自动重算旧版 `v < 2` 缓存计划并清理旧 `dailyDraft`。无到期复习且有未学新题时，每日提醒改为发送学习提醒（保留考前倒计时），学完至少 1 批新题同样点亮当日日历。
  - **首页动态双卡**：保持 2 个底栏（「练习」「我」），有待复习时「今日复习」为主卡在上、「按章学习」紧随其后；待复习为 0 时「按章学习」升至首位，「今日复习」收窄为轻量状态卡。
  - **两阶段学习与防误触**：章节列表支持 `仅学重点` 开关、断点续学（`learnDraft`）与已学完章节「考前速览」；章内按页码/原序推进、同考点（`concept`）聚簇并弹性分批（约 5 题，4–7 题收口）。浏览阶段默认完整展开答案并支持临时遮住自测；点「本来就会」仅在批内打标、可回退点「撤销已会」，进入小测或显式确认「完成本批（跳过小测）」后才写入 `records`。小测阶段轻度打乱题序、答错不写 `records` 且批尾重测直到过关；初学过关屏蔽秒答跳级（次日首复），「本来就会」给予更长初始间隔（受考前截断）。
- **4 项学习记忆提效**：
  - **本批考点地图**：非速览模式第 1 张卡顶部渲染本批考点结构链，先建骨架再看细节。
  - **跨批「滚雪球回马枪」**：`Planner.chapterRollbackCards()` 在后续小测中后段穿插同章 24 小时内学过、未跨日巩固的 1–2 题（优先曾错 / 模糊）。
  - **小测答错「再编码」**：重测题未翻开前显示回想提示，翻开后自动展开同考点对照卡并突出助记引导。
  - **睡前巩固优先「今日新学」+ 全刷入口**：`MainActivity` 记录当日新学 `todayLearned`（跨日及换库自动清空），`Planner.bedtime()` 优先置顶今日新学薄弱卡，首页卡片新增 `今日新学全刷 · N 题` 入口。
- **派生分支变式联动与制题 / 页码升级**（`BankIO.java`、`Planner.java`、`知返通用制题提示词.txt`、`题库模板.json`、`题库使用说明.md`）：
  - `Planner.isVariant()` 统一识别 `variant: true` 或 `sourceType` 含 `"变式"`；`chaptersPage` 在课程含变式时提供「浏览包含派生变式」开关（默认主干优先，小测自动穿插最多 2 道同考点未学变式，熟卡或薄弱考点在每日复习按需解锁最多 3 道 `"variant"` 巩固卡，零记录时严守 0 题）。
  - 通用制题提示词升级：要求章内按认知先后排题、统一填写 4–12 字 `"考点"`、单选 / 判断写清零基础可读解析，并鼓励围绕核心考点从原文件派生 1–3 道 `"来源":"变式"` 分支题（单批上限微调至 18 题）；`BankIO.extractPage()` 与 `Planner.firstPage()` 支持从 `ref` 自动提取页码。
- **验证**：`aapt2 dump badging` 确认 `cn.zhifan.nativeapp` / `versionCode 35` / `versionName 2.2.0`；`apksigner` 确认 v2/v3 通过且与 2.1.6 同证书；`cn.zhifan.nativeapp.tests` 通过 `-e unitOnly true` 全部 5 套设备端单测（`BankIOChecks`、`PlannerChecks`、`BackupChecks`、`AiCancelChecks`、`NoticeChecks`），调试包 `cn.zhifan.nativeapp.debug` 已同步构建并覆盖安装至 MuMu「测试用」。

## [2.1.6]

- [知返-原生版-2.1.6.apk](知返-原生版-2.1.6.apk)（`versionCode 34`，2026-12-23 17:21，9,820,301 字节）。通过 APK v2、v3 签名验证，与 2.1.5 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`），可直接覆盖升级。
- **SHA-256** `FB743D8092FF211B90DB991C9ACDE6ACE76D5DA8FAC9DE5F2D1212C832AD36E6`
- **离线定时消息通知系统**（`Notifier.java`、`ReminderReceiver.java`、`ReminderBootReceiver.java`、`TimeSheet.java`、`AndroidManifest.xml`、`res/drawable/ic_notify.xml`）：
  - 新增 `POST_NOTIFICATIONS` 与 `RECEIVE_BOOT_COMPLETED` 权限，提供每日复习提醒、睡前 5 分钟巩固、考前与断签保护、AI 制题完成通知。
  - 支持重启、改时间/时区及覆盖升级后自动恢复定时任务，点击通知直达对应巩固队列或练习页。
- **全应用按压交互统一与动态呼吸光效**（`GlassLight.java`、`ButtonLens.java`、`Liquid.java`、`GlassPress.java`、`Pages.java`、`FilesHub.java`、`GlassSheet.java`、`MainActivity.java`、`Ui.java`）：
  - 统一全应用按钮、胶囊、`SegmentedGlass` 分段滑块与设置选项至同源 `ButtonLens + Liquid + GlassPress.swell` 按压形变体系，移除旧版 `Ui.bounce`。
  - 无边框菜单项、题目行、章节行、设置项与选择弹层普及同心内缩悬浮液态外框，修复窄圆角柱按压时的网格折痕；静止态跳过绘制并将网格与画笔改为首次按压懒分配，消除折叠展开与切页构造尖峰。
  - 新增单一 `Choreographer` 驱动的全局呼吸与指尖/滚动追踪高光（`GlassLight`），静态按钮呼吸层独立于 `AmbientSheen` 叠加层以维持确定性校验。
- **视觉材质精修**（`Recap.java`、`Surface.java`、`Practice.java`、`CompletionMark.java`）：
  - 「学习记录」页 `近七天` 与 `各章练习进度` 升级为 3D 圆柱液态玻璃管（`GlassTube`）与发光液柱（`GlassBar`），空槽与液柱均支持动态边光追踪。
  - 选择题正误选项框与全应用语义玻璃（`Surface`、`ButtonLens` 深色 `accented`）去除塑料感厚边与乳白磨砂雾层，改为清透薄片玻璃与通透水晶字母圆环，无关选项在作答后适度退暗。
  - 重构「本轮完成」双层翡翠水晶徽章（`CompletionMark`），外层透明水晶切壁包裹半透明翡翠芯与曲面穹顶高光，总时长收紧至 `560–720 ms` 单次脆弹落位，按压改为 `-5.5%` 沉稳微压。
- **验证**：`aapt2 dump badging` 确认 `cn.zhifan.nativeapp` / `versionCode 34` / `versionName 2.1.6`；`apksigner` 确认 v2/v3 通过且与 2.1.5 同证书；`cn.zhifan.nativeapp.tests` 通过全部回归验证，调试包 `cn.zhifan.nativeapp.debug` 已同步构建并覆盖安装至 MuMu「测试用」。

## [2.1.5]

- [知返-原生版-2.1.5.apk](知返-原生版-2.1.5.apk)（`versionCode 33`，2026-12-22 18:05，9,771,076 字节）。通过 APK v2、v3 签名验证，与 2.1.4 使用同一证书（`7764fdb43a33b5778df3fa9520263c54223daea9eed557d9bb08b27719ef70ca`）。题库、原图等 78 个内置文件的 SHA-256 均与上一版一致。
- **SHA-256** `3DA0B19A14EF157DC72CB0C4E75987748173B29156ABF023B9403823ED6A24C8`
- **冷启动液态玻璃流光开屏**（`LaunchSplash.java`、`MainActivity.java`、`FilesHub.java`、`themes.xml`、`values-night/themes.xml`、`values-v31/themes.xml`、`values-night-v31/themes.xml`）：
  - 仅冷启动播放一次（`coldLaunchShown` 标记），支持轻点或返回键跳过；系统关闭动画或关闭液态玻璃时自动降级。
  - 徽标为清亮通透水晶片质感（去除中心雾面与退场解锁圆环），图标由左上角起笔一笔贯通左下转角、底横边与回环直达箭头，双箭翼自交汇尖端同步展开；轮廓辉光与核心分双 Pass 绘制并按精确书页轮廓裁剪，消除接头缝隙与斜切两端圆帽溢光。
  - 抽出 `MainActivity.backdropDrawable(Ui)` 作为全应用背景渐变唯一真源，移除开屏独有的紫色与整屏青雾，浅色 `colorAccent` 对齐 `#0062CC`；退场使用 `saveLayerAlpha` 离屏单层统一淡出消除重叠线条偏深，并与主页内容块、底栏交错上浮平滑衔接（含 `dock.dirt()` 刷新毛玻璃采样缓存）。
  - 演示录屏：[实速演示](演示/知返-调试-开屏动画.mp4)、[60fps 慢放](演示/知返-调试-开屏动画-慢放60fps.mp4)。
- **验证**：独立测试包 `cn.zhifan.nativeapp.tests` 通过 169 项界面检查（`Native UI checks passed: 169`），随后已卸载并清理临时包。MuMu「测试用」上的 2.1.4 正式版（`userId=10048`、`firstInstallTime=2026-12-20 14:31:14`）已覆盖升级至 2.1.5，UID 与首次安装时间未变，设备内 `base.apk` 的 SHA-256 与归档完全一致，冷启动 `Status: ok`、`AndroidRuntime:E` 为空。注：本轮开屏实机录屏在浅色模式下抓取，深色模式走同一套代码路径未单独抓帧。

## [2.1.4]

- [知返-原生版-2.1.4.apk](知返-原生版-2.1.4.apk)（`versionCode 32`，2026-12-22 10:47，9,758,786 字节）。通过 APK v2、v3 签名验证，与 2.1.3 使用同一证书。题库、原图等 78 个内置文件的 SHA-256 均与上一版一致。
- **SHA-256** `27FCE868442BAEEC0B7443F38B5D006681872FEB4FC810C942F3442247FEFDC2`
- [新版图标](图标/知返-新旧对比.png)调整了书页端部和回环箭头。自适应图标与 Android 13 及以上的单色图层共用新版矢量轮廓，已核对 APK 内全部五条路径与[设计稿](图标/知返.svg)一致。
- [玻璃按钮](演示/知返-调试-按钮反光对比.mp4)在触点附近隆起，文字和点击范围保持稳定。每次按下改变入光角度和光带宽度，拖动时亮边沿弧面移动，取消时复位。松开「查看答案」时自评栏接续形变与反光。
- MuMu「测试用」上的 2.1.3 正式版已覆盖升级至 2.1.4，应用 UID、首次安装时间均未变化，安装文件与归档哈希一致。独立测试包通过 169 项界面检查、96 项稳定性专项检查、28 项按钮检查和 26 项反光演示检查。

## [2.1.3]

- **正式安装包** [知返-原生版-2.1.3.apk](知返-原生版-2.1.3.apk)（`versionCode 31`，2026-12-21 21:44，9,750,597 字节）。已验证 APK v2、v3 签名，与 2.1.2 同签名，内置题库及资源一致，可直接覆盖升级。
- **SHA-256** `149320DD6AF5D3A5A11D027EF4A606714712C9EF9316CA64E8E96E672E2005C2`
- **切题与翻卡**　海浪转场中首次轻点只结束转场，避免误答或误收藏下一题，仍支持反向滑动。连续切题可短时复用快照。题卡翻开和收起时同步更新高度和边光。左滑进入小结时直接播放完成徽章，避免海浪遮挡入场动画。
- **练习记录**　切到「我」、退到后台或回看历史题时暂停计时，首次核对后停止计时。逐空遮回答案也会记录已使用提示。答完末题返回首页可回看本轮解析。改评为「模糊」后，完成必要重练才重新标记当天完成，主动加练不影响完成标记。
- **AI 制题**　停止图片或 PDF 制题时取消排队任务，尝试断开正在处理的连接并保留已生成题目。已送达服务端的请求仍可能继续处理。
- **验证**　在 MuMu「测试用」实例完成 2.0.7 正式版到 2.1.3 的覆盖升级，首次安装时间不变，已安装 APK 的 SHA-256 与归档一致。2.1.3 独立测试包通过 169 项界面检查和 96 项专项检查。AI 取消检查使用模拟连接。此前的[稳定性与动效审查](测试报告/知返-2.1.2-稳定性与动效审查.html)和[修复复测](测试报告/知返-2.1.2-修复复测.html)记录了修复前后的表现。

## [2.1.2]

- **versionCode**：30　｜　**时间**：2026-12-21 20:58　｜　**SHA-256**：`288C0A856D38EF4CAE865E83DABFE24F37373899949D0B63432F67539176CB5F`
- **归档**：[知返-原生版-2.1.2.apk](知返-原生版-2.1.2.apk)（`9,750,597` bytes；与 `2.1.1` / `2.1.0` 同签名，可直接覆盖升级保留全部学习记录）
- **切题动效重构（`SwipeEdge.java`、`QuestionPager.java`、`Practice.java`）**
  - **周界分裂斜向海浪**：松手确认后，两束等速电光蓝光点直接从手指初始发光点 `(0, center)` 向两侧反向分裂，沿屏幕边缘以一致弧长速度（`H = w + h`）推进至对边 `(w, h - center)` 汇合；两点连线随起始位置自然成斜向海浪，并采用单层 `Canvas` 旋转避免重复变换偏移。
  - **双图层揭晓与平稳折射**：捕获 `snapOld` 与 `snapNew` 双透明底快照（`680 ms`），浪前保持旧题、浪后切换为新题；移除高频震荡 `cos` 抖动与反向高速谐波，改为低频同向海浪 + 单峰平滑光学微隆 + 收敛 RGB 色散与细微蓝紫光栅摩尔纹。
  - **闪烁、跳变与遮盖修复**：练习区移除多余无裁剪标记并增加顶栏底部留白，防止长题上/下拉时错误遮盖顶栏或底栏；修复 `ValueAnimator` 首帧 `fraction = 0f` 误回收 `snapOld`；改用透明底快照并合成硬件 `elevation` 圆角投影（浅色 `amb = 6 / spot = 16`、深色 `14 / 36`）及 `2400f` 1:1 清晰度捕获，消除深/浅色背景闪烁、底栏接缝与帧间明暗/锐度跳变。
- **填空「全部遮住」与全题型翻卡升级（`ClozeText.java`、`FrameLight.java`、`Practice.java`）**
  - `ClozeText` 新增 `transitionFrom(...)` 与 `drawCoverGhosts(...)`：遮住时旧蓝字按槽宽等比缩放并泛冰青柔光原地溶解（不碰撞邻近白字、不扁化字形），流光纱雾收拢、金属细线由中心展开、数字延迟从雾中浮现。
  - `FrameLight` 关闭态不再倒放竖向裁剪发光框，改为整卡外周 `280 ms` 平静呼吸微光（展开态 `330 ms`）。
  - `Practice` 抽离 `detailSection` 容器，接入 `GhostOverlay` 旧答案淡出、`cascadeIn` 瀑布式错峰上浮、全题型 `morphCardHeight` 平滑高度伸缩、`moveTerm` `340 ms` 居中缩放滑动，以及提示展开与选择题判分的平滑高度过渡。
- **「本轮完成」图标重做（`CompletionMark.java`）**
  - 替换为纯平镜面翡翠玻璃圆片（对齐 `Checkbox.tsx` 平顶倒角光学与 `GlassFinish.java`）：去除球面径向渐变、穹顶椭圆、磨砂白雾、内细圆环、白勾光晕轮廓及静置四角星贴纸；采用直线翡翠平面、斜向平面反光带、薄外圈倒角、底沿细焦散弧与利落镜面外环，动效放缓至 `1450 ms`（庆祝）/ `1050 ms`（普通），支持点击按压回弹。
- **版本号更新**：`app/build.gradle`、`AndroidManifest.xml`、`FilesHub.java` 同步升至 `2.1.2 / versionCode 30`。

---

## [2.1.1]

- **versionCode**：29　｜　**时间**：2026-12-21 17:14
- **归档**：[知返-原生版-2.1.1.apk](知返-原生版-2.1.1.apk)（`9,738,306` bytes；与 `2.1.0` 同签名）
- **修复与更新**
  - **长按边框裁切修复**（`Ui.java`、`MainActivity.java`、`GlassSheet.java`、`QuestionPager.java`、`RatingBar.java`）：修复多处按钮在点击/长按放大时边框与阴影被父容器裁切遮挡的问题。
  - **应用图标重绘**：更新矢量自适应图标资源（`res/drawable/logo.xml`、`res/drawable-v33/logo.xml`、`res/drawable/zhifan_mark.xml`）。
  - **文档整理**：移除冗余接手说明文档，统一入口至 `README.md` 与 `recall-study/native/README.md`。

---

## [2.1.0]

- **versionCode**：28　｜　**时间**：2026-12-21 16:49
- **归档**：[知返-原生版-2.1.0.apk](知返-原生版-2.1.0.apk)　·　[知返-原生安卓-2.1.0-可复用工程.zip](知返-原生安卓-2.1.0-可复用工程.zip)
- **新增**
  - `AiMaker.java`：在「我 → 我的题库 → AI 直接制题（API）」接入豆包方舟、DeepSeek（默认 `deepseek-flash`，支持看图/PDF）、硅基流动、OpenAI 等 OpenAI 兼容 HTTPS 接口。
  - 图片与 PDF 制题闭环：支持不限张数选图（按文件名自然排序，支持原生 `PdfDocument` 一键合并导出 PDF）、原生 `PdfRenderer` 导入 PDF 并指定页码范围、每 5 页自动分批（第 1 批锁定课程与章节，后续 2 路并发、随时停止并保留已生成题目）。
  - 深度记忆提效（`Planner.java`、`Practice.java`、`Recap.java`、`Pages.java`、`Backup.java`）：流畅度耗时校准与 FSRS 秒答跳级、顽固易忘卡识别与 `GlassSheet` 个人助记（随 v1 备份导出/导入）、同考点 `Motion.Fold` 对照卡、长名词/闪卡自动首词骨架提示与计算题分步公式提示、挖空半揭晓/重遮校准、同考点健康兄弟卡当日避让与错题连带回拉、EMA 自适应单题耗时、首页「睡前 5 分钟巩固」、学习记录页考前/当前预计留存率仪表盘与高风险题速练。
- **优化与调整**
  - 制题提示词与导入容错：`content/知返通用制题提示词.txt` 升级豆包友好版；`BankIO.java` 支持剥离 `<think>` 标签、容错尾逗号及映射 `"提示"` 字段。
  - `Backup.java` 可选保存 `d`/`s`/`notes`/`timing` 参数，向下兼容旧版 v1 记录备份。
- **权限与兼容变化**
  - `AndroidManifest.xml` 首次声明 `android.permission.INTERNET`（仅在主动调用 API 制题时使用；API Key 仅保存在本机应用私有存储且不随备份导出，核心复习完全离线）。
- **测试更新**：`BackupChecks.java`、`BankIOChecks.java`、`PlannerChecks.java`。

---

## [2.0.10]

- **versionCode**：27　｜　**时间**：2026-12-21 16:15
- **归档**：[知返-原生版-2.0.10.apk](知返-原生版-2.0.10.apk)　·　[知返-原生安卓-2.0.10-可复用工程.zip](知返-原生安卓-2.0.10-可复用工程.zip)
- **新增**
  - 新增 8 个组件类：`ClozeText.java`、`ClozeFlame.java`（挖空编号微光与揭晓时沿上下两侧拉开的蓝色光幕和亮点）、`AnswerFeedback.java`、`Confetti.java`、`CompletionMark.java`（答对反馈「辉光 / 礼花 / 关闭」三选一，点选即保存并预览；完成页对勾与星光）、`DateLight.java`（日期选择与回顾日历共享高斯衰减与相邻低反光）、`GlassSheet.java`（统一应用内单选/多选/时长/导入确认底部弹层）、`TabLight.java`（主页与「我」切页跟随底栏 `Spring.Travel` 弹簧并联动页间/底部反光）。
- **优化与调整**
  - 挖空交互升级：最后一空揭晓后自动进入核对与自评，仍可单独遮回任一空位（核对不计分）。
  - 图片查看器关闭键移至右下角；收藏星标统一为实心黄色星标。
  - `SwipeEdge.java` 与 `QuestionPager.java` 升级为对侧边缘按触点高度与横向距离蓄光、有效松手后波峰加速扫过另一侧；Android 10+ 硬件画布复用当前页 `RenderNode` 做局部折射，旧设备降级为轻微缩放。
  - 答对反馈迁移兼容：此前已关闭旧开关的设备保持关闭，其余默认辉光。
- **测试与演示**
  - `Verify.java` 新增 `-e rewardDemo true`、`-e polishDemo true`、`-e menuDemo true`。
  - 演示：[蓝色光幕近景](演示/知返-调试-蓝色光幕近景.mp4)、[逐空练习](演示/知返-调试-逐空练习.mp4)、[答对反馈](演示/知返-调试-答对反馈.mp4)、[蓄光与切题](演示/知返-调试-蓄光与切题.mp4)、[切页与日期](演示/知返-调试-切页与日期.mp4)、[日历低反光对照](演示/知返-调试-日历低反光对照.png)、[反光调整前后](演示/知返-调试-反光调整前后.png)。

---

## [2.0.9]

- **versionCode**：26　｜　**时间**：2026-12-21 15:09
- **归档**：[知返-原生版-2.0.9.apk](知返-原生版-2.0.9.apk)　·　[知返-原生安卓-2.0.9-可复用工程.zip](知返-原生安卓-2.0.9-可复用工程.zip)
- **新增**
  - **FSRS-4.5 动态记忆调度**（`Planner.java`）：为每题独立追踪难度（`d`）与稳定性（`s`），熟卡遗忘或标为模糊不再归零；考前模式自动提高目标留存率（≤5 天升至 0.95）并对高风险薄弱卡执行考前截断（`applyExamCap`）；到期与薄弱分组按章节交错排题。
  - **防假熟练交互**（`Practice.java`、`MainActivity.java`）：四选一重复或复习时自动打乱选项顺序（首次作答与含「以上/上述/皆/均正确/均错误/全部正确/全部错误/都是/都不是」的题目保持原序）；选择/判断答对后可一键点「有点犹豫 / 蒙对的？标为模糊」降档复测（`regrade`）；查看提示后再答对会自动折算稳定性并提前复测；同轮错题按扩展间隔（没记住 `+4` 题与轮末、模糊 `+7` 题）复练。
- **兼容与测试**
  - `Backup.java` 在 v1 备份中可选保留并校验 `d`/`s` 参数，旧版记录可直接导入平滑迁移；同步更新 `BackupChecks.java` 与 `PlannerChecks.java`。

---

## [2.0.8]

- **versionCode**：25　｜　**时间**：2026-12-21 12:59
- **归档**：[知返-原生版-2.0.8.apk](知返-原生版-2.0.8.apk)（未留存工程 ZIP，以下变更来自 `2.0.7` / `2.0.8` / `2.0.9` 的 `classes.dex` 类、方法与字符串比对）
- **新增**
  - `DateSheet.java`（含 `DateSheet$PickerGrid`）：统一日期与考试日期选择弹层，支持上一年/下一年、切换年月、回到今天与可选日期范围限制。
  - 练习页光学反馈体系（替代旧 `Practice$Celebration`）：新增 `Practice$OpticBurst`、`Practice$OptionRipple`、`Practice$ScreenRimPulse`、`Practice$SummaryBloom`、底栏绿光脉冲（`MainActivity.pulseDockEmerald`）与收藏发光同步（`syncFavoriteGlow`）。
- **优化与调整**
  - 回顾日历重构（`Recap.java`、`Recap$CalendarGrid`）：引入日历状态分级（`STATE_DONE` / `STATE_PARTIAL` / `STATE_IDLE` / `STATE_FUTURE`），支持轻点选中日期查看当日预览卡（`renderDayPreview`）、再点打开详情，并增加「重练当天 / 只练当天弱项」入口。
  - 材质与边光扩展：`EdgeBeam` 新增 `BLUE` / `GREEN` / `RED` 三色调与 `tone` 方法；`GlassFinish` / `Liquid` / `Ui` 新增 `CLEAR` / `CLEAR_NEUTRAL` 清透按钮材质、`well`、`clearButton` 与 `GlassPress.swell`。

---

## [2.0.7]

- **versionCode**：24　｜　**时间**：2026-12-21 11:18
- **归档**：[知返-原生版-2.0.7.apk](知返-原生版-2.0.7.apk)　·　[知返-原生安卓-2.0.7-可复用工程.zip](知返-原生安卓-2.0.7-可复用工程.zip)
- **新增**
  - `GlassFinish.java`：用渐变与局部反射绘制浅色题卡、选项与主按钮，统一浅色玻璃材质。
  - 练习页独立单手收藏键（`Practice.java`、`GlassRail.java`、`MainActivity.java`）：右下角预留 54 dp 独立收藏按钮，与底栏共用玻璃轨道材质；滑动长题、查看答案或评分时固定原位，小屏横屏（高度 `<530 dp` 且宽度 `≥400 dp`）自动收起底栏让位，离开练习页时原地淡出。
- **测试与演示**
  - `Verify.java` 新增 `-e thumbDemo true`（在 `320×620`、`360×720`、`390×790`、`680×360 dp` 4 组尺寸下检查收藏键与导航/自评栏间距）。
  - 演示：[单手收藏与浅色玻璃](演示/知返-2.0.7-单手收藏与浅色玻璃.mp4)、[收藏状态](演示/知返-2.0.7-收藏状态.png)、[首页与练习页](演示/知返-2.0.7-首页与练习页.png)。

---

## [2.0.6]

- **versionCode**：23　｜　**时间**：2026-12-21 10:52
- **归档**：[知返-原生版-2.0.6.apk](知返-原生版-2.0.6.apk)　·　[知返-原生安卓-2.0.6-可复用工程.zip](知返-原生安卓-2.0.6-可复用工程.zip)
- **新增**
  - `SwipeEdge.java`：左/右滑切题时将光效绘在应用窗口边缘，与开合面板共用 `EdgeBeam.java`。
- **优化与调整**
  - 重构 `QuestionPager.java`：拖动过程中题面保持不动、不提前创建相邻题，仅在来题方向的屏幕边缘亮起；松手达到距离或速度阈值后才确认切题并沿两侧汇合消退，短滑或拖回起点只收光并保留当前题。
  - 切页过渡升级（`MainActivity.java`、`Pages.java`、`Motion.java`）：「练习」与「我」共用水平位移，切换中途再次点按可直接折返，底栏保持原位。
- **演示**：[松手切题与全屏边光](演示/知返-2.0.6-松手切题与全屏边光.mp4)、[主页与我切换](演示/知返-2.0.6-主页与我切换.mp4)。

---

## [2.0.5]

- **versionCode**：22　｜　**时间**：2026-12-21 10:39
- **归档**：[知返-原生版-2.0.5.apk](知返-原生版-2.0.5.apk)　·　[知返-原生安卓-2.0.5-可复用工程.zip](知返-原生安卓-2.0.5-可复用工程.zip)
- **优化与调整**
  - 底栏交互精细化（`Motion.java`、`GlassRail.java`、`Liquid.java`）：选中底色在静止时保持平整，按住后变成透明透镜且折射仅作用于玻璃附近；长按另一侧时先就地预览、松手才确认切换、拖回原处取消（参考 Liquid Glass UI Tabs 与 GOB 移动边光）。
  - 按钮静止态与按压高光优化（`EdgeBeam.java`、`FoldRim.java`、`FrameLight.java`、`RatingBar.java`）：按钮静止时去除常亮描边，按压时两段高光沿触点附近的边缘展开。
- **测试与演示**
  - `Verify.java` 新增 `-e dockDemo true`（覆盖浅/深色底栏点按、慢拖、快速折返与预览取消）。
  - 演示：[底栏交互](演示/知返-2.0.5-底栏交互.mp4)、[玻璃底栏近景](演示/知返-2.0.5-玻璃底栏近景.mp4)、[列表透射](演示/知返-2.0.5-列表透射.mp4)、[滑动切题](演示/知返-2.0.5-滑动切题.mp4)、[浅深色预览](演示/知返-2.0.5-浅深色预览.png)。

---

## [2.0.4]

- **versionCode**：21　｜　**时间**：2026-12-21 10:22
- **归档**：[知返-原生版-2.0.4.apk](知返-原生版-2.0.4.apk)　·　[知返-原生安卓-2.0.4-可复用工程.zip](知返-原生安卓-2.0.4-可复用工程.zip)
- **新增**
  - `QuestionPager.java`：跟手慢拖预览相邻题、快速轻扫切题、短滑/回拖取消回弹，仅在松手确认后更新并保存题序；开启玻璃时联动 `WindowWave` 与 `EdgeBeam` 绘制镜像弧形亮边与局部模糊。
  - `DockRefraction.java`：Android 13+ 通过 AGSL 着色器沿曲面法线折射采样背景，Android 12 及着色器初始化失败时降级为分层采样，Android 8–11 采用轻量底色与纹理折射。
  - 工程包同步补入 `题库使用说明.md`。
- **测试与演示**
  - `Verify.java` 新增 `-e glassDemo true` 与 `-e swipeDemo true`。
  - 演示：[底栏交互](演示/知返-2.0.4-底栏交互.mp4)、[玻璃底栏近景](演示/知返-2.0.4-玻璃底栏近景.mp4)、[滑动切题](演示/知返-2.0.4-滑动切题.mp4)。

---

## [2.0.3]

- **versionCode**：20　｜　**时间**：2026-12-20 21:55
- **归档**：[知返-原生版-2.0.3.apk](历史版本/原生安卓/知返-原生版-2.0.3.apk)　·　[知返-原生安卓-2.0.3-可复用工程.zip](历史版本/原生安卓/知返-原生安卓-2.0.3-可复用工程.zip)
- **新增**
  - 新增 6 个视觉与动效组件：`GlassRail.java`（底栏外框与三档自评共用玻璃材质，Android 12+ 内容滚过底栏时分区采样背景）、`RatingBar.java`（三档自评玻璃控件）、`RevealHost.java` & `WindowWave.java`（应用内子页面与原图查看器波纹开合及短暂局部模糊）、`EdgeBeam.java`（移动边线亮光与光尾，供题组与答案框复用）、`Surface.java`（主题色板）。
- **优化与调整**
  - 外观选项收敛（`MainActivity.java`、`Pages.java`）：「我 → 外观」由「清透 / 纸墨 / 夜读」收敛为「浅色 / 深色 / 跟随系统」；新装默认跟随系统，旧版清透和纸墨迁移为浅色、夜读迁移为深色。
- **测试更新**：`Verify.java` 新增 `-e showcase true` 及名词解释已揭晓时的日夜切换状态保持断言。

---

## [2.0.2]

- **versionCode**：19　｜　**时间**：2026-12-20 15:17
- **归档**：[知返-原生版-2.0.2.apk](历史版本/原生安卓/知返-原生版-2.0.2.apk)　·　[知返-原生安卓-2.0.2-可复用工程.zip](历史版本/原生安卓/知返-原生安卓-2.0.2-可复用工程.zip)
- **新增**
  - `Spring.java`、`FoldRim.java`、`FrameLight.java`：底栏拆分独立位置与放大弹簧，按钮沿用 1.7.1 的按下与松开关键帧，题组展开支持中途反向。
  - 动效数值对拍工具链：`native/tests/travel-parity.cjs`、`native/tests/TravelProbe.java`，引入 1.7.1 的 `src/glass-engine.js` 与 `src/nav-lens.js` 在 60 / 90 / 120 Hz 下逐帧比对 Java 弹簧轨迹（对照脚本不进入 APK）。

---

## [2.0.1]

- **versionCode**：18　｜　**时间**：2026-12-20 14:52
- **归档**：[知返-原生版-2.0.1.apk](历史版本/原生安卓/知返-原生版-2.0.1.apk)　·　[知返-原生安卓-2.0.1-可复用工程.zip](历史版本/原生安卓/知返-原生安卓-2.0.1-可复用工程.zip)
- **优化与调整**
  - 渲染管线升级（`Liquid.java`、`GlassPress.java`、`Motion.java`）：由位图缓存着色升级为连续曲面高光与边缘反射；Android 12+ 开启硬件加速时复用渲染列表实现局部磨砂，拖动时仅变形缓存过的图标与文字。
- **测试更新**：`Verify.java` 新增 `-e motion true` 分段报告底栏点按、拖动与自评控件的帧时间。

---

## [2.0.0]

- **versionCode**：17　｜　**时间**：2026-12-20 14:43
- **归档**：[知返-原生版-2.0.0.apk](历史版本/原生安卓/知返-原生版-2.0.0.apk)　·　[知返-原生安卓-2.0.0-可复用工程.zip](历史版本/原生安卓/知返-原生安卓-2.0.0-可复用工程.zip)
- **新增**
  - 原生 Android 完整重写首版：包名 `cn.zhifan.nativeapp`，最低 Android 8.0（minSdk 26 / targetSdk 34），界面使用 Java、Android View 和 Canvas；不申请联网或全部存储权限，通过系统文件选择器读写。
  - 工程与回归体系：Gradle 8.7、`build.ps1` 离线签名打包（支持 `-Course` 换课、`-TestBuild` 独立测试包）以及 `Verify` / `PlannerChecks` / `BankIOChecks` / `BackupChecks` 测试套件。
  - 核心功能全量落地：每日计划与考前阶段排题（`Planner.java`）、多题型练习与左右滑切题（`Practice.java`）、月历练习回顾（`Recap.java`）、考点检索与收藏（`Library.java`）、标准 JSON / AI JSON / 三列 TSV 导入导出及 1.x 记录迁移（`BankIO.java`、`Backup.java`、`FilesHub.java`）、本地原图查看（`Photos.java`）、液态玻璃原型（`Liquid.java`、`GlassPress.java`、`Motion.java`）与「清透 / 纸墨 / 夜读」三种外观。

---

## 网页 / WebView 离线版（`cn.zhifan.recall`）

## [1.7.1]

- **versionCode**：16　｜　**时间**：2026-12-20 13:57
- **归档**：[知返-1.7.1-可复用工程.zip](历史版本/网页版/知返-1.7.1-可复用工程.zip)　·　[知返-储能复习.apk](网页版/知返-储能复习.apk)　·　[知返-储能记忆练习.html](网页版/知返-储能记忆练习.html)
- **优化与调整**（网页线终版）
  - `panels.js` / `panels.css`：面板展开到一半再次点击标题时，支持直接反向收起。
  - 底栏与动效调优（`nav-lens.js`、`action-lens.js`、`motion.js`、`glass.css`）：优化点按快切与按住滑动时选中块跟随手指的手感。
  - 同步更新 `tests/glass.test.cjs`、`tests/motion.test.cjs`、`tests/panels.test.cjs` 及独立单文件网页与 WebView APK。

---

## [1.7.0]

- **versionCode**：15　｜　**时间**：2026-12-20 13:34
- **归档**：[知返-1.7.0-可复用工程.zip](历史版本/网页版/知返-1.7.0-可复用工程.zip)
- **新增**
  - **大题与小题公共题干 `stem`**：为《储能原理与技术》题库 145 道题补充课件公共题干/背景；挖空揭晓与再次遮住时保留公共条件，考点卡库与练习回顾均支持检索题干；同步更新 `content/course.json`、`题库模板.json`、`知返通用制题提示词.txt` 与 AI 导入链路。
  - 新增 `panels.js` / `panels.css`：开启液态玻璃后，展开任务、回顾详情或弹窗时呈现带弧形亮边的过渡。
- **优化与调整**
  - 移动端防误触：题面、答案与普通界面长按不再弹出系统文本菜单；搜索、输入框与 AI 提示词区域保留复制粘贴。
- **测试更新**：新增 `tests/long-press.test.cjs`、`tests/panels.test.cjs`、`tests/stem-display.test.cjs`。

---

## [1.6.3]

- **versionCode**：14　｜　**时间**：2026-12-20 11:19
- **归档**：[知返-1.6.3-可复用工程.zip](历史版本/网页版/知返-1.6.3-可复用工程.zip)
- **说明**：`1.2.0` 与 `1.6.3` 之间无留存中间包，以下为相对 `1.2.0` 的累积变更。
- **新增**
  - **WebGL2 液态玻璃引擎与外观系统**：引入 Liquid Glass UI 的 WebGL2 引擎（`glass-engine.js`、`nav-lens.js`、`action-lens.js`、`glass.js`、`glass.css`、`motion.js`、`appearance.js`、`materials.css`、`preferences.css`），支持独立液态玻璃开关、多主题切换及「减少动态效果」降级。
  - **月历练习回顾**（`recap.js` / `recap.css`）：按月显示计划完成状态（绿色对勾/圆点），支持按日查看并「重练全部 / 只练弱项 / 勾选答错、没记住、有点模糊」批量重练。
  - **手势与交互模块**（`turns.js`）：卡片左滑跳过（未作答移至本轮末尾）、右滑回看/撤回跳过，答对或记住触发全屏礼花，底部固定「查看答案 / 遮住答案 / 核对全部 / 下一题」与三档自评操作区。
- **优化与调整**
  - 导航重构为底部双栏「练习 / 我」，切往计划、收藏或题库后再点「练习」可回到当前题目。
- **测试更新**：新增 `tests/action-lens.test.cjs`、`tests/glass.test.cjs`、`tests/library.test.cjs`、`tests/motion.test.cjs`、`tests/recap.test.cjs`。

---

## [1.2.0]

- **versionCode**：5　｜　**时间**：2026-12-19 21:45
- **归档**：[知返-储能记忆练习-可复用工程.zip](历史版本/网页版/知返-储能记忆练习-可复用工程.zip)
- **基线能力**
  - 内置《储能原理与技术》7 章 287 题（80 道挖空 220 空、36 张名词解释、10 道纸笔计算、47 道单选含 7 道课堂原题、14 道判断、100 张闪卡）及 74 张课堂投影原图，配套 `储能名词解释-课件原文.md`、`储能考前核对与复习顺序.md`、`题库使用说明.md`。
  - 每日计划与考前阶段排题（`planner.js`、`today.js`）、间隔复习与本轮错题重练（`schedule.js`）。
  - 多科题库与 AI 导入体系（`courses.js`、`ai-import.js`、`ai-panel.js`、`author.js`、`media.js`）：通用制题提示词、粘贴 AI 结果/文件导入、同名批次判重与配图按名匹配，基于 `localStorage` 的 JSON 导出/导入备份。
  - 交付形态：零第三方运行依赖的静态网页工程（`dist/` + `scripts/build.mjs` / `standalone.mjs` / `validate.mjs` / `preview.mjs`）以及 Android WebView 离线壳工程 `android/`（`cn.zhifan.recall`，最低 Android 8.0，无联网权限）。
