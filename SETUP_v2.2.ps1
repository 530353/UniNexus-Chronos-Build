$ErrorActionPreference = 'Stop'
$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$DownloadsDir = Split-Path -Parent $ProjectDir
$ZipPath = Join-Path $DownloadsDir 'UniNexus_Chronos_v2.2_full_source.zip'
$ReleaseDir = Join-Path $ProjectDir 'releases\v2.2'

Write-Host '=== 1. 解壓縮 UniNexus × Chronos v2.2 原始碼 ===' -ForegroundColor Cyan
if (-not (Test-Path $ZipPath)) {
    throw "找不到壓縮檔：$ZipPath"
}
Expand-Archive -Path $ZipPath -DestinationPath $ProjectDir -Force
Write-Host '已完成解壓縮（UniNexus/ 與 UniNexus-Cloud/）。' -ForegroundColor Green

Write-Host '=== 2. 歸檔 v2.2 手機與手錶 APK 至 releases\v2.2 ===' -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $ReleaseDir | Out-Null
foreach ($apk in @('UniNexus_Chronos_v2.2_android_debug.apk', 'UniNexus_Chronos_v2.2_wear_debug.apk')) {
    $src = Join-Path $DownloadsDir $apk
    if (Test-Path $src) {
        Copy-Item -Path $src -Destination (Join-Path $ReleaseDir $apk) -Force
        Write-Host "已複製：$apk" -ForegroundColor Green
    }
}

Write-Host '=== 3. 初始化本機 Git 倉庫（若尚未初始化） ===' -ForegroundColor Cyan
Set-Location $ProjectDir
if (-not (Test-Path (Join-Path $ProjectDir '.git'))) {
    if (Get-Command git -ErrorAction SilentlyContinue) {
        git init -b main
        git add .
        Write-Host '已執行 git init -b main 並暫存檔案（尚未 commit）。' -ForegroundColor Green
        Write-Host '下一步可執行：git commit -m "chore: import UniNexus Chronos v2.2"' -ForegroundColor Yellow
    } else {
        Write-Host '未偵測到 git，已略過 Git 初始化。' -ForegroundColor Yellow
    }
} else {
    Write-Host '此資料夾已是 Git 倉庫，略過初始化。' -ForegroundColor Green
}

Write-Host "`n整理完成！專案位置：$ProjectDir" -ForegroundColor Cyan
