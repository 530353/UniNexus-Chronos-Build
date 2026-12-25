$ErrorActionPreference = "Stop"
$ProgressPreference = "SilentlyContinue"
$Root = $PSScriptRoot
$SdkDir = Join-Path $Root ".android-sdk"
$CmdlineLatest = Join-Path $SdkDir "cmdline-tools\latest"
$SdkManager = Join-Path $CmdlineLatest "bin\sdkmanager.bat"

Write-Host "=== [1/4] Checking Android Command-Line Tools ===" -ForegroundColor Cyan
if (-not (Test-Path $SdkManager)) {
    New-Item -ItemType Directory -Force -Path (Join-Path $SdkDir "cmdline-tools") | Out-Null
    $ZipPath = Join-Path $SdkDir "cmdline-tools.zip"
    if (Test-Path $ZipPath) { Remove-Item -Force $ZipPath }
    $Url = "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip"
    Write-Host "Downloading Android SDK Command-Line Tools with curl.exe (fast)..."
    & curl.exe -L -# -o $ZipPath $Url
    if ($LASTEXITCODE -ne 0) { throw "curl.exe download failed with exit code $LASTEXITCODE" }
    Write-Host "Extracting..."
    Expand-Archive -Path $ZipPath -DestinationPath (Join-Path $SdkDir "cmdline-tools") -Force
    if (Test-Path $CmdlineLatest) { Remove-Item -Recurse -Force $CmdlineLatest }
    Rename-Item -Path (Join-Path $SdkDir "cmdline-tools\cmdline-tools") -NewName "latest"
    Remove-Item -Force $ZipPath
}

$env:ANDROID_HOME = $SdkDir
$env:ANDROID_SDK_ROOT = $SdkDir

Write-Host "=== [2/4] Installing Android 14 (API 34) SDK & Build Tools ===" -ForegroundColor Cyan
if (-not (Test-Path (Join-Path $SdkDir "platforms\android-34"))) {
    $yes = ("y`n" * 20)
    $yes | & $SdkManager --sdk_root=$SdkDir --licenses | Out-Null
    & $SdkManager --sdk_root=$SdkDir "platform-tools" "platforms;android-34" "build-tools;34.0.0"
}

Write-Host "=== [3/4] Writing UniNexus\local.properties ===" -ForegroundColor Cyan
$EscapedSdk = $SdkDir.Replace("\", "\\").Replace(":", "\:")
Set-Content -Path (Join-Path $Root "UniNexus\local.properties") -Value "sdk.dir=$EscapedSdk" -Encoding ASCII

Write-Host "=== [4/4] Building v2.4 Android & Wear OS APKs ===" -ForegroundColor Cyan
Push-Location (Join-Path $Root "UniNexus")
try {
    & .\gradlew.bat :app:assembleDebug :wear:assembleDebug --no-daemon
} finally {
    Pop-Location
}

$AppApk = Join-Path $Root "UniNexus\app\build\outputs\apk\debug\app-debug.apk"
$WearApk = Join-Path $Root "UniNexus\wear\build\outputs\apk\debug\wear-debug.apk"
$DownloadsDir = Split-Path $Root -Parent

if (Test-Path $AppApk) {
    $OutApp = Join-Path $DownloadsDir "UniNexus_Chronos_v2.4_android_debug.apk"
    Copy-Item -Force $AppApk $OutApp
    Write-Host "[OK] Phone APK ready: $OutApp" -ForegroundColor Green
}
if (Test-Path $WearApk) {
    $OutWear = Join-Path $DownloadsDir "UniNexus_Chronos_v2.4_wear_debug.apk"
    Copy-Item -Force $WearApk $OutWear
    Write-Host "[OK] Watch APK ready: $OutWear" -ForegroundColor Green
}
