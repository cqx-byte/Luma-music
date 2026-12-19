# Luma Music 多主题与 DIY 编辑器交接书

第一阶段后端交接 · Kotlin 接口 v1 · Gemini 可开始接入

目标是让用户切换八套全局主题，自由混搭样式，编辑首页和播放页。首页共用一份布局，播放页和取色模式随主题保存。其他页面只换外观。复杂动效集中在播放页。

[主计划](https://chatgpt.com/space/page_e886863b9a5c8191a952ea9ca2dc9c61)记录范围与决策。当前交付包括独立主题数据层和测试。界面尚未接入，下一步由 Gemini 负责。

## 1. 双方怎样开始

1. 在包含本次后端文件的工作区开发，先检查存在 `app/src/main/java/music/luma/theme/ThemeModels.kt`。首批开放 sakura、aurora、vinyl，其余五个 ID 仅预留。

2. Gemini 先用 `FakeThemeRepository(ThemeSamples.playlistsFirst)` 做 Compose 界面。调用 `select("aurora")` 查看另一套布局。设置 `failNextWrite = true` 可验证下次保存失败。

3. 对接时由 Gemini 在应用入口把内存实现换为真实实现。先验证一条完整路径，再扩展全部特效。接口改动由 Codex 更新定义和样例后通知 Gemini。

4. Codex 负责 `theme/` 包和数据测试，Gemini 负责界面。若在独立 Git 分支开发，先确认该分支包含后端代码。避免在同一工作目录并行切分支。

## 2. 文件归属

主源码位于 `app/src/main/java/music/luma/`。以下为建议分工。

| 负责人 | 文件或目录 | 交付与边界 |
| --- | --- | --- |
| Codex | 新建 `theme/ThemeModels.kt`、`ThemeRepository.kt`（含 FakeThemeRepository，预设和样例在 ThemeModels.kt） | 唯一的字段、预设、事件和错误定义。提供可驱动预览的内存仓库 |
| Codex | 新建 `theme/ThemeStore.kt`、`PaletteResolver.kt` 及对应单元测试 | 复用 Library.kt 已声明的 Context.prefs。负责持久化、校验、迁移、颜色计算和回退 |
| Gemini | `MainActivity.kt`、`Settings.kt`、新建 `themeui/` | 入口、状态订阅、编辑草稿、主题选择、预览、错误提示、全局颜色与控件样式 |
| Gemini | `Browse.kt`、`PlayerUi.kt`、`Sheets.kt`、`CubeIntro.kt`、界面资源与 `ScreenTest.kt` | 模块布局、封面加载、手势、动画、浅深色适配和界面回归。启动页沿用魔方造型 |
| 双方约定 | `app/build.gradle`、播放服务、音源、Room 数据库 | 预计首批无需改动。若需新依赖或音频数据，先记录原因和兼容策略，再由一方修改 |

Gemini 继续用现有播放状态、曲库和搜索接口。不要另建一套主题模型、DataStore 或播放引擎。避免将主题 ID 写到音源键 `active`，也不要改动音质、歌词偏移、卡密或收藏数据。

## 3. 实际接口与示例

主题仓库只暴露 Kotlin 状态和操作，前端不读写存储键或解析持久化 JSON。模型使用稳定 ID，不用本地化显示名作键。

| 数据 | 约定 |
| --- | --- |
| ThemeState | schemaVersion、revision、activeThemeId、homeLayout、themes。初始 ThemeLoad.Loading，随后 ThemeLoad.Loaded(result)，结果为 ThemeResult.Ready(state) 或 ThemeResult.Error(reason) |
| ThemeProfile | id、name、basePresetId、colorMode、basePalette、style、playerLayout。内置预设保留不可变默认值，个人调整按 ID 保存 |
| colorMode | FIXED 固定色、PLAYER 仅播放页、GLOBAL 全局。GLOBAL 只传播配色 |
| basePalette | background、surface、text、accent，使用不透明的 32 位 ARGB Int。颜色与 Compose 类型在 UI 边界转换 |
| style | backgroundId、coverId、controlId、effectId 分别填写 sakura、aurora、vinyl 中的一个，可独立组合。effectIntensity 为 0 至 1，motionSpeed 为 0.5 至 2 倍，0 强度关闭装饰特效 |
| Layout | 有序模块列表，每项含 id、visible、size。尺寸采用 ModuleSize.S、M、L，前端按可用空间换算，不保存屏幕像素 |
| 首页 | recommendations、playlists、similar 对应推荐卡片、歌单补给站、相似歌曲。保留推荐和排行榜标签，至少显示一个内容模块 |
| 播放页 | artwork、metadata、transport 对应封面、歌曲信息、控制区。首批三块可排序，封面可缩放，播放控制始终可达，错误提示独立显示 |

**样例 A**　首页顺序为 playlists、recommendations、similar。选择 vinyl，固定色，封面 L，控制区在底部。

**样例 B**　同一首页切到 aurora，仅播放页跟随封面，封面 M，歌曲信息排在封面前。切回 vinyl 应恢复 A。建议另提供无封面、空歌单、加载中和保存失败四种预览状态。

| 仓库及取色接口 | 调用与结果 |
| --- | --- |
| observe() | 订阅状态流。读取完成前可显示默认外观，禁止将临时默认值写回 |
| select(id) | 应用已安装主题，恢复其布局和取色设置，保留首页布局与播放进度 |
| saveHome(layout, revision) | 仅更新共享首页。主题另存与重置不得覆盖此布局 |
| saveTheme(profile, revision) | 保存当前主题的个人调整。内置原始默认值保留，支持恢复 |
| saveAs(profile, name, revision) | 生成独立 ID，复制播放页外观与布局并切换到新主题。一次事务完成 |
| resetTheme(id, revision) / deleteCustom(id, revision) | 内置可还原，不能删除。删除当前自定义主题时原子回到基础预设，基础预设不可用则回到樱花玻璃 |
| PaletteResolver.resolvePalette(profile, artworkKey, pixels) | Gemini 用 Coil 提供缩小后的像素及歌曲与封面标识。Codex 返回基础色和可读前景色。前端仅应用当前请求结果，并负责平滑过渡 |

所有写操作均为挂起函数。编辑开始时记住 state.revision，保存时使用这个值。成功返回 ThemeResult.Ready，失败返回 ThemeResult.Error。INVALID 检查字段和重名，CONFLICT 保留草稿并提示重新载入，STORAGE 提示重试，CORRUPT 和 UNSUPPORTED_VERSION 保留原数据并停止写入。名称去除首尾空格后限 1 至 48 个字符，内置主题不可改名。单独保存首页与主题，取消编辑直接丢弃草稿。使用 copy 和新列表修改草稿，禁止原地修改仓库返回的集合。

### Compose 接入示例

在应用根组件创建一次并传给各页面。导入 `music.luma.prefs` 与 `music.luma.theme.*`，使用现有 Compose Runtime 和 LocalContext。保持现有音源订阅代码不变。

```kotlin
val app = LocalContext.current.applicationContext
val repo: ThemeRepository = remember(app) { ThemeStore(app.prefs) }
val updates = remember(repo) { repo.observe() }
val load by updates.collectAsState(initial = ThemeLoad.Loading)
val result = (load as? ThemeLoad.Loaded)?.result
val saved = (result as? ThemeResult.Ready)?.state
val profile = saved?.active ?: ThemePresets.defaults.active
```

Loading 时只渲染临时外观，不保存默认值。读取错误时禁用保存并展示重试入口，IO 错误后应重新订阅。保存时在协程中调用 `repo.saveTheme(draft, revisionAtEditStart)` 或 `repo.saveHome(modules, revisionAtEditStart)`。只在 Ready 后退出编辑器。

封面请求使用歌曲 ID、封面地址、当前主题和取色模式作为刷新条件。使用 `LaunchedEffect` 取消过时任务，调用 `PaletteResolver.resolvePalette(profile, artworkKey, pixels)`。返回的 global 用于全局，player 用于播放页，artworkKey 供核对。无图传 null。取色函数本身无状态，前端负责拒绝过时结果。

## 4. Gemini 的界面任务

- 在「我的 → 设置 → 外观与主题」提供主题卡片、当前标记、预览、编辑、保存副本和恢复默认。编辑器明确显示「首页 · 所有主题共用」或「播放页 · 当前主题」。

- 首页「推荐」按模块 ID 排序，卡片尺寸随 S、M、L 调整。相似歌曲作为一组移动。保留原有换一批、点击播放、进入歌单与排行榜行为。

- 播放页只在编辑模式显示拖动手柄。普通模式保留点封面看歌词、上滑歌词、下滑收起和进度拖动。小屏优先保证播放按钮和返回入口可用。

- 复用现有 Aura 的封面加载逻辑并提升到全局可订阅位置。即使播放页关闭，全局模式也要响应换歌。固定模式跳过额外取色，暂停或离开播放页时停止重型动画。

- 玻璃效果在旧设备使用半透明底色。浅色和深色都要检查文字、收藏状态、弹窗、搜索框与系统栏。已有歌词偏移和翻译设置独立保留。

## 5. Codex 的数据任务

- 复用现有 Preferences DataStore，使用独立主题键和版本字段。仅存小型配置，不写图片、逐帧动画值、播放进度或每首歌的派生颜色。更新时保留无关偏好。

- 校验重复模块、无效尺寸、缺失必需控件、未知主题和越界参数。新增模块按默认顺序补齐。遇到未知更高版本时保留原数据并提示，禁止静默覆盖。

- 取色处理无封面、灰度、极亮、极暗与异步乱序。返回背景、表面、正文及强调色，普通正文对比度以 4.5∶1 为目标。动态背景由前端提供遮罩保证可读性。

- 覆盖首次启动、旧版升级、存储失败、连续切换、编辑冲突、另存、恢复和删除。验证音源与音质设置不变，切主题不触发重新播放。

## 6. 分批交付与验收

| 批次 | Codex | Gemini | 通过条件 |
| --- | --- | --- | --- |
| 接口先行 | 类型、假仓库、首批配置与样例 | 确认字段能表达三套主题 | 同一接口可预览 A、B 和失败状态 |
| 首批联调 | 真实存储、校验、取色与恢复 | sakura 樱花玻璃、aurora 流体极光、vinyl 复古黑胶及两页编辑器 | 真机或模拟器完成下方核心流程，重启后结果一致 |
| 第二批建议 | 增加预设与能力标记，验证升级兼容 | cube 魔方空间、neon 赛博霓虹、galaxy 星河漫游 | 老配置保留。魔方手势不抢歌词操作。真实频谱需先验证音频数据来源与权限，可用装饰动效须明确标识 |
| 第三批建议 | 增加预设，回归全部配置组合 | cassette 复古磁带、glass 液态玻璃，优化低端机表现 | 八套均可应用、混搭和重启恢复。磁带进度未知时不显示虚假进度，旧系统玻璃降级可用 |

**首批核心流程**

1. 从旧版升级，核对收藏、歌单、音源及歌词设置。播放本地小样，切换三套主题，确认队列和进度连续。

2. 将歌单移到首页顶部并保存。放大黑胶封面，切到极光再切回，首页顺序不变，封面大小分别恢复。

3. 混搭黑胶封面与极光背景，另存为「夜间黑胶」。取消下一次编辑并重启，确认副本保留、原主题未被覆盖。

4. 分别验证固定、播放页、全局模式。连续切换不同封面和无封面歌曲，确认最后一首生效，列表没有复杂动画。

5. 模拟保存失败并重试。删除正在使用的副本，确认安全回退。用小屏和大字体检查遮挡，回归歌词、进度条、收藏与搜索。

**验证环境与交付物**

按当前 CI 使用 JDK 21、Android SDK 37.2 和 Build Tools 37.0.0。Windows 在仓库根目录运行以下命令。现有 CI 为手动触发。独立 JVM 已验证 7 项主题测试。整包构建结果以本次交接消息为准。

```powershell
node --test tests/bridge.test.cjs
.\gradlew.bat assembleDebug testDebugUnitTest
```

保留现有默认主题回归，新增稳定的语义标识，避免只靠固定坐标或颜色判断结果。建议在 API 26、31 和 35 设备或模拟器检查手势、玻璃降级和流畅度，注明实际覆盖范围。

每批交付后端测试结果、Gemini 页面截图或录屏、联调问题清单和可安装的 debug APK。尚未验证的设备或效果明确列出。
