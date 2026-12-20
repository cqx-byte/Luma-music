# Luma Music 覆盖更新与发布

首个固定签名版采用 `music.luma`、`0.1.5` 和版本号 8。旧调试包的签名与它不同。只有已确认放弃旧数据的用户才适合卸载重装。仍需保留旧数据的用户应继续保留原应用。试用版和升级验证版各自独立。

从固定签名版开始，使用同一把密钥签署每一版，提高 `app/build.gradle` 中的 `versionCode` 并更新 `versionName`。直接安装新版，保持原有包名和用户资料。卸载、清除应用数据、换机或外部音频被删除都超出原地更新的保障范围。

## 读取异常时的恢复行为

- 播放队列无法读取时，播放器临时显示试听曲。切换试听曲、拖动进度或退出不会覆盖原记录。从曲库或歌单重新选歌替换队列后，播放器恢复保存新队列和进度，并保留最近一次损坏的队列内容。旧版 `queue.json` 保持原样。
- 播放服务和界面读取设置遇到 I/O 错误时保留上次成功读取的值，首次等待 250 毫秒后重试。连续失败时等待时间逐次加倍，最长 16 秒。存储恢复后无需重启播放服务。
- 昵称弹窗只在尚未编辑时回填已保存的值。输入或清空后，延迟返回的设置不会覆盖草稿。取消并重新打开可查看已保存的昵称。

## 首次联调记录

- 本地签名的 0.1.5 安装包已核对包名、版本号、非调试标志和 16 KB 对齐。签名证书 SHA-256 为 `96a2fe37e2abe96c6a8521c151202ad6195a71c6d07d8446ae55f0e6350fe341`。该值是公开证书指纹，便于换机后核对签名。
- 在专用 Android 14 模拟器上，独立验证包 A 写入测试条目后，B 使用同一调试签名覆盖安装。B 在两个独立进程中均通过校验，读取到了数据库条目、歌词偏移、音源脚本文件、单曲音质、重复歌曲的队列索引和 12.345 秒播放位置。
- 本地已验证错误证书、重复版本号和调试包会被正式发布检查拒绝。真实 GitHub Actions 签名、离线密钥备份和后续正式版间的覆盖测试仍需完成。

## 一次性配置

1. 在 Windows 的 JDK 21 环境中运行 `./scripts/Initialize-LumaSigning.ps1`。首次运行会在当前用户的 `~/.android/luma-release` 创建加密密钥库，以后只检查证书。签名别名为 `luma`。此目录不随代码提交。
2. 项目持有人使用下方命令将密钥导出到离线加密介质，把新备份密码另存到密码管理器。Windows 的 `password.dpapi` 绑定当前账户和系统，单独拷贝它不能在另一台电脑上解密。切勿把密码或密钥放进聊天、代码库、日志或发布附件。先验证备份可解密且指纹匹配，再对外分发首版。
3. 仓库管理员在 GitHub 创建 `android-release` Environment，限制到受保护的正式版本标签，配置可信审批人，限制标签创建权限。安装并登录 GitHub CLI 后，从持有原密钥的 Windows 账户运行 `./scripts/Initialize-LumaSigning.ps1 -ConfigureGitHub`。该操作向 `cqx-byte/Luma-music` 的受保护环境写入两个 Secrets 和一个公开变量。若已有证书指纹不同，立即停止并核对原密钥。
4. 两个 Secrets 分别为 `LUMA_KEYSTORE_BASE64` 和 `LUMA_KEYSTORE_PASSWORD`。环境变量 `LUMA_CERT_SHA256` 应与本地 `sha256.txt` 一致。GitHub Secrets 无法作为可下载的密钥备份。

### 导出可在其他电脑上恢复的备份

在当前 Windows 账户的本地交互终端执行。将目标路径换成离线介质上尚不存在的文件，按 keytool 的提示输入新的高强度密码并妥善保存。该命令不更改原密钥库。验证最后输出的 SHA-256 指纹与 `sha256.txt` 相符。

```powershell
$dir = Join-Path $HOME '.android/luma-release'
$backup = Read-Host '离线备份文件完整路径（扩展名 .p12）'
if (Test-Path -LiteralPath $backup) { throw '请提供新的路径' }
$password = ConvertTo-SecureString (Get-Content -Raw "$dir/password.dpapi").Trim()
try {
    $env:LUMA_SOURCE_PASS = [Net.NetworkCredential]::new('', $password).Password
    keytool -importkeystore -srckeystore "$dir/luma.p12" -srcstorepass:env LUMA_SOURCE_PASS -srcalias luma -destkeystore $backup -deststoretype PKCS12
    if ($LASTEXITCODE) { throw '备份失败' }
} finally {
    Remove-Item Env:LUMA_SOURCE_PASS -ErrorAction SilentlyContinue
    $password.Dispose()
}
keytool -list -v -keystore $backup -alias luma
Get-Content "$dir/sha256.txt"
```

## 每次发版

1. 先合并经过审核的代码，再创建与版本名相符的标签，例如 `v0.1.5`。该标签触发 `.github/workflows/release.yml`。普通分支、拉取请求和调试打包流程无需正式密钥。
2. 检查 Node 测试、Android 单元测试和 Room 数据库结构。出现结构变化时，增加数据库版本号并提供迁移，校验从旧结构读取的内容。禁止用删除数据库的方式修复升级失败。
3. 签名任务在独立运行器上核对 APK 签名、包名、版本号及标签。首版允许从早期调试版本切换。此后需从 GitHub Releases 下载上一正式版的 `Luma-Music-*.apk` 做比较。版本号未增加、证书不一致、找不到应有的上一版或密钥缺失时停止交付。
4. 工作流只生成 Actions 构建产物，保留人工发布。解压 `Luma-Music-v版本号`，只使用其中同名的 APK，勿分发 `unsigned-internal`、调试包或测试包。对上一份真实发布的正式版做覆盖安装验收，通过后再将该 APK 作为单独附件放入对应的 GitHub 正式 Release，更新下载入口。勿重新签名。

## 给詹姆的联调说明

两份验证包的包名均为 `music.luma.upgradecheck`，只用于测试，可以与正式版共存。两份包来自同一套代码，独立构建、版本号递增。它们验证安装和数据持久化，不能替代后续从上一个真实正式版本升级的测试。

1. 先安装 `Luma-Upgrade-1.apk`，收藏歌曲、创建歌单、导入测试音源，修改歌词偏移、主题、首页顺序、搜索平台、音量、音质和播放模式。选一首足够长的歌曲，暂停后拖到 1 分 20 秒。
2. 不卸载也不清数据，直接安装 `Luma-Upgrade-2.apk`。重开后检查上述内容，核对播放队列、当前歌曲、进度条和控件。点击播放应从暂停位置继续。播放中被系统关闭可能回到最近一次定期保存的位置，通常相差几秒。
3. 音量、循环和随机模式由播放器恢复，搜索平台使用 `Ui.platform`，单曲音质使用 `Playback.overrides[歌曲 ID]`，按音源区分。控件应读取实际状态，仅在用户操作时写入。显示异常交给詹姆，保存、恢复或实际播放错误交给后端。

## 本地回归

准备 JDK 21、Android SDK 37.2、Build Tools 37.0.0 和 Node.js 22。将 `adb` 和 `aapt` 加入 PATH。

```powershell
node --test tests/bridge.test.cjs tests/release.test.mjs
./gradlew.bat testDebugUnitTest
New-Item -ItemType Directory -Force app/build/upgrade-pair
foreach ($step in 1,2) {
    ./gradlew.bat assembleUpgradeCheck "-PupgradeStep=$step"
    if ($LASTEXITCODE) { throw 'Build failed' }
    Copy-Item app/build/outputs/apk/upgradeCheck/app-upgradeCheck.apk "app/build/upgrade-pair/Luma-Upgrade-$step.apk"
}
./scripts/Test-LumaUpgrade.ps1 -Serial '测试模拟器序列号'
```

自动验收脚本要求测试包尚未安装。A 写入测试数据，B 只读取并核对。两个进程都应返回 PASS。测试条目和脚本文件只验证数据留存，不会使用真实账号或调用在线音源。测试结束后模拟器保留 B，手工联调请另用一台测试设备。正式包不含此测试入口。
