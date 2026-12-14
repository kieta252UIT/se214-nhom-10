Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:NfrLabelManagedKey = 'se214.managed'
$script:NfrLabelManagedVal = 'true'
$script:NfrLabelRoleKey = 'se214.role'
$script:NfrLabelRoleVal = 'nfr-postgres'
$script:NfrLabelDatabaseKey = 'se214.nfr.database'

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

function New-FailedLighthouseRunEntry {
    param(
        [int]$RunIndex,
        [string]$JsonLeaf,
        [string]$HtmlReportName,
        [string]$RuntimeErrorCode
    )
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
        JsonReport   = $JsonLeaf
        HtmlReport   = $HtmlReportName
        FetchTime    = $null
        RuntimeError = $RuntimeErrorCode
    }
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
        $errCode = if ($ProcessExitCode -ne 0) { "MISSING_REPORT_EXIT_$ProcessExitCode" } else { 'MISSING_REPORT' }
        return New-FailedLighthouseRunEntry -RunIndex $RunIndex -JsonLeaf $jsonLeaf -HtmlReportName $HtmlReportName -RuntimeErrorCode $errCode
    }

    # Bat loi doc hoac phan tich JSON bi ghi do (giu nguyen file goc, ghi RunPass=false de tiep tuc cac luot con lai)
    $report = $null
    try {
        $rawText = Get-Content -LiteralPath $JsonReportPath -Raw -Encoding UTF8
        if ([string]::IsNullOrWhiteSpace($rawText)) {
            $errCode = if ($ProcessExitCode -ne 0) { "EMPTY_REPORT_JSON_EXIT_$ProcessExitCode" } else { 'EMPTY_REPORT_JSON' }
            return New-FailedLighthouseRunEntry -RunIndex $RunIndex -JsonLeaf $jsonLeaf -HtmlReportName $HtmlReportName -RuntimeErrorCode $errCode
        }
        $report = $rawText | ConvertFrom-Json
    } catch {
        $errCode = if ($ProcessExitCode -ne 0) { "INVALID_REPORT_JSON_EXIT_$ProcessExitCode" } else { 'INVALID_REPORT_JSON' }
        return New-FailedLighthouseRunEntry -RunIndex $RunIndex -JsonLeaf $jsonLeaf -HtmlReportName $HtmlReportName -RuntimeErrorCode $errCode
    }

    if ($null -eq $report -or $report -is [string] -or $report -is [ValueType]) {
        $errCode = if ($ProcessExitCode -ne 0) { "INVALID_REPORT_JSON_EXIT_$ProcessExitCode" } else { 'INVALID_REPORT_JSON' }
        return New-FailedLighthouseRunEntry -RunIndex $RunIndex -JsonLeaf $jsonLeaf -HtmlReportName $HtmlReportName -RuntimeErrorCode $errCode
    }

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

function Invoke-DefaultDockerCommand {
    param([string[]]$DockerArgs)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = & docker @DockerArgs 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }
    return [pscustomobject]@{
        ExitCode = $code
        Output   = ((@($out) | ForEach-Object { $_.ToString() }) -join "`n")
    }
}

function Get-DockerContainerInspectObject {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [scriptblock]$DockerRunner
    )
    $inspectRes = & $DockerRunner @('inspect', $ContainerName)
    if ($inspectRes.ExitCode -ne 0 -or [string]::IsNullOrWhiteSpace($inspectRes.Output)) {
        throw "Khong the inspect container '$ContainerName' (exit code $($inspectRes.ExitCode)). Dung de bao ve du lieu."
    }
    $parsed = $inspectRes.Output | ConvertFrom-Json
    $containerObj = @($parsed)[0]
    if ($null -eq $containerObj) {
        throw "Du lieu docker inspect cua '$ContainerName' rong. Dung de bao ve du lieu."
    }
    return $containerObj
}

function Assert-ManagedNfrContainer {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [string]$ExpectedDatabase,
        [Parameter(Mandatory = $true)]
        [scriptblock]$DockerRunner
    )

    if ($ExpectedDatabase -notmatch '^s3_nfr_') {
        throw "Ten CSDL phai bat dau bang 's3_nfr_' de bao ve DB chinh. Gia tri nhan duoc: $ExpectedDatabase"
    }

    $containerObj = Get-DockerContainerInspectObject -ContainerName $ContainerName -DockerRunner $DockerRunner

    $config = Get-OptionalPropertyValue -Object $containerObj -PropertyName 'Config'
    $labels = Get-OptionalPropertyValue -Object $config -PropertyName 'Labels'
    $envVars = @(Get-OptionalPropertyValue -Object $config -PropertyName 'Env')

    $managedVal = Get-OptionalPropertyValue -Object $labels -PropertyName $script:NfrLabelManagedKey
    $roleVal = Get-OptionalPropertyValue -Object $labels -PropertyName $script:NfrLabelRoleKey
    $labelDbVal = Get-OptionalPropertyValue -Object $labels -PropertyName $script:NfrLabelDatabaseKey

    if ($managedVal -ne $script:NfrLabelManagedVal -or $roleVal -ne $script:NfrLabelRoleVal) {
        throw "TU CHOI thao tac len container '$ContainerName': thieu nhan quan ly NFR ($($script:NfrLabelManagedKey)=$($script:NfrLabelManagedVal), $($script:NfrLabelRoleKey)=$($script:NfrLabelRoleVal)). Day co the la container ngoai bo NFR."
    }

    if ([string]::IsNullOrWhiteSpace($labelDbVal) -or $labelDbVal -notmatch '^s3_nfr_' -or $labelDbVal -ne $ExpectedDatabase) {
        throw "TU CHOI thao tac len container '$ContainerName': nhan $($script:NfrLabelDatabaseKey)='$labelDbVal' khong khop DB du kien '$ExpectedDatabase'."
    }

    $actualPostgresDb = $null
    foreach ($entry in $envVars) {
        if ($entry -is [string] -and $entry.StartsWith('POSTGRES_DB=')) {
            $actualPostgresDb = $entry.Substring('POSTGRES_DB='.Length)
            break
        }
    }

    if ([string]::IsNullOrWhiteSpace($actualPostgresDb) -or $actualPostgresDb -notmatch '^s3_nfr_' -or $actualPostgresDb -ne $ExpectedDatabase) {
        throw "TU CHOI thao tac len container '$ContainerName': POSTGRES_DB thuc te='$actualPostgresDb' khong khop DB NFR du kien '$ExpectedDatabase'."
    }

    $stateObj = Get-OptionalPropertyValue -Object $containerObj -PropertyName 'State'
    $isRunning = [bool](Get-OptionalPropertyValue -Object $stateObj -PropertyName 'Running')

    return [pscustomobject]@{
        ContainerName = $ContainerName
        Database      = $actualPostgresDb
        IsRunning     = $isRunning
        InspectObject = $containerObj
    }
}

function Assert-NfrContainerPortBinding {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [int]$ExpectedHostPort,
        [string]$ExpectedHostIp = '127.0.0.1',
        [Parameter(Mandatory = $true)]
        [scriptblock]$DockerRunner,
        $InspectObject = $null
    )

    $containerObj = if ($null -ne $InspectObject) {
        $InspectObject
    } else {
        Get-DockerContainerInspectObject -ContainerName $ContainerName -DockerRunner $DockerRunner
    }

    $netSettings = Get-OptionalPropertyValue -Object $containerObj -PropertyName 'NetworkSettings'
    $portsObj = Get-OptionalPropertyValue -Object $netSettings -PropertyName 'Ports'
    $pgBindings = Get-OptionalPropertyValue -Object $portsObj -PropertyName '5432/tcp'

    $bindingsList = @()
    if ($null -ne $pgBindings) {
        $bindingsList = @($pgBindings | Where-Object { $null -ne $_ })
    }

    if ($bindingsList.Count -eq 0) {
        throw "TU CHOI chay Flyway: container '$ContainerName' khong co anh xa cong song cho 5432/tcp (yeu cau ${ExpectedHostIp}:${ExpectedHostPort})."
    }

    $acceptableIps = @('', '0.0.0.0', $ExpectedHostIp, 'localhost')
    $matched = $false
    $observed = @()

    foreach ($b in $bindingsList) {
        $hIp = Get-OptionalPropertyValue -Object $b -PropertyName 'HostIp'
        $hPort = Get-OptionalPropertyValue -Object $b -PropertyName 'HostPort'
        $ipText = if ($null -eq $hIp) { '' } else { [string]$hIp }
        $portText = if ($null -eq $hPort) { '' } else { [string]$hPort }
        $observed += "${ipText}:${portText}"

        if ($portText -eq ([string]$ExpectedHostPort) -and ($acceptableIps -contains $ipText)) {
            $matched = $true
        }
    }

    if (-not $matched) {
        $obsText = $observed -join ', '
        throw "TU CHOI chay Flyway: container '$ContainerName' dang anh xa 5432/tcp -> [$obsText], khong khop dia chi JDBC ${ExpectedHostIp}:${ExpectedHostPort}. Hay dung dung -HostPort hoac chay lai voi -Recreate."
    }

    return [pscustomobject]@{
        ContainerName = $ContainerName
        HostIp        = $ExpectedHostIp
        HostPort      = $ExpectedHostPort
        Bindings      = $observed
    }
}

function Ensure-NfrPostgresContainer {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [string]$Database,
        [Parameter(Mandatory = $true)]
        [string]$PgUser,
        [Parameter(Mandatory = $true)]
        [string]$PgPassword,
        [Parameter(Mandatory = $true)]
        [int]$HostPort,
        [switch]$Recreate,
        [scriptblock]$DockerRunner = ${function:Invoke-DefaultDockerCommand}
    )

    if ($Database -notmatch '^s3_nfr_') {
        throw "Ten CSDL phai bat dau bang 's3_nfr_' de bao ve DB chinh. Gia tri nhan duoc: $Database"
    }

    $psAllRes = & $DockerRunner @('ps', '-a', '--filter', "name=^/$ContainerName$", '--format', '{{.Names}}')
    if ($psAllRes.ExitCode -ne 0) {
        throw "Khong the liet ke container Docker (exit code $($psAllRes.ExitCode)): $($psAllRes.Output)"
    }
    $existingNames = @($psAllRes.Output -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne '' })
    $exists = ($existingNames -contains $ContainerName)

    if ($exists) {
        # Bat buoc xac minh container dung nhan NFR + dung DB thuc te TRUOC khi xoa hoac dung lai
        $verified = Assert-ManagedNfrContainer `
            -ContainerName $ContainerName `
            -ExpectedDatabase $Database `
            -DockerRunner $DockerRunner

        if ($Recreate) {
            Write-Host "Dang xoa container NFR da xac minh '$ContainerName' (DB=$Database)..."
            $rmRes = & $DockerRunner @('rm', '-f', $ContainerName)
            if ($rmRes.ExitCode -ne 0) {
                throw "Khong the xoa container NFR '$ContainerName' (exit code $($rmRes.ExitCode)): $($rmRes.Output)"
            }
            $exists = $false
        } elseif (-not $verified.IsRunning) {
            Write-Host "Dang khoi dong lai container NFR da xac minh '$ContainerName'..."
            $startRes = & $DockerRunner @('start', $ContainerName)
            if ($startRes.ExitCode -ne 0) {
                throw "Khong the khoi dong container NFR '$ContainerName' (exit code $($startRes.ExitCode)): $($startRes.Output)"
            }
            # Xac minh lai anh xa cong 5432/tcp thuc te sau khi container khoi dong lai
            [void](Assert-NfrContainerPortBinding `
                -ContainerName $ContainerName `
                -ExpectedHostPort $HostPort `
                -ExpectedHostIp '127.0.0.1' `
                -DockerRunner $DockerRunner)
            return 'started'
        } else {
            # Container dang chay: xac minh anh xa cong 5432/tcp thuc te truoc khi cho chay Flyway
            [void](Assert-NfrContainerPortBinding `
                -ContainerName $ContainerName `
                -ExpectedHostPort $HostPort `
                -ExpectedHostIp '127.0.0.1' `
                -DockerRunner $DockerRunner `
                -InspectObject $verified.InspectObject)
            return 'already_running'
        }
    }

    if (-not $exists) {
        Write-Host "Dang tao container PostgreSQL 17 '$ContainerName' (port $HostPort, DB $Database)..."
        $runRes = & $DockerRunner @(
            'run', '-d',
            '--name', $ContainerName,
            '--label', "$($script:NfrLabelManagedKey)=$($script:NfrLabelManagedVal)",
            '--label', "$($script:NfrLabelRoleKey)=$($script:NfrLabelRoleVal)",
            '--label', "$($script:NfrLabelDatabaseKey)=$Database",
            '-p', "127.0.0.1:${HostPort}:5432",
            '-e', "POSTGRES_DB=$Database",
            '-e', "POSTGRES_USER=$PgUser",
            '-e', "POSTGRES_PASSWORD=$PgPassword",
            'postgres:17'
        )
        if ($runRes.ExitCode -ne 0) {
            throw "Khong the khoi chay container postgres:17 (exit code $($runRes.ExitCode)): $($runRes.Output)"
        }
        [void](Assert-NfrContainerPortBinding `
            -ContainerName $ContainerName `
            -ExpectedHostPort $HostPort `
            -ExpectedHostIp '127.0.0.1' `
            -DockerRunner $DockerRunner)
        return $(if ($Recreate) { 'recreated' } else { 'created' })
    }
}

function Invoke-NfrPostgresSetup {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [string]$Database,
        [Parameter(Mandatory = $true)]
        [string]$PgUser,
        [Parameter(Mandatory = $true)]
        [string]$PgPassword,
        [Parameter(Mandatory = $true)]
        [int]$HostPort,
        [switch]$Recreate,
        [switch]$SkipSeed,
        [Parameter(Mandatory = $true)]
        [string]$BackendDir,
        [Parameter(Mandatory = $true)]
        [string]$SeedSqlPath,
        [Parameter(Mandatory = $true)]
        [string]$VerifySqlPath,
        [scriptblock]$DockerRunner = ${function:Invoke-DefaultDockerCommand},
        [scriptblock]$FlywayRunner = $null,
        [scriptblock]$ReadyCheckRunner = $null
    )

    $action = Ensure-NfrPostgresContainer `
        -ContainerName $ContainerName `
        -Database $Database `
        -PgUser $PgUser `
        -PgPassword $PgPassword `
        -HostPort $HostPort `
        -Recreate:$Recreate `
        -DockerRunner $DockerRunner

    Write-Host 'Dang cho PostgreSQL 17 san sang...'
    if ($null -ne $ReadyCheckRunner) {
        & $ReadyCheckRunner $ContainerName $PgUser $Database
    } else {
        $ready = $false
        for ($attempt = 1; $attempt -le 30; $attempt++) {
            $r = & $DockerRunner @('exec', $ContainerName, 'pg_isready', '-U', $PgUser, '-d', $Database)
            if ($r.ExitCode -eq 0) {
                $ready = $true
                break
            }
            Start-Sleep -Seconds 1
        }
        if (-not $ready) {
            throw "PostgreSQL trong container '$ContainerName' khong san sang sau 30 giay."
        }
    }

    $jdbcUrl = "jdbc:postgresql://127.0.0.1:${HostPort}/${Database}"
    Write-Host 'Dang chay Flyway migrate + validate tu backend (mvnw.cmd)...'
    if ($null -ne $FlywayRunner) {
        & $FlywayRunner $jdbcUrl $PgUser $PgPassword $BackendDir
    } else {
        $prevUrl = $env:FLYWAY_DB_URL
        $prevUser = $env:FLYWAY_DB_USERNAME
        $prevPass = $env:FLYWAY_DB_PASSWORD
        try {
            $env:FLYWAY_DB_URL = $jdbcUrl
            $env:FLYWAY_DB_USERNAME = $PgUser
            $env:FLYWAY_DB_PASSWORD = $PgPassword

            Push-Location $BackendDir
            try {
                & .\mvnw.cmd --batch-mode flyway:migrate flyway:validate | Out-Host
                if ($LASTEXITCODE -ne 0) {
                    throw "Flyway migrate/validate that bai (exit code $LASTEXITCODE)."
                }
            } finally {
                Pop-Location
            }
        } finally {
            $env:FLYWAY_DB_URL = $prevUrl
            $env:FLYWAY_DB_USERNAME = $prevUser
            $env:FLYWAY_DB_PASSWORD = $prevPass
        }
    }

    if (-not $SkipSeed) {
        [Console]::OutputEncoding = [System.Text.Encoding]::UTF8

        function Invoke-LocalSqlInContainer {
            param([string]$LocalSqlPath, [string]$RemoteName)
            $remotePath = "/tmp/$RemoteName"
            $cpRes = & $DockerRunner @('cp', $LocalSqlPath, "${ContainerName}:${remotePath}")
            if ($cpRes.ExitCode -ne 0) {
                throw "Khong the sao chep $LocalSqlPath vao container $ContainerName (exit code $($cpRes.ExitCode)): $($cpRes.Output)"
            }
            try {
                $execRes = & $DockerRunner @('exec', '-e', 'PGCLIENTENCODING=UTF8', $ContainerName, 'psql', '-X', '-v', 'ON_ERROR_STOP=1', '-U', $PgUser, '-d', $Database, '-f', $remotePath)
                if (-not [string]::IsNullOrWhiteSpace($execRes.Output)) {
                    Write-Host $execRes.Output
                }
                if ($execRes.ExitCode -ne 0) {
                    throw "Chay SQL '$RemoteName' that bai (exit code $($execRes.ExitCode))."
                }
            } finally {
                [void](& $DockerRunner @('exec', $ContainerName, 'rm', '-f', $remotePath))
            }
        }

        Write-Host "Dang chay seed NFR ($SeedSqlPath)..."
        Invoke-LocalSqlInContainer -LocalSqlPath $SeedSqlPath -RemoteName 'seed-nfr-sprint-3.sql'

        Write-Host "Dang chay kiem tra phan bo dataset ($VerifySqlPath)..."
        Invoke-LocalSqlInContainer -LocalSqlPath $VerifySqlPath -RemoteName 'verify-nfr-dataset.sql'
    }

    return [pscustomobject]@{
        Action        = $action
        ContainerName = $ContainerName
        Database      = $Database
        JdbcUrl       = $jdbcUrl
    }
}

function Invoke-NfrDatasetRollbackProbe {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [string]$PgUser,
        [Parameter(Mandatory = $true)]
        [string]$Database,
        [Parameter(Mandatory = $true)]
        [string]$VerifyDoBlock,
        [Parameter(Mandatory = $true)]
        [string]$MutationSql,
        [Parameter(Mandatory = $true)]
        [string]$TempRoot,
        [scriptblock]$DockerRunner = ${function:Invoke-DefaultDockerCommand}
    )

    $probeSql = "BEGIN;`n$MutationSql`n$VerifyDoBlock`nROLLBACK;`n"
    $probeFile = Join-Path $TempRoot ('probe-' + [Guid]::NewGuid().ToString('N') + '.sql')
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($probeFile, $probeSql, $utf8NoBom)
    $remotePath = '/tmp/nfr-verify-probe.sql'

    $cpRes = & $DockerRunner @('cp', $probeFile, "${ContainerName}:${remotePath}")
    if ($cpRes.ExitCode -ne 0) {
        throw "Khong the sao chep file probe SQL vao container '$ContainerName' (exit code $($cpRes.ExitCode)): $($cpRes.Output)"
    }
    try {
        return & $DockerRunner @('exec', '-e', 'PGCLIENTENCODING=UTF8', $ContainerName, 'psql', '-X', '-v', 'ON_ERROR_STOP=1', '-U', $PgUser, '-d', $Database, '-f', $remotePath)
    } finally {
        [void](& $DockerRunner @('exec', $ContainerName, 'rm', '-f', $remotePath))
    }
}

Export-ModuleMember -Function @(
    'Get-OptionalPropertyValue',
    'ConvertTo-ValidNonNegativeDouble',
    'Get-AuditNumericValue',
    'Format-MetricForMarkdown',
    'ConvertFrom-LighthouseReportJson',
    'Write-Nfr02Summary',
    'Invoke-DefaultDockerCommand',
    'Assert-ManagedNfrContainer',
    'Assert-NfrContainerPortBinding',
    'Ensure-NfrPostgresContainer',
    'Invoke-NfrPostgresSetup',
    'Invoke-NfrDatasetRollbackProbe'
)
