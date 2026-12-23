# 参与贡献（Contributing）

感谢关注 **知返（Zhifan）**！欢迎通过 Issue 反馈问题、提出建议，或提交 Pull Request 改进代码与文档。

## 环境与首次构建

- **JDK 17**（配置 `JAVA_HOME`）
- **Android SDK Platform 34** 与 **Build Tools 34.0.0**（配置 `ANDROID_HOME`）
- 保持仓库内 `recall-study/content/` 与 `recall-study/native/` 的并列目录关系。

公开仓库不包含个人课程 `course.json`；首次克隆后，Gradle 与 `build.ps1` 会自动回退到通用示例题库 `recall-study/content/example.json`，可直接构建运行：

```bash
cd recall-study/native
./gradlew :app:assembleDebug
```

Windows PowerShell 也可使用离线打包脚本（默认生成独立调试签名到 `.local-signing/`）：

```powershell
cd recall-study\native
.\build.ps1 -Output .\ZhifanExample.apk
```

## 工程约定

1. **严格使用 Java 8 语法**：`compileOptions` 锁定 `1.8`，请勿引入高版本 JDK 语法或第三方 UI 框架依赖。
2. **禁止在 Java 中引用应用 `R.*`**：`build.ps1` 通过 `aapt2 link` 打包且不生成应用 `R.java`，代码内仅允许引用 `android.R.*`。
3. **外观与无障碍降级一致**：所有界面与动效改动需同时兼顾 **浅色 / 深色**、**关闭液态玻璃**、**系统关闭动画** 三种降级路径。
4. **保持最小变更与隐私洁净**：
   - **切勿**提交个人 `course.json`、课程原图（`photos/`）、签名私钥（`.p12` / `.keystore` / `store.pass`）或任何 API Key。
   - 不要提交大型构建产物（`.apk` / `.zip`）或临时测试报告。

## 运行设备端回归测试

独立测试包 `cn.zhifan.nativeapp.tests` 与正式版/调试版数据完全隔离：

```powershell
cd recall-study\native
.\build.ps1 -TestBuild -Output .\test.apk
adb -s <设备序列号> install -r .\test.apk
adb -s <设备序列号> shell am instrument -w cn.zhifan.nativeapp.tests/cn.zhifan.nativeapp.Verify
```

常用专项参数：`-e buttons true`、`-e audit true`、`-e lensDemo true`、`-e rewardDemo true`、`-e lightDemo true`、`-e motion true -e glass true`。测试完成后卸载 `cn.zhifan.nativeapp.tests` 即可。

## 提交 PR 前自检

- [ ] 仅改动与本次需求直接相关的文件，无 `TODO` 或调试残留
- [ ] 已使用 `example.json` 或测试题库成功编译 `:app:assembleDebug`
- [ ] 如涉及 UI / 动效，已在浅色、深色以及关闭液态玻璃模式下确认无裁切、无文字重叠
- [ ] 未包含个人题库、私钥、API Key 或 `.apk` 产物
