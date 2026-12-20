# Luma Music 立体封面切歌开发分工与 Gemini 接口说明

[主计划](https://chatgpt.com/space/page_901f021e816c8191ae5363d96624b56a)记录了交互决策和验收标准。**后端与模拟控制器已实现，Gemini 从阶段 2B 开始接入。**

源码位置以 `app/src/main/java/music/luma/` 为基准。前端文件拆分和动画参数是建议值，停稳后保留 1.5 秒是已确认的交互要求。

## 一次横滑如何完成切歌

用户在播放页封面上左右拖动，立体轮播随手势展开。中央封面正对用户，下方显示歌名和歌手。横屏通常展示 5 张，竖屏通常展示 3 张。随机模式沿用播放器的实际顺序。

| 时刻 | Gemini 显示什么 | Codex 让播放器做什么 |
| --- | --- | --- |
| 从 A 开始横滑 | 从现有封面展开，手指不用抬起 | 提供当前项和真实队列顺序 |
| 滑过 B、C | 封面和标题依次变化 | 保持 A 的播放或暂停状态 |
| 松手后仍有惯性 | 继续滑到 D 并吸附居中 | 等待最终目标，不播放 B、C |
| D 停稳 | 提交 D 一次，开始 1.5 秒计时 | 校验通过后直接切到 D，原来暂停也自动播放 |
| 停稳后 1.5 秒 | 将 D 平滑收回原主题封面位置 | 不重复切歌 |

若在 1.5 秒内再次拖动，立刻取消收起。下一次停稳后重新计时。在一次手势内滑回出发位置时，后端保留原进度和暂停状态。

## 开发顺序与交接

| 阶段 | 负责人和文件 | 完成标志 |
| --- | --- | --- |
| 1 · 约定接口 | Codex 新增 `coverflow/CoverFlowContract.kt` 和 `coverflow/FakeCoverFlowController.kt` | 用现有 `demos` 提供顺序、随机、暂停、重复歌曲和失效队列样例，Gemini 可独立预览 |
| 2A · 播放接入 | Codex 新增 `coverflow/Media3CoverFlowController.kt`，在 `MusicService.kt` 绑定和释放 | 用真实播放器验证直接跳转、保留随机顺序、忽略过期请求 |
| 2B · 界面接入 | Gemini 新增 `playerui/CoverFlowOverlay.kt`，在 `PlayerUi.kt` 接手势，必要时在 `MainActivity.kt` 保留旋转前的播放页状态 | 用阶段 1 的样例跑通横滑、惯性、停稳和收起，可与 2A 并行 |
| 3 · 联调 | Gemini 切换至真实接口，Codex 核对播放器事件和异常恢复 | 同一条滑动轨迹在样例和真机上选中同一项，实际切歌次数符合预期 |
| 4 · 回归 | Codex 负责播放测试，Gemini 负责界面测试和横竖屏录屏 | 逐项记录下方用例结果，附失败复现步骤和设备信息 |

建议由 Codex 维护唯一一份 Kotlin 接口。Gemini 通过参数接收控制器，避免直接操作 ExoPlayer。保留现有列表点歌、通知栏、上一首和下一首按钮的行为。此处的后端指 Android 应用内的播放层。

## Gemini 接入示例

唯一的接口定义在 [CoverFlowContract.kt](../app/src/main/java/music/luma/coverflow/CoverFlowContract.kt)。播放器由服务负责绑定。界面从 `music.luma.Playback.coverFlow` 取稳定实例，导入 `music.luma.coverflow` 下的类型，观察 `controller.state.collectAsState()`。不用创建或释放 ExoPlayer。

```kotlin
// 正式入口
val controller: CoverFlowController = Playback.coverFlow

// 独立预览时改用这个对象。在 Compose 中用 remember 保持实例。
val preview = FakeCoverFlowController(
    songs = demos,
    order = listOf(0, 3, 1, 2, 4),
    playing = false
)

// 仅示意一次从 A 滑到 D 的手势。真实界面在手势回调中执行。
val drag = preview.state.value
val centered = drag.itemAt(1)        // D，原队列位置 3
val target = drag.selectionAt(1)!!   // 示例已知有这一页，真实界面请检查空值
val result = preview.select(target)  // ACCEPTED
```

**索引统一从 0 开始。** `items` 是实际播放顺序，`currentPage` 是轮播页号。每项的 `queueIndex` 和快照的 `currentIndex` 都是原队列位置。以上示例中显示顺序是 A、D、B、C、E，停在第 2 张 D 时，页号为 1，原位置为 3。封面用 `item.song` 配合现有的 `Art`。播放标记依据 `snapshot.isPlaying` 和原位置判断，预览页居中不代表正在播放。

**边界页。** `canBrowse == false` 时保留原播放页。普通页号为 `0 until items.size`。可在两侧各加一个可选页，用 `itemAt(-1)` 和 `itemAt(items.size)` 判断是否存在。若左侧加了一页，Pager 页码减 1 才是逻辑页号。以逻辑页号或包含页号的组合值作为卡片键，避免重复曲目与边界页共用同一个键。

**提交。** 在主线程调用 `drag.selectionAt(logicalPage)?.let(controller::select)`，这里的 `drag` 是该控制器在起手时的快照。调用前结束本次手势的提交资格，避免同步回调重复触发。接受切歌后按最新 `currentPage` 重新定位，自动居中不提交。若目标为空就回弹。

**预览异常。** `FakeCoverFlowController` 只模拟状态。用 `preview.replaceQueue(demos.reversed())` 模拟外部换队列，提交先前保存的目标应返回 `STALE`。用 `preview.replaceQueue(listOf(demos[0], demos[1], demos[0]))` 验证重复歌曲。用 `preview.replaceQueue(emptyList())` 验证禁用横滑。

**一次手势只提交一次。** 前端在拖动开始时保存版本和条目，停稳后从该快照取目标。只在用户主动滑动后提交。首次显示、自动对齐、屏幕旋转、取消手势和动画重组不提交。播放回调可以更新界面，不能再次调用 `select`。

**版本用于防止切错歌。** 队列内容、有效播放顺序、播放模式、当前队列位置或播放器实例变更时刷新版本。进度、封面下载和缓冲状态变化不改变版本。生成快照和提交都在播放器所属线程完成。

| 返回结果 | 后端处理 | 界面响应 |
| --- | --- | --- |
| `ACCEPTED` | 已发出跳转及播放请求 | 保留目标封面，播放标记以播放器真实状态为准 |
| `UNCHANGED` | 目标为同一队列项，保留原状态 | 正常计时收起 |
| `STALE` | 版本过期、位置或 ID 不匹配，不跳转 | 丢弃旧预览，按新快照对齐 |
| `UNAVAILABLE` | 播放器未连接或队列不可用 | 恢复普通播放页，保留已有错误提示 |

## 已接入的播放逻辑

1. **读取真实队列。** 复用 `Playback.player` 和 `Playback.queue`。从 Media3 的 `Timeline.getFirstWindowIndex(shuffle)` 起步，按 `getNextWindowIndex(index, REPEAT_MODE_OFF, shuffle)` 遍历一轮，限制为队列长度。关闭遍历循环只影响快照构建，保留播放器真实模式。队列未同步时暂不开放选择。

2. **定位并校验。** `onMediaItemTransition` 优先用 `currentMediaItemIndex` 和媒体 ID 获取本次选中的队列项。仅在位置无法匹配时回退到 ID 查找。

3. **直接跳到目标。** 参考 `Sheets.kt` 中的队列点歌逻辑，调用一次 `seekToDefaultPosition(queueIndex)`，在空闲状态按需 `prepare()`，再调用 `play()`。避免逐首跳转或用 `Playback.play(songs, s)` 重建队列。预览期间不更改当前歌曲、歌词、历史或主题取色。

4. **处理边界。** 列表循环时衔接首尾，单曲循环时允许手动选其他曲目。参照 `PlayerUi.kt` 中的 `Transport`，若没有下一项，则用原队列第 0 项作为末端候选。没有上一项时向前拖动回弹。若候选就是当前项，不重播。空队列或仅有一项时建议关闭横滑选歌。

5. **处理外部变化。** 耳机切歌、自动换曲、清空队列或修改播放模式时，让旧手势失效。播放请求被接受后，网络缓冲或失败仍交给现有播放器处理。沿用 `Playback.failure` 的错误提示，避免由轮播重复发起切歌。服务销毁时释放监听器并清空旧快照。

## Gemini 前端任务

1. **保留原手势。** 在 `PlayerUi.kt` 的 `artwork` 模块记录封面实际位置。按系统触摸阈值判定方向，横向位移占优才接管。保留轻点看歌词、纵向切页和小屏滚动。横滑一旦成立，持续接收同一根手指的位移与速度，避免切换组件后丢失第一次拖动。

2. **展开与浏览。** 让轮播覆盖播放页可用区域，收起前保留原封面的布局位置。用 Compose 的 `HorizontalPager` 或等价组件处理惯性与吸附。向左滑看下一首，向右滑看上一首。中央标题跟随最近的卡片，播放标记跟随真实播放项。原页面淡出时避免触发被遮挡的按钮。

3. **判断停稳。** 用真实用户拖动作为起点。松手后等待惯性和吸附完成，再读取 `settledPage`，结合 `isScrollInProgress` 判断。用手势序号防止重复提交。再次按下时中断收起计时，等待这一轮手势结束。加载音频不阻塞收起。

4. **适配主题和尺寸。** 使用 `MainActivity.kt` 中现有的 `Art` 加载封面，缺图或失败时沿用应用占位图。只加载可见项和少量相邻项。收起时按实际测量位置还原 S、M、L 尺寸、模块排序和黑胶等主题样式。保持主题编辑器预览独立。

5. **处理中断。** 播放页退出、旋转或界面销毁时取消预览和计时。旋转后恢复播放页，按已确认曲目重新定位。若预览期间队列发生外部变化，丢弃原目标。自身提交产生的播放回调只更新当前项，不打断正常收起。

### 动画调试起点

视频约 0.30–0.50 秒可见轮播淡入。以下数值供 Gemini 真机试调。已确认的 1.5 秒停留时间独立计算，视频没有展示收起过程。

| 部分 | 建议初值 | 观察重点 |
| --- | --- | --- |
| 展开 | 约 200 毫秒，控制区淡出、邻卡淡入 | 第一段拖动立即有反馈，避免短暂空白 |
| 中心卡片 | 缩放 1.0，绕 Y 轴旋转 0° | 正面完整，标题和歌手在下方 |
| 左右相邻卡片 | 缩放约 0.84，向两侧对称旋转约 36° | 向后倾斜，靠近中心的卡片在上层 |
| 横屏外侧卡片 | 缩放约 0.72，旋转约 48° | 保留封面辨识度，短队列不强行补满 |
| 跟手与吸附 | 根据离中心的连续距离插值，松手后按速度滑行 | 支持一次翻多首，过中心时避免跳变 |
| 收起 | 停稳 1.5 秒后，用约 240 毫秒还原 | 新封面落到原位置，无闪回、双影或重复切歌 |

## 测试和交付

测试文件位于 `app/src/test/java/music/luma/`。后端测试见 [CoverFlowControllerTest.kt](../app/src/test/java/music/luma/coverflow/CoverFlowControllerTest.kt)。建议 Gemini 新增 `CoverFlowUiTest.kt`，参考已有的 `ScreenTest.kt` 和 `ThemeUiTest.kt` 使用 Robolectric。计时可用测试时钟核验，触摸手感、透视和流畅度用真机录屏复核。

| 负责人 | 操作 | 通过条件 |
| --- | --- | --- |
| Codex | 顺序播放，从 A 连续滑过 B、C 到 D | 只跳转一次，B、C 不出声、不写入播放历史 |
| Codex | A 暂停在 1 分 20 秒，分别选 B 和滑回 A | 选 B 后自动播放，滑回 A 保留暂停和进度 |
| Codex | 固定随机顺序 A、D、B、C，从 A 选 D | 命中原队列位置 3，下一首仍为 B |
| Codex | 重复歌曲、空队列、单曲、单曲循环、列表循环和随机队尾 | 命中正确队列项，无越界、意外重播或重新洗牌 |
| 双方 | 滑动中换队列、按耳机下一首或等待自动换曲 | 旧手势不覆盖播放器的新状态 |
| Gemini | 横滑、斜滑、轻点、上下滑及小屏滚动 | 一次横滑即可选歌，其他手势保持原行为 |
| Gemini | 停稳后第 1 秒再次拖动 | 旧计时失效，第二次停稳满 1.5 秒才开始收起 |
| Gemini | 横竖屏、旋转、字号放大、黑胶主题、封面尺寸和模块换序 | 中央封面完整，收起落点正确，旋转不触发切歌 |
| 双方 | 慢网、缺图、音源失败和快速连续选歌 | 标题与封面对应，错误可见，旧请求不会覆盖最后选择 |

## 后端交接记录

当前工作区基于 `codex/theme-data` 的 `bce66ef`，本次文件尚未提交。同一工作区可直接使用。若用交接包，请先对照本地改动合并 `MusicService.kt`，保留已有的界面和主题修改。

- 已通过 `:app:testDebugUnitTest` 和 `:app:assembleDebug`。共 45 项测试通过，其中本次新增 10 项，无失败或跳过。测试在 Robolectric API 35 中启动应用的 MusicService 和 Media3 ExoPlayer，另有独立模拟控制器用例。
- 顺序播放时，预览 B、C 后只提交 D，测试观察到的切换事件序列为 `[3]`。随机顺序为 `[0, 3, 1, 2, 4]` 时，选择第 2 张后播放器位置为 3，下一项仍为 1。快速选择 3 再选择 1，旧请求会被拒绝。
- 尚待 Gemini 接入界面后完成手势、主题、收起计时、横竖屏与真机音频联调。后端测试验证播放器命令和状态，未验证实际出声或网络延迟。

接入后请复跑 `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`，附横竖屏录屏、测试结果和未解决问题。
