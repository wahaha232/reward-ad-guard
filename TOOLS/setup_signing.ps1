# 設定獎勵廣告守衛專用正式版簽章金鑰（新電腦 / 新 clone 執行一次即可）
#
# 用法（PowerShell，在 repo 根目錄）：
#   powershell -ExecutionPolicy Bypass -File TOOLS\setup_signing.ps1
#
# 做的事：讀取本機 D:\Claude\keystore\rewardadguard-keystore.properties（不進 git）→
# 確認金鑰檔存在 → 用 keytool 驗證憑證 SHA-256 是本 App 專用金鑰 →
# 把 rewardadguard.signing.* 寫進 local.properties（不進 git，.gitignore 已排除）。
#
# 備份與說明在 D:\Claude\keystore\REWARDADGUARD_KEYSTORE.txt。金鑰檔與密碼絕不能放進 repo。
#
# 結束碼：0 成功；2 找不到金鑰或屬性檔；3 找不到 keytool；4 指紋不符（不是專用金鑰）
param(
    [string]$Keystore = 'D:\Claude\keystore\rewardadguard-release.jks',
    [string]$KeystoreProps = 'D:\Claude\keystore\rewardadguard-keystore.properties',
    [string]$JavaHome = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot' })
)
$ErrorActionPreference = 'Stop'
$Expected = '49:BD:E8:73:6F:E3:3C:85:B1:57:AE:0B:3D:E1:AF:A0:C7:ED:7E:31:B8:54:3A:82:9A:2C:AA:DD:E5:85:35:C0'
$Root = Split-Path -Parent $PSScriptRoot
$Props = Join-Path $Root 'local.properties'

if (-not (Test-Path $Keystore)) {
    Write-Host "找不到金鑰檔：$Keystore（請從另一台電腦的 D:\Claude\keystore 複製過來）"
    exit 2
}
if (-not (Test-Path $KeystoreProps)) {
    Write-Host "找不到金鑰屬性檔：$KeystoreProps（請從另一台電腦的 D:\Claude\keystore 複製過來）"
    exit 2
}
$Kv = @{}
foreach ($Line in Get-Content $KeystoreProps -Encoding UTF8) {
    if ($Line -match '^\s*([^#=]+?)\s*=\s*(.*)\s*$') {
        $Kv[$Matches[1].Trim()] = $Matches[2].Trim()
    }
}
$Alias = $Kv['keyAlias']
$StorePassword = $Kv['storePassword']
$KeyPassword = $Kv['keyPassword']
if (-not $Alias -or -not $StorePassword -or -not $KeyPassword) {
    Write-Host "金鑰屬性檔缺少 storePassword / keyAlias / keyPassword：$KeystoreProps"
    exit 2
}

$Keytool = Join-Path $JavaHome 'bin\keytool.exe'
if (-not (Test-Path $Keytool)) {
    Write-Host "找不到 keytool：$Keytool（用 -JavaHome 指定 JDK 17 路徑）"
    exit 3
}
$ErrorActionPreference = 'Continue'
$List = & $Keytool -list -v -keystore $Keystore -alias $Alias -storepass $StorePassword 2>&1 | Out-String
$ErrorActionPreference = 'Stop'
$Match = [regex]::Match($List, 'SHA256:\s*([0-9A-F:]+)')
if (-not $Match.Success -or $Match.Groups[1].Value -ne $Expected) {
    Write-Host "金鑰指紋不符，不是本 App 專用金鑰（應為 $Expected），local.properties 未修改"
    exit 4
}

$Lines = @()
if (Test-Path $Props) {
    $Lines = @(Get-Content $Props -Encoding UTF8 | Where-Object { $_ -notmatch '^rewardadguard\.signing\.' })
}
# 新 clone 沒有 local.properties：一併補上 Android SDK 位置
if (-not ($Lines | Where-Object { $_ -match '^sdk\.dir=' })) {
    $Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { 'D:\Claude\android-sdk' }
    if (Test-Path $Sdk) {
        $Lines = @("sdk.dir=" + $Sdk.Replace('\', '\\').Replace(':', '\:')) + $Lines
    } else {
        Write-Host "注意：找不到 Android SDK（$Sdk），請自行在 local.properties 加 sdk.dir"
    }
}
$StoreFile = $Keystore.Replace('\', '/')
$Lines += "rewardadguard.signing.storeFile=$StoreFile"
$Lines += "rewardadguard.signing.storePassword=$StorePassword"
$Lines += "rewardadguard.signing.keyAlias=$Alias"
$Lines += "rewardadguard.signing.keyPassword=$KeyPassword"
[System.IO.File]::WriteAllLines($Props, [string[]]$Lines, (New-Object System.Text.UTF8Encoding $false))
Write-Host "已寫入 $Props（專用正式版金鑰 SHA-256 49bde8...，驗證通過）"
exit 0
