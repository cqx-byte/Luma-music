# Windows only. A repeat call checks the existing key and never rotates it.
[CmdletBinding()]
param([switch]$ConfigureGitHub)
$ErrorActionPreference = 'Stop'
if ($env:OS -ne 'Windows_NT') { throw 'Windows DPAPI is required.' }
$null = Get-Command keytool.exe -ErrorAction Stop
$directory = Join-Path $HOME '.android/luma-release'
$key = Join-Path $directory 'luma.p12'
$passwordFile = Join-Path $directory 'password.dpapi'
$certificate = Join-Path $directory 'luma.der'
$fingerprintFile = Join-Path $directory 'sha256.txt'
if (-not (Test-Path -LiteralPath $directory)) {
    $null = New-Item -ItemType Directory -Path $directory
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent().Name
    & icacls.exe $directory /inheritance:r /grant:r "${identity}:(OI)(CI)F" | Out-Null
    if ($LASTEXITCODE) { throw 'Could not restrict the private key directory.' }
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $protected = ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force
    [Array]::Clear($bytes, 0, $bytes.Length)
    ConvertFrom-SecureString $protected | Set-Content -LiteralPath $passwordFile -Encoding ascii
    $createKey = $true
} else {
    if (!(Test-Path -LiteralPath $passwordFile) -or !(Test-Path -LiteralPath $key) -or
        !(Test-Path -LiteralPath $fingerprintFile)) {
        throw 'Signing files incomplete. Restore the original backup. Do not generate a replacement key.'
    }
    $protected = Get-Content -LiteralPath $passwordFile -Raw | ForEach-Object { ConvertTo-SecureString $_.Trim() }
    $createKey = $false
}

try {
    $env:LUMA_LOCAL_KS_PASS = [Net.NetworkCredential]::new('', $protected).Password
    if ($createKey) {
        & keytool.exe -genkeypair -keystore $key -storetype PKCS12 -alias luma -keyalg RSA -keysize 4096 -validity 12000 -dname 'CN=Luma Music' -storepass:env LUMA_LOCAL_KS_PASS
        if ($LASTEXITCODE) { throw 'Failed to generate the keystore.' }
    }
    & keytool.exe -exportcert -keystore $key -alias luma -storepass:env LUMA_LOCAL_KS_PASS -file $certificate
    if ($LASTEXITCODE) { throw 'Cannot open signing key.' }
    $fingerprint = (Get-FileHash -LiteralPath $certificate -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($createKey) { Set-Content -LiteralPath $fingerprintFile -Value $fingerprint -Encoding ascii }
    if ($fingerprint -ne (Get-Content -LiteralPath $fingerprintFile)) { throw 'Signing certificate changed.' }
    Write-Output "Certificate SHA-256 $fingerprint"
    if ($ConfigureGitHub) {
        $repo = 'cqx-byte/Luma-music'
        $target = 'android-release'
        $null = Get-Command gh -ErrorAction Stop
        $existing = & gh variable list --repo $repo --env $target --json name,value --jq '.[] | select(.name == "LUMA_CERT_SHA256") | .value'
        if ($LASTEXITCODE) { throw 'Create and protect the android-release environment first.' }
        if ($existing -and $existing -ne $fingerprint) { throw 'Refusing to replace the GitHub signing identity.' }
        $names = & gh secret list --repo $repo --env $target --json name --jq '.[].name'
        if ($LASTEXITCODE) { throw 'Cannot check existing GitHub secrets.' }
        if (!$existing -and ($names -contains 'LUMA_KEYSTORE_BASE64' -or $names -contains 'LUMA_KEYSTORE_PASSWORD')) {
            throw 'Refusing to overwrite unknown signing credentials.'
        }
        & gh variable set LUMA_CERT_SHA256 --repo $repo --env $target --body $fingerprint
        if ($LASTEXITCODE) { throw 'Could not pin the certificate.' }
        [Convert]::ToBase64String([IO.File]::ReadAllBytes($key)) | & gh secret set LUMA_KEYSTORE_BASE64 --repo $repo --env $target
        if ($LASTEXITCODE) { throw 'Could not set the signing key.' }
        $env:LUMA_LOCAL_KS_PASS | & gh secret set LUMA_KEYSTORE_PASSWORD --repo $repo --env $target
        if ($LASTEXITCODE) { throw 'Could not set the password.' }
    }
} finally {
    Remove-Item Env:LUMA_LOCAL_KS_PASS -ErrorAction SilentlyContinue
    $protected.Dispose()
}
