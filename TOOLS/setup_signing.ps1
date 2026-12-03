# 設定獎勵廣告守衛專用正式版簽章金鑰（新電腦 / 新 clone 執行一次即可）
#
# 用法（PowerShell，在 repo 根目錄）：
#   powershell -ExecutionPolicy Bypass -File TOOLS\setup_signing.ps1
#
# 做的事：讀取本機 D:\Claude\keystore\rewardadguard-keystore.properties（不進 git）→
# 確認金鑰檔存在 → 用 keytool 驗證憑證 SHA-256 是本 App 專用金鑰 →
# 把 rewardadguard.signing.* 寫進 local.properties（不進 git，.gitignore 已排除）。
#
# 本機沒有金鑰檔或屬性檔時，會用 GitHub CLI（gh，需先 gh auth login 擁有者帳號）
# 從私人備份 repo（$BackupRepo 的 reward-ad-guard/）下載缺少的檔案到金鑰資料夾；
# 已存在的檔案不會被覆蓋。加 -NoDownload 可關閉自動下載。
#
# 說明在 D:\Claude\keystore\REWARDADGUARD_KEYSTORE.txt。金鑰檔與密碼絕不能放進本 repo（公開）。
#
# 結束碼：0 成功；2 找不到金鑰或屬性檔（含下載失敗）；3 找不到 keytool；4 指紋不符（不是專用金鑰）
param(
    [string]$Keystore = 'D:\Claude\keystore\rewardadguard-release.jks',
    [string]$KeystoreProps = 'D:\Claude\keystore\rewardadguard-keystore.properties',
    [string]$JavaHome = $(if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Microsoft\jdk-17.0.20.8-hotspot' }),
    [string]$BackupRepo = 'wahaha232/app-keystores',
    [switch]$NoDownload
)
$ErrorActionPreference = 'Stop'
$Expected = '49:BD:E8:73:6F:E3:3C:85:B1:57:AE:0B:3D:E1:AF:A0:C7:ED:7E:31:B8:54:3A:82:9A:2C:AA:DD:E5:85:35:C0'
$Root = Split-Path -Parent $PSScriptRoot
$Props = Join-Path $Root 'local.properties'

function Find-Gh {
    $Cmd = Get-Command gh -ErrorAction SilentlyContinue
    if ($Cmd) { return $Cmd.Source }
    foreach ($P in @("$env:ProgramFiles\GitHub CLI\gh.exe", "$env:LOCALAPPDATA\Programs\GitHub CLI\gh.exe")) {
        if (Test-Path $P) { return $P }
    }
    return $null
}

# 從私人備份 repo 下載一個檔案（base64 解碼後原樣寫入，二進位 .jks 也不會損壞）。成功回傳 $true。
function Get-BackupFile([string]$Gh, [string]$Name, [string]$Dest) {
    $ErrorActionPreference = 'Continue'
    $B64 = & $Gh api "repos/$BackupRepo/contents/reward-ad-guard/$Name" --jq '.content' 2>&1 | Out-String
    $Code = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    if ($Code -ne 0) {
        Write-Host "下載失敗：$Name（$($B64.Trim())）"
        return $false
    }
    try {
        $Bytes = [Convert]::FromBase64String(($B64 -replace '\s', ''))
    } catch {
        Write-Host "下載內容無法解碼：$Name"
        return $false
    }
    if ($Bytes.Length -eq 0) {
        Write-Host "下載內容是空的：$Name"
        return $false
    }
    $Dir = Split-Path -Parent $Dest
    if (-not (Test-Path $Dir)) { New-Item -ItemType Directory -Force $Dir | Out-Null }
    [System.IO.File]::WriteAllBytes($Dest, $Bytes)
    Write-Host "已從 $BackupRepo 下載：$Dest（$($Bytes.Length) bytes）"
    return $true
}

$Missing = @()
if (-not (Test-Path $Keystore)) { $Missing += @{ Name = 'rewardadguard-release.jks'; Dest = $Keystore } }
if (-not (Test-Path $KeystoreProps)) { $Missing += @{ Name = 'rewardadguard-keystore.properties'; Dest = $KeystoreProps } }
if ($Missing.Count -gt 0 -and -not $NoDownload) {
    $Gh = Find-Gh
    if (-not $Gh) {
        Write-Host "本機沒有金鑰，也找不到 GitHub CLI（gh）。請安裝 gh 並 gh auth login，或手動從 $BackupRepo 的 reward-ad-guard/ 複製到 D:\Claude\keystore"
        exit 2
    }
    Write-Host "本機缺少 $($Missing.Count) 個金鑰檔，從私人備份 repo $BackupRepo 下載…"
    foreach ($M in $Missing) {
        if (-not (Get-BackupFile $Gh $M.Name $M.Dest)) {
            Write-Host "請確認已用擁有者帳號 gh auth login（gh auth status 檢查），或手動複製金鑰檔"
            exit 2
        }
    }
    # 說明檔順便補上（失敗不影響）
    $Info = Join-Path (Split-Path -Parent $Keystore) 'REWARDADGUARD_KEYSTORE.txt'
    if (-not (Test-Path $Info)) { [void](Get-BackupFile $Gh 'REWARDADGUARD_KEYSTORE.txt' $Info) }
}

if (-not (Test-Path $Keystore)) {
    Write-Host "找不到金鑰檔：$Keystore（可拿掉 -NoDownload 自動從 $BackupRepo 下載，或手動複製）"
    exit 2
}
if (-not (Test-Path $KeystoreProps)) {
    Write-Host "找不到金鑰屬性檔：$KeystoreProps（可拿掉 -NoDownload 自動從 $BackupRepo 下載，或手動複製）"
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
