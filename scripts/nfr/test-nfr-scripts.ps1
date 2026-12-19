<#
.SYNOPSIS
    Bo kiem thu tu dong cho cac script NFR (S3-13):
      - LH-01..LH-06 : Bao cao Lighthouse thieu runtimeError, bien nguong 1500/2500 vs 1500.04/2500.04,
                       LCP null + NO_LCP, va bao cao JSON bi ghi do (khong lam dung vong lap/mat bang tong hop).
      - DK-01..DK-07 : Bao ve container Docker bang nhan NFR, POSTGRES_DB va anh xa cong 5432/tcp
                       (chan sai cong cho ca container dang chay lan vua khoi dong lai, khong goi Flyway).
      - CFG-01..CFG-02 : Xac nhan giu nguyen -DockerContainer, -Database, -PgUser tuy chinh trong lenh docker exec/cp.
      - EV-01..EV-05 : Doi chieu anh Lighthouse, cau hinh k6 va SHA-256 cua bang chung S3-15.
      - SQL-01..SQL-07 (tuy chon -IncludePostgresTests) : Kiem thu am tinh/duong tinh verify-nfr-dataset.sql
                       trong transaction ROLLBACK tren PostgreSQL 17.

.EXAMPLE
    .\scripts\nfr\test-nfr-scripts.ps1
    .\scripts\nfr\test-nfr-scripts.ps1 -IncludePostgresTests
    .\scripts\nfr\test-nfr-scripts.ps1 -IncludePostgresTests -DockerContainer custom-test -Database s3_nfr_custom -PgUser nfr_test
#>
[CmdletBinding()]
param(
    [switch]$IncludePostgresTests,
    [string]$DockerContainer = 'se214-nfr-postgres',
    [string]$Database = 's3_nfr_load',
    [string]$PgUser = 'se214_nfr'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Nap module dung chung (khong co param block -> khong bao gio ghi de $DockerContainer/$Database/$PgUser)
Import-Module (Join-Path $PSScriptRoot 'NfrHelpers.psm1') -Force -DisableNameChecking

$script:Passed = 0
$script:Failed = 0

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "ASSERTION FAILED: $Message"
    }
}

function Assert-Equal {
    param($Expected, $Actual, [string]$Message)
    if ($Expected -ne $Actual) {
        throw "ASSERTION FAILED: $Message (Expected='$Expected', Actual='$Actual')"
    }
}

function Invoke-TestCase {
    param([string]$Name, [scriptblock]$Body)
    try {
        & $Body
        $script:Passed++
        Write-Host "[PASS] $Name"
    } catch {
        $script:Failed++
        Write-Host "[FAIL] $Name -> $($_.Exception.Message)"
    }
}

function Write-MockLighthouseJson {
    param(
        [string]$Path,
        $Fcp,
        $Lcp,
        [double]$Tbt = 45.2,
        [double]$Cls = 0.012,
        $Score = 0.92,
        [bool]$IncludeRuntimeError = $false,
        [string]$RuntimeErrorCode = ''
    )
    $obj = [ordered]@{
        fetchTime  = '2026-12-14T10:00:00.000Z'
        audits     = [ordered]@{
            'first-contentful-paint'   = [ordered]@{ numericValue = $Fcp }
            'largest-contentful-paint' = [ordered]@{ numericValue = $Lcp }
            'total-blocking-time'      = [ordered]@{ numericValue = $Tbt }
            'cumulative-layout-shift'  = [ordered]@{ numericValue = $Cls }
        }
        categories = [ordered]@{
            performance = [ordered]@{ score = $Score }
        }
    }
    if ($IncludeRuntimeError) {
        $obj['runtimeError'] = [ordered]@{
            code    = $RuntimeErrorCode
            message = "Mock runtime error: $RuntimeErrorCode"
        }
    }
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, ($obj | ConvertTo-Json -Depth 6), $utf8NoBom)
}

$tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ('se214-nfr-tests-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $tempRoot -Force | Out-Null

try {
    Write-Host '=== 1. KIEM THU LIGHTHOUSE PARSER, SO NGUONG & JSON BI GHI DO ==='

    Invoke-TestCase 'LH-01: 5 bao cao thanh cong KHONG co truong runtimeError -> du 5 luot trong JSON & Markdown' {
        $dir = Join-Path $tempRoot 'lh-01'
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
        $entries = @()
        for ($i = 1; $i -le 5; $i++) {
            $rp = Join-Path $dir ("run-{0:D2}.report.json" -f $i)
            Write-MockLighthouseJson -Path $rp -Fcp (1100.0 + $i * 50) -Lcp (1900.0 + $i * 80) -IncludeRuntimeError $false
            $entries += ConvertFrom-LighthouseReportJson -RunIndex $i -JsonReportPath $rp
        }
        $written = Write-Nfr02Summary -RunDir $dir -RunId 'test-lh-01' -TargetUrl 'https://localhost/tin-dang/test' `
            -ListingId 'test-id' -GitCommit 'abc123' -LighthouseVersion '13.8.0' -PlannedRuns 5 -Results $entries

        $jsonObj = Get-Content -LiteralPath $written.SummaryJsonPath -Raw -Encoding UTF8 | ConvertFrom-Json
        $mdText = Get-Content -LiteralPath $written.SummaryMdPath -Raw -Encoding UTF8

        Assert-Equal 5 @($jsonObj.runs).Count 'JSON phai co du 5 luot'
        Assert-Equal $true $jsonObj.allRunsPassed 'Toan bo 5 luot hop le phai DAT'
        for ($i = 1; $i -le 5; $i++) {
            $leaf = ("run-{0:D2}.report.json" -f $i)
            Assert-True ($mdText.Contains($leaf)) "Markdown thieu luot $leaf"
            Assert-Equal $null $jsonObj.runs[$i - 1].RuntimeError "Luot $i khong duoc co RuntimeError"
        }
        Assert-True ($mdText.Contains('Ket luan toan bo 5 luot:** DAT')) 'Markdown phai ket luan DAT'
    }

    Invoke-TestCase 'LH-02: Dung moc nguong (FCP=1500.0, LCP=2500.0) -> DAT' {
        $dir = Join-Path $tempRoot 'lh-02'
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
        $rp = Join-Path $dir 'run-01.report.json'
        Write-MockLighthouseJson -Path $rp -Fcp 1500.0 -Lcp 2500.0 -IncludeRuntimeError $false
        $entry = ConvertFrom-LighthouseReportJson -RunIndex 1 -JsonReportPath $rp
        Assert-Equal $true $entry.FcpPass 'FCP=1500.0 phai DAT'
        Assert-Equal $true $entry.LcpPass 'LCP=2500.0 phai DAT'
        Assert-Equal $true $entry.RunPass 'Run dung nguong phai DAT'
    }

    Invoke-TestCase 'LH-03: Vuot nguong 0.04 ms (FCP=1500.04, LCP=2500.04) -> KHONG DAT (khong lam tron truoc so nguong)' {
        $dir = Join-Path $tempRoot 'lh-03'
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
        $rp = Join-Path $dir 'run-01.report.json'
        Write-MockLighthouseJson -Path $rp -Fcp 1500.04 -Lcp 2500.04 -IncludeRuntimeError $false
        $entry = ConvertFrom-LighthouseReportJson -RunIndex 1 -JsonReportPath $rp
        Assert-Equal $false $entry.FcpPass 'FCP=1500.04 KHONG duoc dat du lam tron 1 so thap phan thanh 1500'
        Assert-Equal $false $entry.LcpPass 'LCP=2500.04 KHONG duoc dat du lam tron 1 so thap phan thanh 2500'
        Assert-Equal $false $entry.RunPass 'Run vuot 0.04 ms phai KHONG DAT'

        $written = Write-Nfr02Summary -RunDir $dir -RunId 'test-lh-03' -TargetUrl 'https://localhost/tin-dang/test' `
            -ListingId 'test-id' -GitCommit 'abc123' -LighthouseVersion '13.8.0' -PlannedRuns 1 -Results @($entry)
        $mdText = Get-Content -LiteralPath $written.SummaryMdPath -Raw -Encoding UTF8
        Assert-Equal $false $written.Summary.allRunsPassed 'Tong hop phai KHONG DAT'
        Assert-True ($mdText.Contains('1500.04') -and $mdText.Contains('2500.04')) 'Markdown phai hien thi gia tri goc 1500.04/2500.04 khi vuot nguong nhe'
    }

    Invoke-TestCase 'LH-04: Bao cao co runtimeError=NO_LCP va LCP=null -> giu lai luot loi trong bao cao va KHONG DAT' {
        $dir = Join-Path $tempRoot 'lh-04'
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
        $entries = @()
        for ($i = 1; $i -le 4; $i++) {
            $rp = Join-Path $dir ("run-{0:D2}.report.json" -f $i)
            Write-MockLighthouseJson -Path $rp -Fcp 1200.0 -Lcp 2100.0 -IncludeRuntimeError $false
            $entries += ConvertFrom-LighthouseReportJson -RunIndex $i -JsonReportPath $rp
        }
        $errPath = Join-Path $dir 'run-05.report.json'
        Write-MockLighthouseJson -Path $errPath -Fcp 1200.0 -Lcp $null -Score $null -IncludeRuntimeError $true -RuntimeErrorCode 'NO_LCP'
        $errEntry = ConvertFrom-LighthouseReportJson -RunIndex 5 -JsonReportPath $errPath
        $entries += $errEntry

        Assert-Equal $null $errEntry.LcpRawMs 'LCP null khong duoc ep thanh 0'
        Assert-Equal $null $errEntry.LcpMs 'LCP hien thi phai la null'
        Assert-Equal 'NO_LCP' $errEntry.RuntimeError 'Phai giu dung ma loi NO_LCP'
        Assert-Equal $false $errEntry.LcpPass 'LCP null phai KHONG DAT'
        Assert-Equal $false $errEntry.RunPass 'Luot co NO_LCP phai KHONG DAT'

        $written = Write-Nfr02Summary -RunDir $dir -RunId 'test-lh-04' -TargetUrl 'https://localhost/tin-dang/test' `
            -ListingId 'test-id' -GitCommit 'abc123' -LighthouseVersion '13.8.0' -PlannedRuns 5 -Results $entries
        Assert-Equal 5 @($written.Summary.runs).Count 'Phai giu du ca 5 luot ke ca luot loi'
        Assert-Equal 4 $written.Summary.validLcpRuns 'Chi co 4 luot co LCP hop le'
        Assert-Equal $false $written.Summary.allRunsPassed 'Co 1 luot NO_LCP thi tong ket phai KHONG DAT'
        $mdText = Get-Content -LiteralPath $written.SummaryMdPath -Raw -Encoding UTF8
        Assert-True ($mdText.Contains('NO_LCP') -and $mdText.Contains('N/A') -and $mdText.Contains('KHONG DAT')) 'Markdown phai ghi ro NO_LCP, N/A va KHONG DAT'
    }

    Invoke-TestCase 'LH-05: Co runtimeError (FAILED_DOCUMENT_REQUEST) du so do nho -> van KHONG DAT' {
        $dir = Join-Path $tempRoot 'lh-05'
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
        $rp = Join-Path $dir 'run-01.report.json'
        Write-MockLighthouseJson -Path $rp -Fcp 500.0 -Lcp 800.0 -IncludeRuntimeError $true -RuntimeErrorCode 'FAILED_DOCUMENT_REQUEST'
        $entry = ConvertFrom-LighthouseReportJson -RunIndex 1 -JsonReportPath $rp
        Assert-Equal $false $entry.RunPass 'Co runtimeError phai KHONG DAT'
        Assert-Equal 'FAILED_DOCUMENT_REQUEST' $entry.RuntimeError 'Phai luu dung ma runtimeError'
    }

    Invoke-TestCase 'LH-06: 5 luot co luot 2 bi cat JSON ({"audits":{) kem exit=1 -> giu file goc, du 5 dong JSON/MD va allRunsPassed=false' {
        $dir = Join-Path $tempRoot 'lh-06'
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
        $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
        $entries = @()
        for ($i = 1; $i -le 5; $i++) {
            $rp = Join-Path $dir ("run-{0:D2}.report.json" -f $i)
            if ($i -eq 2) {
                [System.IO.File]::WriteAllText($rp, '{"audits":{', $utf8NoBom)
                $entries += ConvertFrom-LighthouseReportJson -RunIndex $i -JsonReportPath $rp -ProcessExitCode 1
            } else {
                Write-MockLighthouseJson -Path $rp -Fcp 1150.0 -Lcp 2050.0 -IncludeRuntimeError $false
                $entries += ConvertFrom-LighthouseReportJson -RunIndex $i -JsonReportPath $rp -ProcessExitCode 0
            }
        }

        $truncatedContent = Get-Content -LiteralPath (Join-Path $dir 'run-02.report.json') -Raw -Encoding UTF8
        Assert-Equal '{"audits":{' $truncatedContent 'Phai giu nguyen file bao cao goc bi ghi do'
        Assert-Equal $false $entries[1].RunPass 'Luot 2 bi cat JSON phai KHONG DAT'
        Assert-Equal 'INVALID_REPORT_JSON_EXIT_1' $entries[1].RuntimeError 'Luot 2 phai ghi ro ly do INVALID_REPORT_JSON_EXIT_1'

        $written = Write-Nfr02Summary -RunDir $dir -RunId 'test-lh-06' -TargetUrl 'https://localhost/tin-dang/test' `
            -ListingId 'test-id' -GitCommit 'abc123' -LighthouseVersion '13.8.0' -PlannedRuns 5 -Results $entries
        $jsonObj = Get-Content -LiteralPath $written.SummaryJsonPath -Raw -Encoding UTF8 | ConvertFrom-Json
        $mdText = Get-Content -LiteralPath $written.SummaryMdPath -Raw -Encoding UTF8

        Assert-Equal 5 @($jsonObj.runs).Count 'JSON phai co du 5 luot du luot 2 loi JSON'
        Assert-Equal 4 $jsonObj.validFcpRuns '4/5 luot co FCP hop le'
        Assert-Equal 4 $jsonObj.validLcpRuns '4/5 luot co LCP hop le'
        Assert-Equal $false $jsonObj.allRunsPassed 'allRunsPassed phai la false'
        for ($i = 1; $i -le 5; $i++) {
            $leaf = ("run-{0:D2}.report.json" -f $i)
            Assert-True ($mdText.Contains($leaf)) "Markdown phai chua du luot $leaf"
        }
        Assert-True ($mdText.Contains('INVALID_REPORT_JSON_EXIT_1') -and $mdText.Contains('Ket luan toan bo 5 luot:** KHONG DAT')) 'Markdown phai ghi ly do luot 2 va ket luan KHONG DAT'
    }

    Write-Host ''
    Write-Host '=== 2. KIEM THU BAO VE CONTAINER DOCKER NFR & ANH XA CONG 5432/TCP ==='

    function New-MockDockerRunner {
        param(
            [string]$ExistingContainerName,
            [string[]]$InspectResponses,
            [System.Collections.Generic.List[string]]$RecordedCalls
        )
        $state = [pscustomobject]@{ InspectIdx = 0 }
        return {
            param([string[]]$DockerArgs)
            $RecordedCalls.Add(($DockerArgs -join ' '))
            $cmd = $DockerArgs[0]
            if ($cmd -eq 'ps') {
                return [pscustomobject]@{ ExitCode = 0; Output = $ExistingContainerName }
            }
            if ($cmd -eq 'inspect') {
                $idx = [Math]::Min($state.InspectIdx, $InspectResponses.Count - 1)
                $state.InspectIdx++
                return [pscustomobject]@{ ExitCode = 0; Output = $InspectResponses[$idx] }
            }
            return [pscustomobject]@{ ExitCode = 0; Output = 'ok' }
        }.GetNewClosure()
    }

    Invoke-TestCase 'DK-01: -Recreate container trung ten NHUNG thieu nhan NFR -> CHAN va KHONG goi rm -f' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspect = '[{"Config":{"Labels":{"com.example.project":"other"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":true}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'other-project-db' -InspectResponses @($inspect) -RecordedCalls $calls
        $threw = $false
        try {
            Ensure-NfrPostgresContainer -ContainerName 'other-project-db' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
                -PgPassword 'pw' -HostPort 55433 -Recreate -DockerRunner $runner | Out-Null
        } catch {
            $threw = $true
        }
        Assert-True $threw 'Phai bao loi khi container thieu nhan NFR'
        Assert-True (@($calls | Where-Object { $_ -like 'rm *' }).Count -eq 0) 'Tuyet doi khong duoc goi docker rm khi thieu nhan'
        Assert-True (@($calls | Where-Object { $_ -like 'inspect *' }).Count -eq 1) 'Phai goi docker inspect truoc khi xoa'
    }

    Invoke-TestCase 'DK-02: -Recreate container co nhan NFR NHUNG sai POSTGRES_DB -> CHAN va KHONG goi rm -f' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspect = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=production_db"]},"State":{"Running":true}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectResponses @($inspect) -RecordedCalls $calls
        $threw = $false
        try {
            Ensure-NfrPostgresContainer -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
                -PgPassword 'pw' -HostPort 55433 -Recreate -DockerRunner $runner | Out-Null
        } catch {
            $threw = $true
        }
        Assert-True $threw 'Phai bao loi khi POSTGRES_DB thuc te sai (production_db != s3_nfr_load)'
        Assert-True (@($calls | Where-Object { $_ -like 'rm *' }).Count -eq 0) 'Tuyet doi khong duoc goi docker rm khi sai DB'
    }

    Invoke-TestCase 'DK-03: Dung lai container (khong -Recreate) thieu nhan NFR -> CHAN va KHONG goi start/rm' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspect = '[{"Config":{"Labels":{},"Env":["POSTGRES_DB=other_app"]},"State":{"Running":false}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'other-project-db' -InspectResponses @($inspect) -RecordedCalls $calls
        $threw = $false
        try {
            Ensure-NfrPostgresContainer -ContainerName 'other-project-db' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
                -PgPassword 'pw' -HostPort 55433 -DockerRunner $runner | Out-Null
        } catch {
            $threw = $true
        }
        Assert-True $threw 'Phai bao loi khi dung lai container ngoai bo NFR'
        Assert-True (@($calls | Where-Object { $_ -like 'start *' -or $_ -like 'rm *' }).Count -eq 0) 'Khong duoc start hay rm container ngoai'
    }

    Invoke-TestCase 'DK-04: -Recreate container NFR hop le (du nhan + dung DB + dung cong) -> CHO PHEP rm -f va tao lai kem du 3 nhan' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspectStopped = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load","POSTGRES_USER=se214_nfr"]},"State":{"Running":false}}]'
        $inspectCreated = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":true},"NetworkSettings":{"Ports":{"5432/tcp":[{"HostIp":"127.0.0.1","HostPort":"55433"}]}}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectResponses @($inspectStopped, $inspectCreated) -RecordedCalls $calls
        $action = Ensure-NfrPostgresContainer -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
            -PgPassword 'pw' -HostPort 55433 -Recreate -DockerRunner $runner
        Assert-Equal 'recreated' $action 'Phai tra ve trang thai recreated'
        Assert-Equal 1 (@($calls | Where-Object { $_ -eq 'rm -f se214-nfr-postgres' }).Count) 'Phai goi rm -f dung 1 lan'
        $runCall = @($calls | Where-Object { $_ -like 'run -d *' })[0]
        Assert-True ($null -ne $runCall) 'Phai goi docker run -d tao lai'
        Assert-True ($runCall.Contains('se214.managed=true') -and $runCall.Contains('se214.role=nfr-postgres') -and $runCall.Contains('se214.nfr.database=s3_nfr_load')) 'docker run phai gan du 3 nhan NFR'
    }

    Invoke-TestCase 'DK-05: Container NFR hop le dang dung, start len dung cong 55433 -> start lai va KHONG goi rm -f' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspectStopped = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":false}}]'
        $inspectStarted = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":true},"NetworkSettings":{"Ports":{"5432/tcp":[{"HostIp":"0.0.0.0","HostPort":"55433"}]}}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectResponses @($inspectStopped, $inspectStarted) -RecordedCalls $calls
        $action = Ensure-NfrPostgresContainer -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
            -PgPassword 'pw' -HostPort 55433 -DockerRunner $runner
        Assert-Equal 'started' $action 'Phai tra ve trang thai started'
        Assert-Equal 1 (@($calls | Where-Object { $_ -eq 'start se214-nfr-postgres' }).Count) 'Phai goi docker start'
        Assert-Equal 0 (@($calls | Where-Object { $_ -like 'rm *' }).Count) 'Khong duoc goi rm -f khi khong truyen -Recreate'
    }

    Invoke-TestCase 'DK-06: Container NFR DANG CHAY nhung anh xa 5432/tcp -> 55434 (yeu cau 55433) -> DUNG va KHONG goi Flyway' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspectWrongPort = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":true},"NetworkSettings":{"Ports":{"5432/tcp":[{"HostIp":"0.0.0.0","HostPort":"55434"}]}}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectResponses @($inspectWrongPort) -RecordedCalls $calls
        $flywayState = [pscustomobject]@{ Called = $false }
        $flywaySpy = { param($u, $usr, $pw, $dir) $flywayState.Called = $true }.GetNewClosure()
        $readySpy = { param($c, $u, $d) }

        $threw = $false
        try {
            Invoke-NfrPostgresSetup -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
                -PgPassword 'pw' -HostPort 55433 -SkipSeed -BackendDir $tempRoot -SeedSqlPath $tempRoot -VerifySqlPath $tempRoot `
                -DockerRunner $runner -FlywayRunner $flywaySpy -ReadyCheckRunner $readySpy | Out-Null
        } catch {
            $threw = $true
        }
        Assert-True $threw 'Phai chan khi container dang chay khac cong 55434 != 55433'
        Assert-Equal $false $flywayState.Called 'Tuyet doi khong duoc goi Flyway khi anh xa cong 5432/tcp khong khop'
    }

    Invoke-TestCase 'DK-07: Container NFR VUA KHOI DONG LAI anh xa 5432/tcp -> 55434 (yeu cau 55433) -> DUNG va KHONG goi Flyway' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspectStopped = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":false},"NetworkSettings":{"Ports":{}}}]'
        $inspectStartedWrongPort = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":true},"NetworkSettings":{"Ports":{"5432/tcp":[{"HostIp":"127.0.0.1","HostPort":"55434"}]}}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectResponses @($inspectStopped, $inspectStartedWrongPort) -RecordedCalls $calls
        $flywayState = [pscustomobject]@{ Called = $false }
        $flywaySpy = { param($u, $usr, $pw, $dir) $flywayState.Called = $true }.GetNewClosure()
        $readySpy = { param($c, $u, $d) }

        $threw = $false
        try {
            Invoke-NfrPostgresSetup -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
                -PgPassword 'pw' -HostPort 55433 -SkipSeed -BackendDir $tempRoot -SeedSqlPath $tempRoot -VerifySqlPath $tempRoot `
                -DockerRunner $runner -FlywayRunner $flywaySpy -ReadyCheckRunner $readySpy | Out-Null
        } catch {
            $threw = $true
        }
        Assert-True $threw 'Phai chan khi container vua start len co cong 55434 != 55433'
        Assert-Equal $false $flywayState.Called 'Tuyet doi khong duoc goi Flyway khi cong sau start khong khop'
    }

    Write-Host ''
    Write-Host '=== 3. KIEM THU GIU NGUYEN THAM SO TUY CHINH CHO DOCKER EXEC (P2 #2) ==='

    Invoke-TestCase 'CFG-01: Truyen -DockerContainer custom-test -Database s3_nfr_custom -PgUser nfr_test -> giu nguyen trong docker cp/exec' {
        $recorded = New-Object System.Collections.Generic.List[string]
        $mockDocker = {
            param([string[]]$DockerArgs)
            $recorded.Add(($DockerArgs -join ' '))
            return [pscustomobject]@{ ExitCode = 0; Output = 'NOTICE:  VERIFY PASS' }
        }.GetNewClosure()

        $probeRes = Invoke-NfrDatasetRollbackProbe `
            -ContainerName 'custom-test' `
            -PgUser 'nfr_test' `
            -Database 's3_nfr_custom' `
            -VerifyDoBlock 'DO $$ BEGIN RAISE NOTICE ''VERIFY PASS''; END $$;' `
            -MutationSql '-- test' `
            -TempRoot $tempRoot `
            -DockerRunner $mockDocker

        Assert-Equal 0 $probeRes.ExitCode 'Probe gia lap phai tra exit code 0'
        $cpCall = @($recorded | Where-Object { $_ -like 'cp *' })[0]
        $execCall = @($recorded | Where-Object { $_ -like 'exec -e PGCLIENTENCODING=UTF8 *' })[0]
        Assert-True ($null -ne $cpCall -and $cpCall.Contains('custom-test:/tmp/nfr-verify-probe.sql')) "docker cp phai giu dung container custom-test. Thuc te: $cpCall"
        Assert-True ($null -ne $execCall -and $execCall.Contains('custom-test psql') -and $execCall.Contains('-U nfr_test') -and $execCall.Contains('-d s3_nfr_custom')) "docker exec phai giu dung custom-test, -U nfr_test, -d s3_nfr_custom. Thuc te: $execCall"
    }

    if (-not $env:S3_NFR_TEST_CHILD) {
        Invoke-TestCase 'CFG-02: Chay truc tiep test-nfr-scripts.ps1 voi -DockerContainer/-Database/-PgUser tuy chinh -> docker exec nhan dung tham so tuy chinh' {
            $fakeBinDir = Join-Path $tempRoot 'fake-docker-bin'
            New-Item -ItemType Directory -Path $fakeBinDir -Force | Out-Null
            $logFile = Join-Path $tempRoot 'fake-docker-args.log'
            $fakeDockerCmd = Join-Path $fakeBinDir 'docker.cmd'
            $cmdBody = @"
@echo off
echo %*>>"$logFile"
echo NOTICE:  VERIFY PASS
exit /b 0
"@
            [System.IO.File]::WriteAllText($fakeDockerCmd, $cmdBody, [System.Text.Encoding]::ASCII)

            $prevPath = $env:PATH
            $prevChild = $env:S3_NFR_TEST_CHILD
            $prevEap = $ErrorActionPreference
            try {
                $env:PATH = "$fakeBinDir;$prevPath"
                $env:S3_NFR_TEST_CHILD = '1'
                $ErrorActionPreference = 'Continue'
                $currentShell = (Get-Process -Id $PID).Path
                & $currentShell -NoProfile -ExecutionPolicy Bypass -File $PSCommandPath `
                    -IncludePostgresTests `
                    -DockerContainer 'custom-test' `
                    -Database 's3_nfr_custom' `
                    -PgUser 'nfr_test' | Out-Null
            } finally {
                $ErrorActionPreference = $prevEap
                $env:PATH = $prevPath
                $env:S3_NFR_TEST_CHILD = $prevChild
            }

            Assert-True (Test-Path -LiteralPath $logFile) 'Fake docker phai duoc goi va ghi log doi so'
            $logged = Get-Content -LiteralPath $logFile -Raw
            Assert-True ($logged.Contains('custom-test psql') -and $logged.Contains('-U nfr_test') -and $logged.Contains('-d s3_nfr_custom')) `
                "test-nfr-scripts.ps1 phai truyen dung custom-test, -U nfr_test, -d s3_nfr_custom toi docker exec. Log: $logged"
            Assert-True (-not $logged.Contains('-U se214_nfr') -and -not $logged.Contains('-d s3_nfr_load')) `
                "Khong duoc roi ve gia tri mac dinh se214_nfr / s3_nfr_load. Log: $logged"
        }
    }

    Write-Host ''
    Write-Host '=== 4. KIEM THU BANG CHUNG S3-15 ==='

    $repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
    $evidenceDir = Join-Path $repoRoot 'docs/kiem-thu/bang-chung-nfr-s3-15'
    $manifestName = 's3-15-run-manifest.json'
    $manifestPath = Join-Path $evidenceDir $manifestName
    $utf8NoBom = [System.Text.UTF8Encoding]::new($false)

    Invoke-TestCase 'EV-01: Doi chieu 10 luot Lighthouse va trang thai tung anh -> 4/5 + 5/5' {
        $result = Test-Nfr02ImageEvidence -EvidenceDir $evidenceDir
        Assert-True $result.passed ($result.errors -join ', ')
        Assert-Equal 2 $result.batches.Count 'Phai co du hai lo'
        foreach ($i in 0,1) {
            $batch = $result.batches[$i]
            Assert-Equal 5 $batch.totalRuns 'Moi lo phai co 5 luot'
            Assert-Equal (4 + $i) $batch.validImageRuns 'So luot du 8 anh HTTP 200'
            Assert-Equal (4 + $i) $batch.acceptedPassingRuns 'So luot dat ca chi so va anh'
            Assert-Equal ($i -eq 1) $batch.batchPassedAllFive 'Chi lo 2 dat 5/5'
        }
        Assert-Equal 10 $result.totalRuns 'Tong so luot doi chieu'
        Assert-Equal 9 $result.totalAcceptedPassingRuns 'Phai dat 9/10 luot'
    }

    Invoke-TestCase 'EV-02: FCP/LCP dat nhung 1 anh HTTP 503 -> lo 2 chi dat 4/5' {
        $dir = Join-Path $tempRoot 'ev-02'
        New-Item -ItemType Directory -Path $dir | Out-Null
        foreach ($name in 'nfr-02-image-checks.json','nfr-02-summary-batch1.json','nfr-02-summary-batch2.json') {
            Copy-Item -LiteralPath (Join-Path $evidenceDir $name) -Destination $dir
        }
        $path = Join-Path $dir 'nfr-02-image-checks.json'
        $checks = Get-Content -LiteralPath $path -Raw -Encoding UTF8 | ConvertFrom-Json
        $summary = Get-Content -LiteralPath (Join-Path $dir $checks.batches[1].summaryFile) -Raw -Encoding UTF8 | ConvertFrom-Json
        $row = $summary.runs[0]
        Assert-True ($row.FcpPass -and $row.LcpPass) 'Luot goc phai dat FCP va LCP'
        $run = $checks.batches[1].runs[0]
        Assert-Equal $row.Run $run.run 'Phai sua dung luot'
        Assert-Equal 200 $run.images[0].statusCode 'Anh goc phai la HTTP 200'
        $run.images[0].statusCode = 503
        [System.IO.File]::WriteAllText($path, ($checks | ConvertTo-Json -Depth 10), $utf8NoBom)

        $result = Test-Nfr02ImageEvidence -ImageChecksPath $path
        Assert-Equal $false $result.passed 'Phai phat hien bang chung sai'
        Assert-True (($result.errors -join ' ') -match 'image counts') 'Phai phat hien so anh HTTP 200 sai'
        Assert-Equal 4 $result.batches[1].validImageRuns 'Chi 4 luot du anh'
        Assert-Equal 4 $result.batches[1].acceptedPassingRuns 'Lo 2 chi dat 4/5'
        Assert-Equal $false $result.batches[1].batchPassedAllFive 'Lo 2 khong con dat 5/5'
        Assert-Equal 8 $result.totalAcceptedPassingRuns 'Chi loai them mot luot'
    }

    Invoke-TestCase 'EV-03: Xac minh manifest, SHA-256 voi LF/CRLF, 200 VUs / 100 req/s va 2m + 10m' {
        $result = Test-NfrRunManifest -ManifestPath $manifestPath -EvidenceDir $evidenceDir -RepoRoot $repoRoot
        Assert-True $result.passed ($result.errors -join ', ')

        $dir = Join-Path $tempRoot 'ev-03'
        Copy-Item -LiteralPath $evidenceDir -Destination $dir -Recurse
        foreach ($name in 'nfr-01-summary.json','nfr-02-summary-batch1.json') {
            $path = Join-Path $dir $name
            $text = [System.IO.File]::ReadAllText($path, $utf8NoBom)
            $changed = if ($text.Contains("`r`n")) {
                $text.Replace("`r`n", "`n")
            } else {
                $text.Replace("`n", "`r`n")
            }
            Assert-True ($changed -cne $text) "Phai doi kieu xuong dong cua $name"
            [System.IO.File]::WriteAllText($path, $changed, $utf8NoBom)
        }
        $result = Test-NfrRunManifest -ManifestPath (Join-Path $dir $manifestName) -EvidenceDir $dir -RepoRoot $repoRoot
        Assert-True $result.passed ($result.errors -join ', ')
        $images = Test-Nfr02ImageEvidence -EvidenceDir $dir
        Assert-True $images.passed ($images.errors -join ', ')
    }

    Invoke-TestCase 'EV-04: Thay summary NFR-01 bang NFR-03 -> sai SHA-256 va metrics' {
        $dir = Join-Path $tempRoot 'ev-04'
        Copy-Item -LiteralPath $evidenceDir -Destination $dir -Recurse
        Copy-Item -LiteralPath (Join-Path $dir 'nfr-03-summary.json') -Destination (Join-Path $dir 'nfr-01-summary.json') -Force
        $result = Test-NfrRunManifest -ManifestPath (Join-Path $dir $manifestName) -EvidenceDir $dir -RepoRoot $repoRoot
        Assert-Equal $false $result.passed 'Khong chap nhan summary bi thay'
        $messages = $result.errors -join ' '
        Assert-True ($messages -match 'NFR-01 summary .*SHA-256') 'Phai bao sai SHA-256 NFR-01'
        Assert-True ($messages -match 'NFR-01 .*metric mismatch') 'Phai bao sai metric NFR-01'
    }

    Invoke-TestCase 'EV-05: Doi NFR-01 measure tu 200 xuong 100 VUs -> sai cau hinh' {
        $path = Join-Path $tempRoot 'ev-05.json'
        $manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
        $measure = $manifest.k6Runs[0].k6InspectScenarios.measure
        Assert-Equal 200 $measure.vus 'Cau hinh goc phai la 200 VUs'
        $measure.vus = 100
        [System.IO.File]::WriteAllText($path, ($manifest | ConvertTo-Json -Depth 10), $utf8NoBom)
        $result = Test-NfrRunManifest -ManifestPath $path -EvidenceDir $evidenceDir -RepoRoot $repoRoot
        Assert-Equal $false $result.passed 'Khong chap nhan 100 VUs'
        Assert-True (($result.errors -join ' ') -match 'NFR-01 config mismatch') 'Phai bao sai cau hinh NFR-01'
    }

    if ($IncludePostgresTests) {
        Write-Host ''
        Write-Host "=== 5. KIEM THU VERIFY-NFR-DATASET.SQL TREN POSTGRESQL 17 (Container=$DockerContainer, User=$PgUser, DB=$Database) ==="

        $verifySql = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'verify-nfr-dataset.sql') -Raw -Encoding UTF8
        # Trich rieng khoi DO $$ ... END $$; tu verify-nfr-dataset.sql de chay trong transaction ROLLBACK
        $doMatch = [regex]::Match($verifySql, '(?s)DO \$\$.*?END \$\$;')
        if (-not $doMatch.Success) {
            throw 'Khong trich duoc khoi DO $$ ... END $$; tu verify-nfr-dataset.sql'
        }
        $verifyDoBlock = $doMatch.Value

        function Invoke-LiveRollbackProbe {
            param([string]$MutationSql)
            return Invoke-NfrDatasetRollbackProbe `
                -ContainerName $DockerContainer `
                -PgUser $PgUser `
                -Database $Database `
                -VerifyDoBlock $verifyDoBlock `
                -MutationSql $MutationSql `
                -TempRoot $tempRoot
        }

        Invoke-TestCase 'SQL-01: Bo du lieu goc v1.0 dat verify-nfr-dataset.sql' {
            $res = Invoke-LiveRollbackProbe -MutationSql '-- no mutation'
            Assert-Equal 0 $res.ExitCode "Du lieu sach phai DAT. Output: $($res.Output)"
            Assert-True ($res.Output.Contains('VERIFY PASS')) 'Phai in VERIFY PASS'
        }

        Invoke-TestCase 'SQL-02: Thieu lich su cua 1 tai khoan cap phien (501) -> verify PHAI THAT BAI' {
            $res = Invoke-LiveRollbackProbe -MutationSql "DELETE FROM se214.lich_su_xem WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000501'::uuid;"
            Assert-True ($res.ExitCode -ne 0) 'Mat lich su tai khoan 501 ma verify van pass la SAI'
        }

        Invoke-TestCase 'SQL-03: Tai khoan co_lich_su (502) chi con 4/5 ngay xem -> verify PHAI THAT BAI' {
            $res = Invoke-LiveRollbackProbe -MutationSql "DELETE FROM se214.lich_su_xem WHERE id = (SELECT id FROM se214.lich_su_xem WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000502'::uuid LIMIT 1);"
            Assert-True ($res.ExitCode -ne 0) 'Con 4/5 ngay xem ma verify van pass la SAI'
        }

        Invoke-TestCase 'SQL-04: Hang doi sai ID (thay 501 bang nguoi_moi 003, giu nguyen tong 486 dong) -> verify PHAI THAT BAI' {
            $mut = @"
DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000501'::uuid;
INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
VALUES ('32000000-0000-4000-8000-000000000003'::uuid, 1, CURRENT_TIMESTAMP);
"@
            $res = Invoke-LiveRollbackProbe -MutationSql $mut
            Assert-True ($res.ExitCode -ne 0) 'Hang doi sai ID du du 486 dong ma verify van pass la SAI'
            Assert-True ($res.Output.Contains('khong khop tap ID')) "Thong bao loi phai chi ro lech tap ID. Output: $($res.Output)"
        }

        Invoke-TestCase 'SQL-05: Giam con dung 1 tai khoan co lich su (5 luot xem, 1 dong hang doi) -> verify PHAI THAT BAI' {
            $mut = @"
DELETE FROM se214.lich_su_xem WHERE tai_khoan_id <> '32000000-0000-4000-8000-000000000501'::uuid;
DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id <> '32000000-0000-4000-8000-000000000501'::uuid;
"@
            $res = Invoke-LiveRollbackProbe -MutationSql $mut
            Assert-True ($res.ExitCode -ne 0) 'Giam xuong 1 tai khoan co lich su ma verify van pass la SAI'
        }

        Invoke-TestCase 'SQL-06: Trao lich su tu tai khoan cap phien co_lich_su (501) sang nguoi_moi (003), giu nguyen 486/485 -> verify PHAI THAT BAI' {
            $mut = @"
UPDATE se214.lich_su_xem
   SET tai_khoan_id = '32000000-0000-4000-8000-000000000003'::uuid
 WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000501'::uuid;
UPDATE se214.goi_y_tai_khoan_can_tinh
   SET tai_khoan_id = '32000000-0000-4000-8000-000000000003'::uuid
 WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000501'::uuid;
"@
            $res = Invoke-LiveRollbackProbe -MutationSql $mut
            Assert-True ($res.ExitCode -ne 0) 'Trao lich su cua tai khoan cap phien 501 sang 003 ma verify van pass la SAI'
            Assert-True ($res.Output.Contains('tai khoan cap phien co_lich_su')) "Phai chi ro thieu lich su o tai khoan cap phien. Output: $($res.Output)"
        }

        Invoke-TestCase 'SQL-07: Sau toan bo rollback, du lieu goc van nguyen ven va DAT' {
            $res = Invoke-LiveRollbackProbe -MutationSql '-- post rollback check'
            Assert-Equal 0 $res.ExitCode "Du lieu sau rollback phai nguyen ven. Output: $($res.Output)"
        }
    }
} finally {
    Remove-Item -LiteralPath $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
}

Write-Host ''
Write-Host "=== KET QUA KIEM THU SCRIPT NFR: PASS=$($script:Passed), FAIL=$($script:Failed) ==="
if ($script:Failed -gt 0) {
    exit 1
}
