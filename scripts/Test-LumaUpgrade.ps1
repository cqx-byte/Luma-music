param(
    [Parameter(Mandatory)][string]$Serial,
    [string]$Adb = 'adb',
    [string]$Directory = 'app/build/upgrade-pair'
)
$ErrorActionPreference = 'Stop'
$package = 'music.luma.upgradecheck'
function Invoke-UpgradeDevice {
    $result = & $Adb -s $Serial @args 2>&1
    if ($LASTEXITCODE) { throw ($result -join "`n") }
    return ($result -join "`n")
}
if ((Invoke-UpgradeDevice shell pm list packages $package) -match 'package:music\.luma\.upgradecheck\b') {
    throw 'Test app is already installed. Use a clean test device to avoid overwriting existing data.'
}
foreach ($step in 1, 2) {
    $apk = Join-Path $Directory "Luma-Upgrade-$step.apk"
    $manifest = & aapt dump badging $apk | Select-Object -First 1
    if (!$manifest.StartsWith("package: name='$package' versionCode='$step' ")) { throw 'Unexpected APK' }
    $install = Invoke-UpgradeDevice install -r $apk
    if ($install -notmatch 'Success') { throw $install }
    $probe = Invoke-UpgradeDevice shell am instrument -w "$package/music.luma.UpgradeProbe"
    if ($probe -notmatch "upgrade=PASS-$step\b") { throw $probe }
    Write-Output $probe
}
