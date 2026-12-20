# Luma Music

[下载 v0.1.3 APK](https://raw.githubusercontent.com/cqx-byte/Luma-music/4f24fec606661a4f46eca63bdb64a25e6d0782f0/Luma-Music-0.1.3-debug.apk) · [更新说明](https://github.com/cqx-byte/Luma-music/releases/tag/v0.1.3) · 多音源切换与粉白魔方启动动画。

| 启动 | 还原 | 音源切换 |
| --- | --- | --- |
| ![启动](screenshots/scramble.png) | ![还原](screenshots/solved.png) | ![音源](screenshots/switched.png) |

| 发现 | 播放 | 歌词 |
| --- | --- | --- |
| ![发现](screenshots/home.png) | ![播放](screenshots/player.png) | ![歌词](screenshots/lyrics.png) |

中文 Android 音乐播放器，最低 Android 8.0。打开「发现」即可播放随应用提供的五首原创器乐小样。小样中的中英语句用于演示歌词时间轴。点击悬浮圆形封面展开播放器，点大封面看歌词，返回键退出歌词，下滑收起播放器。

## 本地播放

- 从「我的 → 导入本地音乐」通过系统文件选择器多选音频。请保留原文件及读取授权。支持的格式以 Media3 和设备解码器为准。
- 歌曲右侧「更多」可收藏、加入歌单、导入带时间标签的 LRC。设置可调整歌词字号、显示翻译和时间偏移。
- 本地音频按原文件播放。播放页音质胶囊显示媒体读到的信息，码率、采样率和位深只在可用时显示。

## 在线音乐与隐私

在「我的 → 音源管理」可保存多份音源。点选已信任的音源即可切换，初始化失败时继续保留先前选择。展开右侧箭头可改名、查看音质或删除。

在「我的 → 设置 → 音源管理 → 从卡密导入」粘贴完整的 `CERU_KEY-` 卡密，点「下载导入」后检查来源，再点「启用」。应用会通过 HTTPS 把卡密提交给 source.shiqianjiang.cn 下载洛雪脚本。脚本保存在应用私有目录，可能包含卡密，请勿转发。更新时需重新导入。仅使用你有权使用的卡密。

在线歌曲优先使用手动导入的歌词，其次尝试已启用的音源脚本。脚本不支持歌词、返回空结果、报错或超过 4.5 秒时，应用只将歌曲 ID 发给对应平台的歌词接口，不发送卡密。加载失败可在歌词页重新加载。

打开应用时会向网易云请求热歌榜，搜索关键词会发送给所选平台。网易云、QQ 音乐的公开曲目接口可能变化或受地区限制。联网失败时仍可使用本地音乐。没有账号、广告、第三方统计和内置在线播放源。

在「我的 → 设置 → 音源管理」选择 JS 文件或 HTTPS 地址导入。检查作者和来源后选择「启用」，初始化成功后使用脚本声明的能力。仅使用可信且有权访问的音源。脚本和播放地址必须使用 HTTPS，脚本可将歌曲元数据发送到外部服务器。脚本在独立进程的 QuickJS 中按请求执行，进程与应用共享 UID。脚本没有文件系统和 Android 原生接口。单次执行限制为 32 MiB JS 堆、2 秒 JS 执行和 16 秒含网络等待。「另存新版」会保留旧脚本，启用新版本前需要重新确认信任。

- 支持常见 LX Mobile 脚本事件 inited、request，解析 musicUrl、lyric、pic 及 qualitys。搜索和榜单由应用提供，平台标识 wy、tx。
- 支持 lx.request、基础定时器、buffer、MD5、随机字节、AES-CBC/ECB、RSA 公钥加密和 zlib。未完整实现 Node 环境、更新推送及所有扩展 API。依赖额外运行时、明文 HTTP 或特定鉴权环境的脚本可能不兼容。
- 自动模式在非计费网络优先 FLAC，计费网络优先 320k。播放页可逐曲切换，选项参考脚本声明和平台提供的曲目档位，解析失败尝试较低档位。源返回的编码、数据真实性与可用性由提供方决定。
- tests/fixture.js 仅用于离线协议测试，返回不可播放的保留域名。应用没有内置此脚本。

## 构建与验证

从 v0.1.5 开始，正式更新使用固定签名。请参阅[覆盖更新、签名配置和升级测试](docs/Android-Upgrade.md)。上方的 v0.1.3 下载链接仍指向旧调试包。完成首次切换后，请只安装使用同一正式签名的新版 APK。

**已安装上方 GitHub 版 v0.1.3 的用户请保留原应用。** 本机生成的 v0.1.4 调试包与旧版签名不同，无法覆盖安装。卸载旧版会删除应用内的歌单、收藏、音源和设置。可用 `./gradlew assemblePreview` 构建并存的「Luma Music 试用版」(`music.luma.preview`)，输出到 `app/build/outputs/apk/preview/app-preview.apk`。试用版使用独立数据，不会自动迁移旧版内容。

若要为 GitHub 版原地升级，需要使用原签名私钥，保留包名 `music.luma`。用 `apksigner verify --print-certs` 检查签名证书 SHA-256 是否与 v0.1.3 的 `150e4dd396eb9cce16ea90187f71b44b8b268b360a8474dc58e44ccb143a896a` 一致。仅证书名称相同无法确认兼容性。

使用 JDK 21、Android SDK Platform 37.2、Build Tools 37.0.0。通过 Android Studio 打开根目录，或配置 ANDROID_HOME 后运行以下命令。

```sh
./gradlew assembleDebug testDebugUnitTest
node tests/bridge.test.cjs
```

APK 输出到 app/build/outputs/apk/debug/app-debug.apk。首次构建需联网下载 Gradle、Maven 依赖和 Robolectric 运行时。Android 13 及以上启用 Kyant0 Backdrop 的折射和模糊，Android 12 使用模糊，旧系统使用半透明描边。测试渲染图写入 app/build 目录。

Debug APK 用于开发测试。正式版应沿用原签名，并在真机验证音频焦点、锁屏、蓝牙、通知、长时间后台播放、网络切换及具体脚本兼容性。
