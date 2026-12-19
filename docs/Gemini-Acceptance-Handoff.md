# Luma Music 0.1.4 联调交接给 Gemini

2026-12-19，工作目录 C:\Users\cqz\Luma-music，分支 codex/theme-data，HEAD b5da91d。用户要求你继续前后端联调、验收、性能优化和最终打包。

**先保留工作区。** 所有本轮代码都还没有提交。theme/、themeui/、主题测试和 docs/ 是未跟踪文件，单独 git diff 或拉远端会丢文件。不要 reset、clean 或覆盖 Gemini 的已有界面。docs/Luma-Theme-Handoff.md 仍可查接口和首批范围，其中“尚未接入”的进度已过期。首批只做樱花、极光、黑胶和两个编辑器。

## 当前可用成果

- 已构建并安装 app/build/outputs/apk/debug/app-debug.apk，包名 music.luma，0.1.4，versionCode 7。另存于 app/build/outputs/handoff/Luma-Music-0.1.4-debug.apk。SHA-256 为 295A238C75803D8AA8DBC305CEAC37A3AAD30DA956E128660B836BF9B3A0842A。通过 apksigner v2 和 zipalign -c -P 16 4。仅使用本机 debug 签名，未签正式版、未发布。只验证了同一台电脑重建的 0.1.3 能覆盖升级，未比对 GitHub 旧包证书。
- 第一轮完整回归成功，30 项 Android/JVM 测试通过，Node 音源桥接通过，lintDebug 为 0 错误、22 警告。日志在 $env:TEMP\luma-theme-check\accept2.log。报告在 app/build/reports/tests/testDebugUnitTest/index.html 和 app/build/reports/lint-results-debug.html。
- 随后仅加了 ThemeUiTest 的封面切换及 API 26、31 测试，已启动第二轮。先看下方命令中的 coverage.log 及 XML，未看到 BUILD SUCCESSFUL 前不要算新增用例通过。API 26、31、35 是 Robolectric，API 34 是雷电模拟器。
- Android 14 模拟器上从本地旧版升级，核对了收藏 1 首、歌单 LumaQA、歌词提前 200 ms 均保留。进入设置和外观页成功，手势拖动歌单到首页第一位成功，已点保存，待重启确认。实测截图在 app/build/acceptance/，渲染截图在 app/build/ui_*.png。先备份需要的截图和 APK 再 clean。

## 改动位置

源码根目录 app/src/main/java/music/luma/。MainActivity 已接 ThemeStore(app.prefs)，保留原 Room、Media3 和音源键。themeui/ThemeController.kt 和 AppearancePage.kt 已改成主题切换成功才打开编辑器，先接收提交结果并拒绝旧 revision，修复点非当前主题编辑到旧主题。固定模式仅在动态预览需要时取色，切歌清空旧像素。theme/ThemeStoreTest.kt 已加真实事务和失败重试回归。

themeui/ThemeEditor.kt 两个列表按模块 ID 保持拖动，按实际行高换位。ThemeVisuals.kt 在绘制阶段读动画时钟，复用 Path，API 33 起启用折射。Browse.kt 缓存曲库、一次分组歌单、相似歌曲按需加载。PlayerUi.kt 为大字和错误提示预留空间，区分封面 M/L，分离进度刷新，减少歌词重组，修复循环模式 Lint 错误。性能改动尚无帧率实测对比。

## 接手顺序

1. 先核对第二轮测试。若失败，查看 app/build/test-results/testDebugUnitTest/TEST-music.luma.ThemeUiTest.xml，优先处理新增封面取色和旧系统渲染。不要删掉失败用例。
2. 雷电专用实例 LumaAcceptance，索引 1，900×1950，360 dpi。只操作此实例，不碰索引 0，不卸载清数据。先检查 ldconsole list2 和 adb devices。重启应用确认歌单模块置顶，播放本地小样，切三套主题确认队列和进度连续。直接点非当前黑胶卡片编辑，确认标题、保存和返回正确，设置 L 封面，切极光再切回。
3. 混搭极光背景与黑胶封面，另存「夜间黑胶」，取消下一次编辑，重启核对副本、原主题和首页。删除当前副本检查回退。核对固定、仅播放页、全局模式，快速切歌及无封面回退。复测歌词、进度拖动、收藏、本地搜索、小屏大字及错误横幅。真机蓝牙、后台、在线真实脚本尚未验证。
4. 用 adb shell dumpsys gfxinfo music.luma reset 和 framestats 在同设备同条件比较播放、暂停和滚动。最终重新跑测试、构建、校验签名、覆盖安装并记录哈希。交付可安装 APK、截图和验收结论。未提供正式发布密钥，沿用交接书的 debug 试装交付，不要上传。结束后只关闭专用实例。

## 本机 PowerShell 复现

系统 PATH 没配置 JDK 和 Android SDK。临时工具链已有缓存，Gradle 与 wrapper 同为 9.9.3。以下在仓库根目录执行。

~~~powershell
$td="$env:TEMP\luma-theme-check"
Get-Content "$td\coverage.log" -Tail 35
Get-ChildItem app/build/test-results/testDebugUnitTest/*.xml | ForEach-Object { ([xml](Get-Content $_.FullName -Raw)).testsuite | Select-Object name,tests,failures,errors,skipped }
$env:JAVA_HOME="$td\jdk21.0.13_1"
$env:ANDROID_HOME="$td\sdk"
$env:GRADLE_USER_HOME="$td\gradle-home"
$env:PATH="$env:JAVA_HOME\bin;$env:ANDROID_HOME\build-tools\37.0.0;$env:PATH"
$gradle="$td\gradle-9.9.3\bin\gradle.bat"
node --test tests/bridge.test.cjs
& $gradle -I "$td\repositories.gradle" --offline --console=plain assembleDebug testDebugUnitTest lintDebug --continue --max-workers=2
$apk=(Resolve-Path app/build/outputs/apk/debug/app-debug.apk).Path
apksigner verify --verbose --print-certs $apk
zipalign -c -P 16 4 $apk
Get-FileHash $apk -Algorithm SHA256
$ld='E:\leidian\LDPlayer14\ldconsole.exe'
$adb='E:\leidian\LDPlayer14\adb.exe'
& $ld list2
& $adb devices -l
# 若专用实例已关，用 & $ld launch --name LumaAcceptance，等开机后确认序列号
& $adb -s emulator-5556 install -r $apk
& $adb -s emulator-5556 shell am start -W -n music.luma/.MainActivity
~~~

缺缓存时去掉 --offline。旧版本机构建在 $td\baseline-013\app\build\outputs\apk\debug\app-debug.apk。测试实例已升级，不要降级覆盖。
