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
    try {
        if (-not [string]::IsNullOrWhiteSpace($ChromePath)) {
            $env:CHROME_PATH = $ChromePath
        }
        & lighthouse @lhArgs
        $exitCode = $LASTEXITCODE
    } finally {
        $env:CHROME_PATH = $prevChromePath
        Remove-Item -LiteralPath $tempProfile -Recurse -Force -ErrorAction SilentlyContinue
    }

    if ($exitCode -ne 0) {
        throw "Lighthouse luot $i that bai voi exit code $exitCode."
    }

    $jsonReportPath = "$prefix.report.json"
    if (-not (Test-Path -LiteralPath $jsonReportPath)) {
        throw "Khong tim thay bao cao JSON: $jsonReportPath"
    }

    $report = Get-Content -LiteralPath $jsonReportPath -Raw | ConvertFrom-Json
    $fcpMs = [Math]::Round([double]$report.audits.'first-contentful-paint'.numericValue, 1)
    $lcpMs = [Math]::Round([double]$report.audits.'largest-contentful-paint'.numericValue, 1)
    $tbtMs = [Math]::Round([double]$report.audits.'total-blocking-time'.numericValue, 1)
    $cls = [Math]::Round([double]$report.audits.'cumulative-layout-shift'.numericValue, 4)
    $perfScore = [Math]::Round(([double]$report.categories.performance.score) * 100, 0)
    $fcpPass = ($fcpMs -le 1500.0)
    $lcpPass = ($lcpMs -le 2500.0)

    $entry = [pscustomobject]@{
        Run          = $i
        FcpMs        = $fcpMs
        LcpMs        = $lcpMs
        TbtMs        = $tbtMs
        Cls          = $cls
        PerfScore    = $perfScore
        FcpPass      = $fcpPass
        LcpPass      = $lcpPass
        RunPass      = ($fcpPass -and $lcpPass)
        JsonReport   = (Split-Path -Leaf $jsonReportPath)
        HtmlReport   = (Split-Path -Leaf "$prefix.report.html")
        FetchTime    = $report.fetchTime
        RuntimeError = if ($report.runtimeError) { $report.runtimeError.code } else { $null }
    }
    $results += $entry
    Write-Host ("  Luot {0}: FCP={1} ms ({2}), LCP={3} ms ({4}), Score={5}" -f `
        $i, $fcpMs, $(if ($fcpPass) { 'DAT' } else { 'KHONG DAT' }), `
        $lcpMs, $(if ($lcpPass) { 'DAT' } else { 'KHONG DAT' }), $perfScore)
}

$summary = [pscustomobject]@{
    runId             = $RunId
    targetUrl         = $targetUrl
    listingId         = $ListingId
    gitCommit         = $gitCommit
    lighthouseVersion = $lighthouseVersion
    isStandardRun     = ($Runs -ge 5)
    profile           = [pscustomobject]@{
        formFactor             = 'mobile'
        viewport               = '390x844 (dsf=3)'
        throttlingMethod       = 'devtools'
        rttMs                  = 150
        downloadThroughputKbps = 4096
        uploadThroughputKbps   = 1024
        cpuSlowdownMultiplier  = 4
        cache                  = 'cold (isolated Chrome user-data-dir per run)'
    }
    thresholds        = [pscustomobject]@{
        fcpMsMax = 1500
        lcpMsMax = 2500
    }
    runs              = $results
    maxFcpMs          = ($results | Measure-Object -Property FcpMs -Maximum).Maximum
    maxLcpMs          = ($results | Measure-Object -Property LcpMs -Maximum).Maximum
    avgFcpMs          = [Math]::Round(($results | Measure-Object -Property FcpMs -Average).Average, 1)
    avgLcpMs          = [Math]::Round(($results | Measure-Object -Property LcpMs -Average).Average, 1)
    allRunsPassed     = (@($results | Where-Object { -not $_.RunPass }).Count -eq 0)
}

$summaryJsonPath = Join-Path $runDir 'nfr-02-summary.json'
$summaryMdPath = Join-Path $runDir 'nfr-02-summary.md'
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

[System.IO.File]::WriteAllText($summaryJsonPath, ($summary | ConvertTo-Json -Depth 6), $utf8NoBom)

$mdLines = New-Object System.Collections.Generic.List[string]
$mdLines.Add("# Tong hop ket qua NFR-02 ($RunId)")
$mdLines.Add('')
$mdLines.Add("- **URL:** ``$targetUrl``")
$mdLines.Add("- **Commit:** ``$gitCommit``")
$mdLines.Add("- **Lighthouse:** ``$lighthouseVersion``")
$mdLines.Add('- **Profile:** Mobile `390x844` (dsf=3), DevTools throttling `4/1 Mbps`, `RTT 150 ms`, `CPU 4x slowdown`, cache lanh')
$mdLines.Add("- **Che do:** $(if ($summary.isStandardRun) { 'Chuan (>= 5 luot)' } else { 'DRY-RUN (< 5 luot - khong dung nghiem thu)' })")
$mdLines.Add('')
$mdLines.Add('| Luot | FCP (ms) | LCP (ms) | TBT (ms) | CLS | Score | Dat (FCP<=1500 & LCP<=2500) | Bao cao |')
$mdLines.Add('|---:|---:|---:|---:|---:|---:|---|---|')
foreach ($r in $results) {
    $mdLines.Add("| $($r.Run) | $($r.FcpMs) | $($r.LcpMs) | $($r.TbtMs) | $($r.Cls) | $($r.PerfScore) | $(if ($r.RunPass) { 'Dat' } else { 'Khong dat' }) | ``$($r.JsonReport)`` |")
}
$mdLines.Add('')
$mdLines.Add("- **Trung binh:** FCP = ``$($summary.avgFcpMs) ms``, LCP = ``$($summary.avgLcpMs) ms``")
$mdLines.Add("- **Toi da (luot cham nhat):** FCP = ``$($summary.maxFcpMs) ms``, LCP = ``$($summary.maxLcpMs) ms``")
$mdLines.Add("- **Ket luan toan bo $Runs luot:** $(if ($summary.allRunsPassed) { 'DAT' } else { 'KHONG DAT' })")
[System.IO.File]::WriteAllLines($summaryMdPath, $mdLines, $utf8NoBom)

Write-Host ''
Write-Host "Da luu tong hop tai: $summaryJsonPath"
Write-Host "Da luu bang Markdown tai: $summaryMdPath"
