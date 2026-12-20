# Luma Music 立体封面切歌验收

**2026-12-20 复验通过。** 两项 P1 均已关闭。按住封面回桌面不会误切或在恢复前台后补交，打断惯性滑动后能重新吸附并按时收起。Lint 警告回到 22 项基线。逐帧检查发现一处旧版已有的展开首帧重影，列为非阻断项。

- 验收对象为 `codex/theme-data`，基于 `bce66ef` 的未提交工作区。本次只更新验收文档，未改应用源码或测试。
- [Debug APK](../app/build/outputs/apk/debug/app-debug.apk) 的 SHA-256 为 `0F54350AF25FE4B88D5C677C4D9F258F24D4AE210426BCF8C7310B1D55867CAF`，与设备安装后的 `base.apk` 一致。
- 雷电 LumaAcceptance，1 号实例，`emulator-5556`，Android 14 / API 34，900 × 1950，360 dpi。仅用 `install -r` 覆盖安装，保留数据。结束时已暂停播放、恢复竖屏并关闭 1 号实例。未操作 0 号实例。

## P1-1　拖动中按 Home 误切歌　已关闭

从 After Hours 暂停和播放两种状态分别开始。在封面上从 (710, 710) 向左拖到 (285, 710)，确认预览已到 Velvet Sky。保持按下，直接按 Home，等桌面获得焦点约 2 秒后采样。全程未发 UP。桌面采样后才发 CANCEL 清理触点，调回原任务，再等 3.5 秒检查有无延迟提交。

| 初始状态 | 拖前 → 按住 → 桌面 → 回前台的 MediaSession 进度（毫秒） | 结果 |
| --- | --- | --- |
| [暂停日志](../app/build/coverflow-acceptance/recheck/paused.txt) | 18,562 → 18,562 → 18,562 → 18,562 | 始终为 PAUSED、曲目 ID 0。[拖动预览](../app/build/coverflow-acceptance/recheck/paused-down.png) 在 [回前台](../app/build/coverflow-acceptance/recheck/paused-resumed.png) 后消失。 |
| [播放日志](../app/build/coverflow-acceptance/recheck/playing.txt) | 18,564 → 18,564 → 21,623 → 24,618 | 始终为 PLAYING、曲目 ID 0、速度 1.0。[拖动预览](../app/build/coverflow-acceptance/recheck/playing-down.png) 撤销，[回前台](../app/build/coverflow-acceptance/recheck/playing-resumed.png) 后仍播放原曲。 |

播放进度为 MediaSession 最近发布的采样值。首末两次的 `updated` 相差 6,004 毫秒，进度推进 6,054 毫秒。日志末尾 `cleanup` 的暂停发生在验证完成之后。

[两处指针循环](../app/src/main/java/music/luma/playerui/CoverFlowOverlay.kt#L587)（第 587、657 行）先处理指针丢失或事件已消费，只有未按下、`changedToUp()` 且事件类型为 Release 才走正常抬手路径。轮播已处于 DRAGGING 时，覆盖层忽略额外按下。`cancelDrag()` 撤销提交资格、取消吸附与停留任务，按最新曲目归位。[NowPlaying](../app/src/main/java/music/luma/PlayerUi.kt#L229) 在 ON_PAUSE、ON_STOP 和窗口失焦时调用 `dismissImmediately()`，同步当前快照并关闭预览，不向播放器发送暂停命令。

## P1-2　打断惯性后卡在两张封面之间　已关闭

从暂停状态快速横甩，第一次松手后在惯性阶段再次按下。检查录屏、MediaSession 回调及收起后的曲目。下表编号为从 0 开始的 active item ID。

| 操作 | 实际曲目变化 | 观察 |
| --- | --- | --- |
| [轻点](../app/build/coverflow-acceptance/recheck/tap.mp4) · [日志](../app/build/coverflow-acceptance/recheck/tap.txt) | After Hours → 潮汐来信（0 → 2） | 吸附到中央，未播放中间项。 |
| [短按 185 毫秒](../app/build/coverflow-acceptance/recheck/short.mp4) · [日志](../app/build/coverflow-acceptance/recheck/short.txt) | 潮汐来信 → Velvet Sky（2 → 1） | 松手后对齐，播放标记与标题一致。 |
| [长按 940 毫秒](../app/build/coverflow-acceptance/recheck/long.mp4) · [日志](../app/build/coverflow-acceptance/recheck/long.txt) | Velvet Sky → 潮汐来信（1 → 2） | 按住期间预览停留，松手后才切换。 |
| [按住再拖](../app/build/coverflow-acceptance/recheck/redrag.mp4) · [日志](../app/build/coverflow-acceptance/recheck/redrag.txt) | 潮汐来信 → After Hours（2 → 0） | 越过 Velvet Sky，仅最终落点生效。 |

四次均只观察到一次曲目 ID 变化，未停在两张封面之间。录屏中停稳后约 1.5 秒开始收起，最终回到主题封面。[计时实现](../app/src/main/java/music/luma/playerui/CoverFlowOverlay.kt#L431) 为停稳后等待 1,500 毫秒，再执行 240 毫秒收起动画。录屏用于核对时序，未做毫秒级精度判定。

[无拖动抬手分支](../app/src/main/java/music/luma/playerui/CoverFlowOverlay.kt#L396) 在 SETTLING 中复用仍有效的手势并吸附最近封面，提交前清除资格。无资格时对齐实际曲目。续拖会更新手势序号。设备按曲目 ID 变化计数，同曲的多次元数据回调不重复计数。`select()` 调用次数另由常规测试中的记录控制器核对。

## 构建、测试与改动边界

| 检查 | 结果 |
| --- | --- |
| 后端 | 当前 `coverflow/` 尚未纳入 Git。逐项与 `Luma-CoverFlow-Backend-v1.zip` [比对 SHA-256](../app/build/coverflow-acceptance/recheck/backend.txt)，三个后端源文件、`MusicService.kt`、`CoverFlowControllerTest.kt` 均完全一致。 |
| [Gradle](../app/build/coverflow-acceptance/recheck/gradle-offline.txt) · [单测报告](../app/build/reports/tests/testDebugUnitTest/index.html) | Debug 构建成功。10 个测试类共 60 项通过，失败、错误、跳过均为 0。其中后端 10 项、CoverFlow 界面 15 项。 |
| [常规中断用例](../app/src/test/java/music/luma/CoverFlowUiTest.kt) | `cancelFromArtwork`、`cancelFromOverlay` 取消后均零提交。`tapDuringSettle`、`longPressAndRedragDuringSettle` 覆盖轻点、长按和续拖，每次仅提交一次。`backgroundPauseDismissesUncommittedPreviewAndPreservesPlayback` 覆盖后台撤销、恢复及已提交后的播放保持。五项均在本轮 XML 中，无临时测试类。 |
| [Lint](../app/build/reports/lint-results-debug.html) · [重跑日志](../app/build/coverflow-acceptance/recheck/lint-rerun.txt) | 强制重跑分析和报告后，0 错误、22 警告。`CoverFlowOverlay.kt` 为 0 项，`modifier` 已移至首个可选参数。 |
| [Node 桥接](../app/build/coverflow-acceptance/recheck/bridge.txt) | 1/1 通过，输出 `LX bridge tests passed`。 |
| [崩溃检查](../app/build/coverflow-acceptance/recheck/logcat.txt) | 设备时间 12:22:27 至 12:28:02，AndroidRuntime 错误级别和 crash 缓冲区均为 0 条。 |

常规复跑命令如下。五项用例已合入，勿再注入 `probe.gradle`。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
node --test tests/bridge.test.cjs
```

本机使用 JDK 21，界面回归使用 Robolectric API 35。首次在线解析依赖等待过久，终止后使用已有的 `--offline -I "$env:TEMP\luma-theme-check\repositories.gradle"` 仓库配置和本机缓存完成上述 Gradle 任务。单测强制重跑，另单独重跑 Lint 分析和报告，未注入额外测试源。

## 横竖屏、主题与视觉抽检

- [竖屏横滑](../app/build/coverflow-acceptance/recheck/portrait.mp4) 从 After Hours 切到 Velvet Sky。[横屏横滑](../app/build/coverflow-acceptance/recheck/landscape.mp4) 从 Velvet Sky 切到潮汐来信，横屏可见五张卡片。两次均自动播放并回到原封面位置。
- [按住预览时旋转](../app/build/coverflow-acceptance/recheck/rotdown.png) 后仍在[横屏播放页](../app/build/coverflow-acceptance/recheck/rotated.png)，预览关闭。[MediaSession 日志](../app/build/coverflow-acceptance/recheck/rotate.txt) 显示 Velvet Sky 始终暂停在 3,251 毫秒。横屏切歌后[转回竖屏](../app/build/coverflow-acceptance/recheck/restored.png) 仍在播放页。
- [渲染代码](../app/src/main/java/music/luma/playerui/CoverFlowOverlay.kt#L766) 保留连续缩放、Y 轴旋转、透视及主题封面位置插值。复查本轮 [樱花](../app/build/coverflow_portrait_sakura.png)、[黑胶](../app/build/coverflow_portrait_vinyl.png)、[横屏极光](../app/build/coverflow_landscape_aurora.png) 截图，中央封面正面完整，邻卡倾斜，标题、歌手和播放标记可见。模块换序及小屏大字号相关测试通过。

### 非阻断项　展开首帧短暂重影

暂停时在封面上水平拖动，逐帧查看轮播刚出现的画面。竖屏可见原图与偏下的同一封面短暂重叠，横屏可见封面先放大再回到插值位置。新录屏中分别出现在约 0.608 秒和 0.643 秒，下一采样帧已恢复。旧录屏同样可见，未判为本轮回退。

| 方向 | 修复前 | 本轮 |
| --- | --- | --- |
| 竖屏 | [旧帧](../app/build/coverflow-acceptance/recheck/old-f002.jpg) | [新帧](../app/build/coverflow-acceptance/recheck/portrait-f002.jpg) · [时间戳](../app/build/coverflow-acceptance/recheck/portrait-pts.txt) |
| 横屏 | [旧帧](../app/build/coverflow-acceptance/recheck/oldland-f002.jpg) | [新帧](../app/build/coverflow-acceptance/recheck/landscape-f002.jpg) · [时间戳](../app/build/coverflow-acceptance/recheck/landscape-pts.txt) |

初步定位在 [首帧坐标获取](../app/src/main/java/music/luma/playerui/CoverFlowOverlay.kt#L628) 和 [锚点卡片透明度](../app/src/main/java/music/luma/playerui/CoverFlowOverlay.kt#L814)。若舞台坐标尚未就绪，`morphActive` 为假，锚点可能直接以 `baseAlpha` 绘制，此时原封面仍可见。建议后续核对首次布局与透明度切换时序。本轮未改源码。

本次使用模拟器内置试听曲，未验证实体扬声器、蓝牙、慢网音源或持续帧率。录屏、日志和截图为本机 `app/build/` 下的验收产物，清理构建目录后链接将失效。
