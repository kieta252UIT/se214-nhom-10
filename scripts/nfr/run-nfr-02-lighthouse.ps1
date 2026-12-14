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
      - So nguong bang gia tri goc chua lam tron; giu lai luot loi trong bao cao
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

function Get-OptionalPropertyValue {
    param(
        $Object,
        [Parameter(Mandatory = $true)]
        [string]$PropertyName
    )
    if ($null -eq $Object) {
        return $null
    }
    $prop = $Object.PSObject.Properties[$PropertyName]
    if ($null -eq $prop) {
        return $null
    }
    return $prop.Value
}

function ConvertTo-ValidNonNegativeDouble {
    param($Value)
    if ($null -eq $Value) {
        return $null
    }
    if ($Value -is [bool]) {
        return $null
    }
    if ($Value -is [string] -and [string]::IsNullOrWhiteSpace($Value)) {
        return $null
    }
    $parsed = 0.0
    if ($Value -is [double] -or $Value -is [float] -or $Value -is [decimal] -or $Value -is [int] -or $Value -is [long]) {
        $parsed = [double]$Value
    } else {
        $ok = [double]::TryParse(
            [string]$Value,
            [System.Globalization.NumberStyles]::Float,
            [System.Globalization.CultureInfo]::InvariantCulture,
            [ref]$parsed
        )
        if (-not $ok) {
            return $null
        }
    }
    if ([double]::IsNaN($parsed) -or [double]::IsInfinity($parsed) -or $parsed -lt 0.0) {
        return $null
    }
    return $parsed
}

function Get-AuditNumericValue {
    param(
        $Report,
        [Parameter(Mandatory = $true)]
        [string]$AuditKey
    )
    $audits = Get-OptionalPropertyValue -Object $Report -PropertyName 'audits'
    $audit = Get-OptionalPropertyValue -Object $audits -PropertyName $AuditKey
    $raw = Get-OptionalPropertyValue -Object $audit -PropertyName 'numericValue'
    return ConvertTo-ValidNonNegativeDouble -Value $raw
}

function Format-MetricForMarkdown {
    param(
        $RawValue,
        [int]$DisplayDecimals = 1,
        $Threshold = $null
    )
    if ($null -eq $RawValue) {
        return 'N/A'
    }
    $val = [double]$RawValue
    $rounded = [Math]::Round($val, $DisplayDecimals)
    # Tranh gay hieu nham khi vuot nguong nhe (vd 1500.04 ms > 1500) nhung lam tron 1 chu so thanh 1500
    if ($null -ne $Threshold) {
        $limit = [double]$Threshold
        if ($val -gt $limit -and $rounded -le $limit) {
            return $val.ToString('0.##', [System.Globalization.CultureInfo]::InvariantCulture)
        }
    }
    return $rounded.ToString([System.Globalization.CultureInfo]::InvariantCulture)
}

function ConvertFrom-LighthouseReportJson {
    param(
        [Parameter(Mandatory = $true)]
        [int]$RunIndex,
        [Parameter(Mandatory = $true)]
        [string]$JsonReportPath,
        [string]$HtmlReportName = '',
        [int]$ProcessExitCode = 0,
        [double]$FcpThresholdMs = 1500.0,
        [double]$LcpThresholdMs = 2500.0
    )

    $jsonLeaf = Split-Path -Leaf $JsonReportPath
    if ([string]::IsNullOrWhiteSpace($HtmlReportName)) {
        $HtmlReportName = $jsonLeaf -replace '\.report\.json$', '.report.html'
    }

    if (-not (Test-Path -LiteralPath $JsonReportPath)) {
        return [pscustomobject]@{
            Run          = $RunIndex
            FcpRawMs     = $null
            LcpRawMs     = $null
            FcpMs        = $null
            LcpMs        = $null
            TbtMs        = $null
            Cls          = $null
            PerfScore    = $null
            FcpPass      = $false
            LcpPass      = $false
            RunPass      = $false
            JsonReport   = $jsonLeaf
            HtmlReport   = $HtmlReportName
            FetchTime    = $null
            RuntimeError = if ($ProcessExitCode -ne 0) { "MISSING_REPORT_EXIT_$ProcessExitCode" } else { 'MISSING_REPORT' }
        }
    }

    $report = Get-Content -LiteralPath $JsonReportPath -Raw -Encoding UTF8 | ConvertFrom-Json

    # Kiem tra runtimeError an toan duoi Set-StrictMode -Version Latest (Lighthouse 13.8.0 co the bo truong nay khi thanh cong)
    $runtimeErrorObj = Get-OptionalPropertyValue -Object $report -PropertyName 'runtimeError'
    $runtimeErrorCode = $null
    $hasRuntimeError = $false
    if ($null -ne $runtimeErrorObj) {
        $codeProp = Get-OptionalPropertyValue -Object $runtimeErrorObj -PropertyName 'code'
        if ($codeProp -is [string] -and -not [string]::IsNullOrWhiteSpace($codeProp)) {
            if ($codeProp -ne 'NO_ERROR') {
                $runtimeErrorCode = $codeProp
                $hasRuntimeError = $true
            }
        } else {
            $runtimeErrorCode = 'UNKNOWN_RUNTIME_ERROR'
            $hasRuntimeError = $true
        }
    }
    if ($ProcessExitCode -ne 0 -and -not $hasRuntimeError) {
        $runtimeErrorCode = "LIGHTHOUSE_EXIT_$ProcessExitCode"
        $hasRuntimeError = $true
    }

    # Lay gia tri goc chua lam tron de so nguong chinh xac (tranh 1500.04 -> 1500 bao dat sai)
    $fcpRawMs = Get-AuditNumericValue -Report $report -AuditKey 'first-contentful-paint'
    $lcpRawMs = Get-AuditNumericValue -Report $report -AuditKey 'largest-contentful-paint'
    $tbtRawMs = Get-AuditNumericValue -Report $report -AuditKey 'total-blocking-time'
    $clsRaw = Get-AuditNumericValue -Report $report -AuditKey 'cumulative-layout-shift'

    $categories = Get-OptionalPropertyValue -Object $report -PropertyName 'categories'
    $perfCat = Get-OptionalPropertyValue -Object $categories -PropertyName 'performance'
    $perfScoreRaw = ConvertTo-ValidNonNegativeDouble -Value (Get-OptionalPropertyValue -Object $perfCat -PropertyName 'score')
    $fetchTime = Get-OptionalPropertyValue -Object $report -PropertyName 'fetchTime'

    $fcpPass = (-not $hasRuntimeError) -and ($null -ne $fcpRawMs) -and ($fcpRawMs -le $FcpThresholdMs)
    $lcpPass = (-not $hasRuntimeError) -and ($null -ne $lcpRawMs) -and ($lcpRawMs -le $LcpThresholdMs)
    $runPass = (-not $hasRuntimeError) -and $fcpPass -and $lcpPass

    return [pscustomobject]@{
        Run          = $RunIndex
        FcpRawMs     = $fcpRawMs
        LcpRawMs     = $lcpRawMs
        FcpMs        = if ($null -ne $fcpRawMs) { [Math]::Round($fcpRawMs, 1) } else { $null }
        LcpMs        = if ($null -ne $lcpRawMs) { [Math]::Round($lcpRawMs, 1) } else { $null }
        TbtMs        = if ($null -ne $tbtRawMs) { [Math]::Round($tbtRawMs, 1) } else { $null }
        Cls          = if ($null -ne $clsRaw) { [Math]::Round($clsRaw, 4) } else { $null }
        PerfScore    = if ($null -ne $perfScoreRaw) { [Math]::Round($perfScoreRaw * 100.0, 0) } else { $null }
        FcpPass      = $fcpPass
        LcpPass      = $lcpPass
        RunPass      = $runPass
        JsonReport   = $jsonLeaf
        HtmlReport   = $HtmlReportName
        FetchTime    = $fetchTime
        RuntimeError = $runtimeErrorCode
    }
}

function Write-Nfr02Summary {
    param(
        [Parameter(Mandatory = $true)]
        [string]$RunDir,
        [Parameter(Mandatory = $true)]
        [string]$RunId,
        [Parameter(Mandatory = $true)]
        [string]$TargetUrl,
        [Parameter(Mandatory = $true)]
        [string]$ListingId,
        [Parameter(Mandatory = $true)]
        [string]$GitCommit,
        [Parameter(Mandatory = $true)]
        [string]$LighthouseVersion,
        [Parameter(Mandatory = $true)]
        [int]$PlannedRuns,
        [Parameter(Mandatory = $true)]
        [object[]]$Results,
        [double]$FcpThresholdMs = 1500.0,
        [double]$LcpThresholdMs = 2500.0
    )

    New-Item -ItemType Directory -Path $RunDir -Force | Out-Null

    $validFcp = @($Results | Where-Object { $null -ne $_.FcpRawMs })
    $validLcp = @($Results | Where-Object { $null -ne $_.LcpRawMs })

    $maxFcpRaw = if ($validFcp.Count -gt 0) { ($validFcp | Measure-Object -Property FcpRawMs -Maximum).Maximum } else { $null }
    $maxLcpRaw = if ($validLcp.Count -gt 0) { ($validLcp | Measure-Object -Property LcpRawMs -Maximum).Maximum } else { $null }
    $avgFcpRaw = if ($validFcp.Count -gt 0) { ($validFcp | Measure-Object -Property FcpRawMs -Average).Average } else { $null }
    $avgLcpRaw = if ($validLcp.Count -gt 0) { ($validLcp | Measure-Object -Property LcpRawMs -Average).Average } else { $null }

    $failedCount = @($Results | Where-Object { -not $_.RunPass }).Count
    $allRunsPassed = ($Results.Count -eq $PlannedRuns) -and ($failedCount -eq 0)

    $summary = [pscustomobject]@{
        runId             = $RunId
        targetUrl         = $TargetUrl
        listingId         = $ListingId
        gitCommit         = $GitCommit
        lighthouseVersion = $LighthouseVersion
        isStandardRun     = ($PlannedRuns -ge 5)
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
            fcpMsMax = $FcpThresholdMs
            lcpMsMax = $LcpThresholdMs
        }
        runs              = @($Results)
        validFcpRuns      = $validFcp.Count
        validLcpRuns      = $validLcp.Count
        maxFcpRawMs       = $maxFcpRaw
        maxLcpRawMs       = $maxLcpRaw
        maxFcpMs          = if ($null -ne $maxFcpRaw) { [Math]::Round([double]$maxFcpRaw, 1) } else { $null }
        maxLcpMs          = if ($null -ne $maxLcpRaw) { [Math]::Round([double]$maxLcpRaw, 1) } else { $null }
        avgFcpMs          = if ($null -ne $avgFcpRaw) { [Math]::Round([double]$avgFcpRaw, 1) } else { $null }
        avgLcpMs          = if ($null -ne $avgLcpRaw) { [Math]::Round([double]$avgLcpRaw, 1) } else { $null }
        allRunsPassed     = $allRunsPassed
    }

    $summaryJsonPath = Join-Path $RunDir 'nfr-02-summary.json'
    $summaryMdPath = Join-Path $RunDir 'nfr-02-summary.md'
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)

    [System.IO.File]::WriteAllText($summaryJsonPath, ($summary | ConvertTo-Json -Depth 6), $utf8NoBom)

    $mdLines = New-Object System.Collections.Generic.List[string]
    $mdLines.Add("# Tong hop ket qua NFR-02 ($RunId)")
    $mdLines.Add('')
    $mdLines.Add("- **URL:** ``$TargetUrl``")
    $mdLines.Add("- **Commit:** ``$GitCommit``")
    $mdLines.Add("- **Lighthouse:** ``$LighthouseVersion``")
    $mdLines.Add('- **Profile:** Mobile `390x844` (dsf=3), DevTools throttling `4/1 Mbps`, `RTT 150 ms`, `CPU 4x slowdown`, cache lanh')
    $mdLines.Add("- **Che do:** $(if ($summary.isStandardRun) { 'Chuan (>= 5 luot)' } else { 'DRY-RUN (< 5 luot - khong dung nghiem thu)' })")
    $mdLines.Add('')
    $mdLines.Add('| Luot | FCP (ms) | LCP (ms) | TBT (ms) | CLS | Score | Loi runtime | Dat (FCP<=1500 & LCP<=2500) | Bao cao |')
    $mdLines.Add('|---:|---:|---:|---:|---:|---:|---|---|---|')
    foreach ($r in $Results) {
        $fcpCell = Format-MetricForMarkdown -RawValue $r.FcpRawMs -DisplayDecimals 1 -Threshold $FcpThresholdMs
        $lcpCell = Format-MetricForMarkdown -RawValue $r.LcpRawMs -DisplayDecimals 1 -Threshold $LcpThresholdMs
        $tbtCell = if ($null -ne $r.TbtMs) { [string]$r.TbtMs } else { 'N/A' }
        $clsCell = if ($null -ne $r.Cls) { [string]$r.Cls } else { 'N/A' }
        $scoreCell = if ($null -ne $r.PerfScore) { [string]$r.PerfScore } else { 'N/A' }
        $errCell = if ($null -ne $r.RuntimeError) { "``$($r.RuntimeError)``" } else { '-' }
        $passCell = if ($r.RunPass) { 'Dat' } else { 'Khong dat' }
        $mdLines.Add("| $($r.Run) | $fcpCell | $lcpCell | $tbtCell | $clsCell | $scoreCell | $errCell | $passCell | ``$($r.JsonReport)`` |")
    }
    $mdLines.Add('')
    $avgFcpText = if ($null -ne $summary.avgFcpMs) { "$($summary.avgFcpMs) ms" } else { 'N/A' }
    $avgLcpText = if ($null -ne $summary.avgLcpMs) { "$($summary.avgLcpMs) ms" } else { 'N/A' }
    $maxFcpText = Format-MetricForMarkdown -RawValue $maxFcpRaw -DisplayDecimals 1 -Threshold $FcpThresholdMs
    $maxLcpText = Format-MetricForMarkdown -RawValue $maxLcpRaw -DisplayDecimals 1 -Threshold $LcpThresholdMs
    $mdLines.Add("- **Trung binh (cac luot co so do hop le):** FCP = ``$avgFcpText`` ($($validFcp.Count)/$PlannedRuns), LCP = ``$avgLcpText`` ($($validLcp.Count)/$PlannedRuns)")
    $mdLines.Add("- **Toi da (luot cham nhat):** FCP = ``$(if ($maxFcpText -eq 'N/A') { 'N/A' } else { "$maxFcpText ms" })``, LCP = ``$(if ($maxLcpText -eq 'N/A') { 'N/A' } else { "$maxLcpText ms" })``")
    $mdLines.Add("- **Ket luan toan bo $PlannedRuns luot:** $(if ($summary.allRunsPassed) { 'DAT' } else { 'KHONG DAT' })")
    [System.IO.File]::WriteAllLines($summaryMdPath, $mdLines, $utf8NoBom)

    return [pscustomobject]@{
        Summary         = $summary
        SummaryJsonPath = $summaryJsonPath
        SummaryMdPath   = $summaryMdPath
    }
}

# Cho phep dot-source file nay tu script kiem thu tu dong ma khong tu chay Chrome/Lighthouse
if ($MyInvocation.InvocationName -ne '.') {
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
        $exitCode = 0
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
}
