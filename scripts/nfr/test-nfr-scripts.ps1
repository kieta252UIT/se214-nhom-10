<#
.SYNOPSIS
    Bo kiem thu tu dong cho cac script NFR (S3-13):
      - LH-01..LH-05 : Bao cao Lighthouse thieu runtimeError, bien nguong 1500/2500 vs 1500.04/2500.04, LCP null + NO_LCP.
      - DK-01..DK-05 : Bao ve container Docker bang nhan NFR & POSTGRES_DB (tranh xoa nham container ngoai).
      - SQL-01..SQL-06 (tuy chon -IncludePostgresTests) : Kiem thu am tinh/duong tinh verify-nfr-dataset.sql trong transaction ROLLBACK.

.EXAMPLE
    .\scripts\nfr\test-nfr-scripts.ps1
    .\scripts\nfr\test-nfr-scripts.ps1 -IncludePostgresTests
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

# Nap ham san xuat truc tiep tu 2 script (khong tu chay Chrome hay Docker)
. (Join-Path $PSScriptRoot 'run-nfr-02-lighthouse.ps1')
. (Join-Path $PSScriptRoot 'setup-nfr-postgres.ps1')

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
    Write-Host '=== 1. KIEM THU LIGHTHOUSE PARSER & SO NGUONG (P1 #1, P2 #4) ==='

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

    Write-Host ''
    Write-Host '=== 2. KIEM THU BAO VE CONTAINER DOCKER NFR (P1 #2) ==='

    function New-MockDockerRunner {
        param(
            [string]$ExistingContainerName,
            [string]$InspectJson,
            [System.Collections.Generic.List[string]]$RecordedCalls
        )
        return {
            param([string[]]$DockerArgs)
            $RecordedCalls.Add(($DockerArgs -join ' '))
            $cmd = $DockerArgs[0]
            if ($cmd -eq 'ps') {
                return [pscustomobject]@{ ExitCode = 0; Output = $ExistingContainerName }
            }
            if ($cmd -eq 'inspect') {
                return [pscustomobject]@{ ExitCode = 0; Output = $InspectJson }
            }
            return [pscustomobject]@{ ExitCode = 0; Output = 'ok' }
        }.GetNewClosure()
    }

    Invoke-TestCase 'DK-01: -Recreate container trung ten NHUNG thieu nhan NFR -> CHAN va KHONG goi rm -f' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspect = '[{"Config":{"Labels":{"com.example.project":"other"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":true}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'other-project-db' -InspectJson $inspect -RecordedCalls $calls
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
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectJson $inspect -RecordedCalls $calls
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
        $runner = New-MockDockerRunner -ExistingContainerName 'other-project-db' -InspectJson $inspect -RecordedCalls $calls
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

    Invoke-TestCase 'DK-04: -Recreate container NFR hop le (du nhan + dung DB) -> CHO PHEP rm -f va tao lai kem du 3 nhan' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspect = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load","POSTGRES_USER=se214_nfr"]},"State":{"Running":false}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectJson $inspect -RecordedCalls $calls
        $action = Ensure-NfrPostgresContainer -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
            -PgPassword 'pw' -HostPort 55433 -Recreate -DockerRunner $runner
        Assert-Equal 'recreated' $action 'Phai tra ve trang thai recreated'
        Assert-Equal 1 (@($calls | Where-Object { $_ -eq 'rm -f se214-nfr-postgres' }).Count) 'Phai goi rm -f dung 1 lan'
        $runCall = @($calls | Where-Object { $_ -like 'run -d *' })[0]
        Assert-True ($null -ne $runCall) 'Phai goi docker run -d tao lai'
        Assert-True ($runCall.Contains('se214.managed=true') -and $runCall.Contains('se214.role=nfr-postgres') -and $runCall.Contains('se214.nfr.database=s3_nfr_load')) 'docker run phai gan du 3 nhan NFR'
    }

    Invoke-TestCase 'DK-05: Container NFR hop le dang dung (khong -Recreate) -> start lai va KHONG goi rm -f' {
        $calls = New-Object System.Collections.Generic.List[string]
        $inspect = '[{"Config":{"Labels":{"se214.managed":"true","se214.role":"nfr-postgres","se214.nfr.database":"s3_nfr_load"},"Env":["POSTGRES_DB=s3_nfr_load"]},"State":{"Running":false}}]'
        $runner = New-MockDockerRunner -ExistingContainerName 'se214-nfr-postgres' -InspectJson $inspect -RecordedCalls $calls
        $action = Ensure-NfrPostgresContainer -ContainerName 'se214-nfr-postgres' -Database 's3_nfr_load' -PgUser 'se214_nfr' `
            -PgPassword 'pw' -HostPort 55433 -DockerRunner $runner
        Assert-Equal 'started' $action 'Phai tra ve trang thai started'
        Assert-Equal 1 (@($calls | Where-Object { $_ -eq 'start se214-nfr-postgres' }).Count) 'Phai goi docker start'
        Assert-Equal 0 (@($calls | Where-Object { $_ -like 'rm *' }).Count) 'Khong duoc goi rm -f khi khong truyen -Recreate'
    }

    if ($IncludePostgresTests) {
        Write-Host ''
        Write-Host '=== 3. KIEM THU VERIFY-NFR-DATASET.SQL TREN POSTGRESQL 17 (P2 #3) ==='

        $verifySql = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'verify-nfr-dataset.sql') -Raw -Encoding UTF8
        # Trich rieng khoi DO $$ ... END $$; tu verify-nfr-dataset.sql de chay trong transaction ROLLBACK
        $doMatch = [regex]::Match($verifySql, '(?s)DO \$\$.*?END \$\$;')
        if (-not $doMatch.Success) {
            throw 'Khong trich duoc khoi DO $$ ... END $$; tu verify-nfr-dataset.sql'
        }
        $verifyDoBlock = $doMatch.Value

        function Invoke-RollbackSqlProbe {
            param([string]$MutationSql)
            $probeSql = "BEGIN;`n$MutationSql`n$verifyDoBlock`nROLLBACK;`n"
            $probeFile = Join-Path $tempRoot ('probe-' + [Guid]::NewGuid().ToString('N') + '.sql')
            $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllText($probeFile, $probeSql, $utf8NoBom)
            $remotePath = '/tmp/nfr-verify-probe.sql'
            & docker cp $probeFile "${DockerContainer}:${remotePath}" | Out-Null
            $prevEap = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try {
                $out = & docker exec -e PGCLIENTENCODING=UTF8 $DockerContainer psql -X -v ON_ERROR_STOP=1 -U $PgUser -d $Database -f $remotePath 2>&1
                $code = $LASTEXITCODE
                return [pscustomobject]@{
                    ExitCode = $code
                    Output   = ((@($out) | ForEach-Object { $_.ToString() }) -join "`n")
                }
            } finally {
                $ErrorActionPreference = $prevEap
                & docker exec $DockerContainer rm -f $remotePath | Out-Null
            }
        }

        Invoke-TestCase 'SQL-01: Bo du lieu goc v1.0 dat verify-nfr-dataset.sql' {
            $res = Invoke-RollbackSqlProbe -MutationSql '-- no mutation'
            Assert-Equal 0 $res.ExitCode "Du lieu sach phai DAT. Output: $($res.Output)"
            Assert-True ($res.Output.Contains('VERIFY PASS')) 'Phai in VERIFY PASS'
        }

        Invoke-TestCase 'SQL-02: Thieu lich su cua 1 tai khoan cap phien (501) -> verify PHAI THAT BAI' {
            $res = Invoke-RollbackSqlProbe -MutationSql "DELETE FROM se214.lich_su_xem WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000501'::uuid;"
            Assert-True ($res.ExitCode -ne 0) 'Mat lich su tai khoan 501 ma verify van pass la SAI'
        }

        Invoke-TestCase 'SQL-03: Tai khoan co_lich_su (502) chi con 4/5 ngay xem -> verify PHAI THAT BAI' {
            $res = Invoke-RollbackSqlProbe -MutationSql "DELETE FROM se214.lich_su_xem WHERE id = (SELECT id FROM se214.lich_su_xem WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000502'::uuid LIMIT 1);"
            Assert-True ($res.ExitCode -ne 0) 'Con 4/5 ngay xem ma verify van pass la SAI'
        }

        Invoke-TestCase 'SQL-04: Hang doi sai ID (thay 501 bang nguoi_moi 003, giu nguyen tong 486 dong) -> verify PHAI THAT BAI' {
            $mut = @"
DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = '32000000-0000-4000-8000-000000000501'::uuid;
INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
VALUES ('32000000-0000-4000-8000-000000000003'::uuid, 1, CURRENT_TIMESTAMP);
"@
            $res = Invoke-RollbackSqlProbe -MutationSql $mut
            Assert-True ($res.ExitCode -ne 0) 'Hang doi sai ID du du 486 dong ma verify van pass la SAI'
            Assert-True ($res.Output.Contains('khong khop tap ID')) "Thong bao loi phai chi ro lech tap ID. Output: $($res.Output)"
        }

        Invoke-TestCase 'SQL-05: Giam con dung 1 tai khoan co lich su (5 luot xem, 1 dong hang doi) -> verify PHAI THAT BAI' {
            $mut = @"
DELETE FROM se214.lich_su_xem WHERE tai_khoan_id <> '32000000-0000-4000-8000-000000000501'::uuid;
DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id <> '32000000-0000-4000-8000-000000000501'::uuid;
"@
            $res = Invoke-RollbackSqlProbe -MutationSql $mut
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
            $res = Invoke-RollbackSqlProbe -MutationSql $mut
            Assert-True ($res.ExitCode -ne 0) 'Trao lich su cua tai khoan cap phien 501 sang 003 ma verify van pass la SAI'
            Assert-True ($res.Output.Contains('tai khoan cap phien co_lich_su')) "Phai chi ro thieu lich su o tai khoan cap phien. Output: $($res.Output)"
        }

        Invoke-TestCase 'SQL-07: Sau toan bo rollback, du lieu goc van nguyen ven va DAT' {
            $res = Invoke-RollbackSqlProbe -MutationSql '-- post rollback check'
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
