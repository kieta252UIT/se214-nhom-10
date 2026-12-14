<#
.SYNOPSIS
    Chay bai do NFR-02 (Trang chi tiet tin >= 8 anh) bang Lighthouse Mobile 4G
    it nhat 5 luot cache lanh, luu du bao cao tung luot (khong bo luot cham).

.DESCRIPTION
    Profile ky thuat chuan theo kiem-thu-NFR.md:
      - Viewport dien thoai: 390 x 844 CSS px (deviceScaleFactor=3, mobile=true)
      - Mang 4G mo phong tai lap: download 4 Mbit/s (4096 Kbps), upload 1 Mbit/s (1024 Kbps),
        RTT 150 ms, CPU slowdown 4x, cache lanh (thu muc user-data Chrome rieng moi luot)
      - Nguong nghiem thu: FCP <= 1.5s (1500 ms), LCP <= 2.5s (2500 ms)
      - So nguong bang gia tri goc chua lam tron; giu lai luot loi/JSON ghi do trong bao cao
        va danh khong dat neu co runtimeError hoac thieu/null so do hop le.

.EXAMPLE
    .\scripts\nfr\run-nfr-02-lighthouse.ps1 -BaseUrl https://localhost -ListingId 32000000-0000-4000-8010-000000000004 -Runs 5 -IgnoreCertificateErrors
#>
[CmdletBinding()]
param(
    [string]$BaseUrl = 'https://localhost',
    [string]$ListingId = '32000000-0000-4000-8010-000000000004',

    # Chuan nghiem thu bat buoc >= 5 luot; chi giam khi dry-run kem -AllowDryRun
    [int]$Runs = 5,
    [switch]$AllowDryRun,

    [string]$RunId = '',
    [string]$OutputBaseDir = '',
    [string]$ChromePath = '',
    [switch]$IgnoreCertificateErrors
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

Import-Module (Join-Path $PSScriptRoot 'NfrHelpers.psm1') -Force -DisableNameChecking

if (-not $AllowDryRun -and $Runs -lt 5) {
    throw 'Theo quy trinh NFR-02, phai do it nhat 5 luot (khong bo luot cham). Truyen -AllowDryRun neu chi kiem thu kho 1 luot.'
}
if ($Runs -lt 1) {
    throw 'Runs phai >= 1.'
}

if ([string]::IsNullOrWhiteSpace($RunId)) {
    $RunId = 'nfr02-' + (Get-Date -Format 'yyyyMMdd-HHmmss')
}
if ([string]::IsNullOrWhiteSpace($OutputBaseDir)) {
    $OutputBaseDir = Join-Path $PSScriptRoot 'results'
}
$runDir = Join-Path $OutputBaseDir $RunId
New-Item -ItemType Directory -Path $runDir -Force | Out-Null

if ([string]::IsNullOrWhiteSpace($ChromePath)) {
    $defaultChrome = 'C:\Program Files\Google\Chrome\Application\chrome.exe'
    if (Test-Path -LiteralPath $defaultChrome) {
        $ChromePath = $defaultChrome
    }
}

$targetUrl = ($BaseUrl.TrimEnd('/')) + '/tin-dang/' + $ListingId
$lighthouseVersion = (& lighthouse --version 2>&1 | Out-String).Trim()
$gitCommit = (& git rev-parse HEAD 2>&1 | Out-String).Trim()

Write-Host "=== NFR-02 LIGHTHOUSE MOBILE 4G ==="
Write-Host "Run-ID     : $RunId"
Write-Host "Target URL : $targetUrl"
Write-Host "Runs       : $Runs $(if ($AllowDryRun -and $Runs -lt 5) { '[DRY-RUN - KHONG DUNG NGHIEM THU]' } else { '[CHUAN >= 5 LUOT]' })"
Write-Host "Lighthouse : $lighthouseVersion"
Write-Host "Git Commit : $gitCommit"
Write-Host "Output Dir : $runDir"
Write-Host ''

$results = @()

for ($i = 1; $i -le $Runs; $i++) {
    $prefix = Join-Path $runDir ("run-{0:D2}" -f $i)
    $tempProfile = Join-Path ([System.IO.Path]::GetTempPath()) ("se214-lh-profile-$RunId-$i")
    New-Item -ItemType Directory -Path $tempProfile -Force | Out-Null

    $chromeFlags = @(
        '--headless=new',
        '--no-first-run',
        '--no-default-browser-check',
        '--disable-gpu',
        "--user-data-dir=$tempProfile"
    )
    if ($IgnoreCertificateErrors) {
        $chromeFlags += '--ignore-certificate-errors'
    }
    $chromeFlagsArg = $chromeFlags -join ' '

    $lhArgs = @(
        $targetUrl,
        '--only-categories=performance',
        '--form-factor=mobile',
        '--screenEmulation.mobile=true',
        '--screenEmulation.width=390',
        '--screenEmulation.height=844',
        '--screenEmulation.deviceScaleFactor=3',
        '--throttling-method=devtools',
        '--throttling.requestLatencyMs=150',
        '--throttling.downloadThroughputKbps=4096',
        '--throttling.uploadThroughputKbps=1024',
        '--throttling.cpuSlowdownMultiplier=4',
        '--output=json',
        '--output=html',
        "--output-path=$prefix",
        "--chrome-flags=$chromeFlagsArg",
        '--quiet'
    )

    Write-Host ("Dang chay luot {0}/{1} (cache lanh)..." -f $i, $Runs)
    $prevChromePath = $env:CHROME_PATH
    $prevEap = $ErrorActionPreference
    $exitCode = 0
    try {
        if (-not [string]::IsNullOrWhiteSpace($ChromePath)) {
            $env:CHROME_PATH = $ChromePath
        }
        $ErrorActionPreference = 'Continue'
        & lighthouse @lhArgs
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
        $env:CHROME_PATH = $prevChromePath
        Remove-Item -LiteralPath $tempProfile -Recurse -Force -ErrorAction SilentlyContinue
    }

    $jsonReportPath = "$prefix.report.json"
    $entry = ConvertFrom-LighthouseReportJson `
        -RunIndex $i `
        -JsonReportPath $jsonReportPath `
        -HtmlReportName (Split-Path -Leaf "$prefix.report.html") `
        -ProcessExitCode $exitCode

    $results += $entry
    $fcpLabel = Format-MetricForMarkdown -RawValue $entry.FcpRawMs -DisplayDecimals 1 -Threshold 1500.0
    $lcpLabel = Format-MetricForMarkdown -RawValue $entry.LcpRawMs -DisplayDecimals 1 -Threshold 2500.0
    $scoreLabel = if ($null -ne $entry.PerfScore) { [string]$entry.PerfScore } else { 'N/A' }
    $errSuffix = if ($null -ne $entry.RuntimeError) { ", RuntimeError=$($entry.RuntimeError)" } else { '' }
    Write-Host ("  Luot {0}: FCP={1} ms ({2}), LCP={3} ms ({4}), Score={5}{6}" -f `
        $i, $fcpLabel, $(if ($entry.FcpPass) { 'DAT' } else { 'KHONG DAT' }), `
        $lcpLabel, $(if ($entry.LcpPass) { 'DAT' } else { 'KHONG DAT' }), $scoreLabel, $errSuffix)
}

$written = Write-Nfr02Summary `
    -RunDir $runDir `
    -RunId $RunId `
    -TargetUrl $targetUrl `
    -ListingId $ListingId `
    -GitCommit $gitCommit `
    -LighthouseVersion $lighthouseVersion `
    -PlannedRuns $Runs `
    -Results $results

Write-Host ''
Write-Host "Da luu tong hop tai: $($written.SummaryJsonPath)"
Write-Host "Da luu bang Markdown tai: $($written.SummaryMdPath)"
