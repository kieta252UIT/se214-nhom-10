[CmdletBinding()]
param(
    [string]$BaseUrl = 'https://localhost',
    [string]$DockerContainer = 'se214-nfr-postgres',
    [string]$Database = 's3_nfr_load',
    [string]$PgUser = 'se214_nfr',
    [string]$RunId = '',
    [string]$OutputBaseDir = '',
    [switch]$InsecureTls
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$sqlGuard = @'
DO $$ BEGIN IF current_database() !~ '^s3_nfr_' THEN RAISE EXCEPTION 'NFR probes require a s3_nfr_ database'; END IF; END $$;
'@

function Invoke-ProbeSql {
    param([string]$Sql, [switch]$Mutating)

    if ($Mutating) { $Sql = "$sqlGuard`n$Sql" }
    # Keep SQL on stdin and use ASCII or hex for values crossing the PS 5.1 native pipe.
    $ErrorActionPreference = 'Continue'
    $result = $Sql | & docker exec -i -e PGCLIENTENCODING=UTF8 -e PGOPTIONS=-cstatement_timeout=10000 $DockerContainer psql -X -qAtw -v ON_ERROR_STOP=1 -U $PgUser -d $Database 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL probe command failed.' }
    return $result
}

function Get-SearchCandidate {
    param([string]$Predicate, [string]$Exclude = '')

    $row = Invoke-ProbeSql @"
SELECT json_build_object('id', t.id, 'ownerId', tk.id, 'listing_num', ltrim(right(t.id::text, 12), '0'),
                         'listingState', t.trang_thai, 'ownerState', tk.trang_thai,
                         'reasonHex', encode(convert_to(t.ly_do_ngung_hien_thi, 'UTF8'), 'hex'))
FROM se214.tin_bat_dong_san t
JOIN se214.tai_khoan tk ON tk.id = t.chu_id
WHERE t.id BETWEEN '32000000-0000-4000-8010-000000009000'::uuid AND '32000000-0000-4000-8010-000000010000'::uuid
  AND t.id <> '32000000-0000-4000-8010-000000000004'::uuid
  AND t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong'
  AND ($Predicate) $Exclude
ORDER BY t.id DESC LIMIT 1;
"@
    if ($null -ne $row) { return $row | ConvertFrom-Json }
}

function Get-SearchState {
    param($Candidate)

    $tmp = [IO.Path]::GetTempFileName()
    $state = [ordered]@{
        requestedAtUtc = [DateTimeOffset]::UtcNow.ToString('o')
        httpStatus = $null; elapsedMs = $null; curlExitCode = $null; validResponse = $false
        organicCount = $null; organicTotal = $null; sponsoredCount = $null
        inOrganic = $null; inSponsored = $null; overlapCount = $null
    }
    $timer = [Diagnostics.Stopwatch]::StartNew()
    try {
        $curlArgs = @('-q', '-sS', '--max-time', '20', '-o', $tmp, '-w', '%{http_code}')
        if ($InsecureTls) { $curlArgs += '-k' }
        $ErrorActionPreference = 'Continue'
        $status = & curl.exe @curlArgs --url "$origin/api/listings?tuKhoa=$($Candidate.listing_num)&kichThuoc=50" 2>$null
        $state.curlExitCode = $LASTEXITCODE
        $ErrorActionPreference = 'Stop'
        $state.elapsedMs = $timer.ElapsedMilliseconds
        if ($status -match '^\d{3}$') { $state.httpStatus = [int]$status }
        if ($state.curlExitCode -ne 0 -or $state.httpStatus -ne 200) { return $state }

        try {
            $body = [IO.File]::ReadAllText($tmp, [Text.Encoding]::UTF8) | ConvertFrom-Json
            $organic = $body.tuNhien.noiDung
            $sponsored = $body.taiTro
            if ($organic -isnot [array] -or $sponsored -isnot [array] -or
                ($body.tuNhien.tongSo -isnot [int] -and $body.tuNhien.tongSo -isnot [long])) {
                return $state
            }
            $organicIds = @($organic | ForEach-Object { ([guid]$_.id).ToString() })
            $sponsoredIds = @($sponsored | ForEach-Object { ([guid]$_.id).ToString() })
            $state.organicCount = $organicIds.Count
            $state.organicTotal = $body.tuNhien.tongSo
            $state.sponsoredCount = $sponsoredIds.Count
            $state.inOrganic = $organicIds -contains $Candidate.id
            $state.inSponsored = $sponsoredIds -contains $Candidate.id
            $state.overlapCount = @($sponsoredIds | Where-Object { $organicIds -contains $_ }).Count
            $state.validResponse = $true
        } catch {
            # The response body can contain arbitrary text. Record validity only.
        }
        return $state
    } finally {
        [IO.File]::Delete($tmp)
    }
}

function Test-SearchState {
    param($State, [bool]$Organic, [bool]$Sponsored)

    return $State.validResponse -and ($State.inOrganic -eq $Organic) -and ($State.inSponsored -eq $Sponsored) -and
        ($State.sponsoredCount -le 5) -and ($State.overlapCount -eq 0)
}

function Invoke-SearchProbe {
    param($Probe, [string]$Mode)

    $Probe.detail = 'Could not select an eligible seeded listing.'
    $exclude = ($selectedOrganicIds | ForEach-Object { "AND t.id <> '$_'::uuid" }) -join ' '
    $noBoost = 'NOT EXISTS (SELECT 1 FROM se214.goi_day_tin g WHERE g.tin_id = t.id)'
    $activeBoost = "g.trang_thai = 'dang_hoat_dong' AND g.het_han_luc > CURRENT_TIMESTAMP"
    $predicate = switch ($Mode) {
        'Lock' { "$noBoost AND tk.vai_tro = 'nguoi_dung'" }
        'Active' { "EXISTS (SELECT 1 FROM se214.goi_day_tin g WHERE g.tin_id = t.id AND $activeBoost)" }
        'Expired' {
            "EXISTS (SELECT 1 FROM se214.goi_day_tin g WHERE g.tin_id = t.id AND g.trang_thai = 'dang_hoat_dong' AND g.het_han_luc < CURRENT_TIMESTAMP) AND NOT EXISTS (SELECT 1 FROM se214.goi_day_tin g WHERE g.tin_id = t.id AND $activeBoost)"
        }
        default { $noBoost }
    }
    $candidate = Get-SearchCandidate -Predicate $predicate -Exclude $exclude
    if ($null -eq $candidate) { return }
    $id = ([guid]$candidate.id).ToString()
    $owner = ([guid]$candidate.ownerId).ToString()
    if ($candidate.listing_num -notmatch '^\d{4,5}$') { return }
    $Probe.listingId = $id
    $Probe.ownerId = $owner
    $Probe.listingNumber = $candidate.listing_num
    $Probe.fixture = $Mode
    if ($Mode -in @('Remove', 'Pending', 'Lock')) { $selectedOrganicIds.Add($id) }

    $Probe.detail = 'The initial search response did not meet the expected placement or BR-06 checks.'
    $Probe.before = Get-SearchState -Candidate $candidate
    if (-not (Test-SearchState $Probe.before ($Mode -ne 'Active') ($Mode -eq 'Active'))) { return }
    if ($Mode -in @('Active', 'Expired')) {
        $Probe.passed = $true
        $Probe.detail = if ($Mode -eq 'Active') { 'Active boost appears only in sponsored results.' } else { 'Expired boost appears only in organic results.' }
        return
    }

    switch ($Mode) {
        'Remove' {
            $reason = 'Probe S3-14 NFR-01 BR-01'
            $originalReason = 'NULL'
            if ($null -ne $candidate.reasonHex) {
                if ($candidate.reasonHex -notmatch '^[0-9a-f]+$') { throw 'Invalid reason snapshot.' }
                $originalReason = "convert_from(decode('$($candidate.reasonHex)', 'hex'), 'UTF8')"
            }
            $change = "UPDATE se214.tin_bat_dong_san SET trang_thai = 'bi_go_vi_pham', ly_do_ngung_hien_thi = '$reason' WHERE id = '$id'::uuid AND trang_thai = 'da_duyet' AND ly_do_ngung_hien_thi IS NOT DISTINCT FROM $originalReason RETURNING 1;"
            $restore = "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet', ly_do_ngung_hien_thi = $originalReason WHERE id = '$id'::uuid AND trang_thai = 'bi_go_vi_pham' AND ly_do_ngung_hien_thi = '$reason' RETURNING 1;"
        }
        'Pending' {
            $change = "UPDATE se214.tin_bat_dong_san SET trang_thai = 'cho_kiem_duyet' WHERE id = '$id'::uuid AND trang_thai = 'da_duyet' RETURNING 1;"
            $restore = "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet' WHERE id = '$id'::uuid AND trang_thai = 'cho_kiem_duyet' RETURNING 1;"
        }
        'Lock' {
            $change = "UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa' WHERE id = '$owner'::uuid AND trang_thai = 'hoat_dong' RETURNING 1;"
            $restore = "UPDATE se214.tai_khoan SET trang_thai = 'hoat_dong' WHERE id = '$owner'::uuid AND trang_thai = 'bi_khoa' RETURNING 1;"
        }
    }

    $changed = $null
    $Probe.detail = 'The guarded fixture update failed.'
    try {
        $changed = @(Invoke-ProbeSql -Sql $change -Mutating)
        if ($changed.Count -ne 1 -or $changed[0] -ne '1') { return }
        $Probe.detail = 'The immediate search response did not exclude the listing from both result groups.'
        $Probe.after = Get-SearchState -Candidate $candidate
        $Probe.passed = Test-SearchState $Probe.after $false $false
        if ($Probe.passed) { $Probe.detail = 'The listing disappeared from both result groups immediately.' }
    } finally {
        try {
            if ($null -eq $changed -or $changed.Count -eq 1) {
                $Probe.restored = (Invoke-ProbeSql -Sql $restore -Mutating) -eq '1'
            }
        } catch {
            $Probe.restored = $false
        }
        if ($Probe.restored -ne $true) {
            $Probe.passed = $false
            $Probe.detail += ' Fixture restoration could not be confirmed.'
        }
    }
}

if ([string]::IsNullOrWhiteSpace($RunId)) { $RunId = 'nfr01-probe-' + (Get-Date -Format 'yyyyMMdd-HHmmss') }
if ([string]::IsNullOrWhiteSpace($OutputBaseDir)) { $OutputBaseDir = Join-Path $PSScriptRoot 'results' }
$runDir = Join-Path $OutputBaseDir $RunId
$started = [DateTimeOffset]::UtcNow.ToString('o')
$gitCommit = 'unknown'
try {
    $head = & git -C $PSScriptRoot rev-parse HEAD 2>$null
    if ($LASTEXITCODE -eq 0 -and $head -match '^[0-9a-f]{40,64}$') { $gitCommit = $head }
} catch { }

$origin = ''
$setupFailure = 'BaseUrl must be an HTTP or HTTPS origin.'
$ready = $false
try {
    $uri = [uri]$BaseUrl
    if (-not $uri.IsAbsoluteUri -or $uri.Scheme -notin @('http', 'https') -or $uri.UserInfo -or $uri.Query -or $uri.Fragment -or $uri.AbsolutePath -ne '/') {
        throw 'Invalid origin.'
    }
    $origin = $uri.GetLeftPart([UriPartial]::Authority)
    $setupFailure = 'NFR helper, curl.exe, or managed PostgreSQL container validation failed.'
    Import-Module (Join-Path $PSScriptRoot 'NfrHelpers.psm1') -Force -DisableNameChecking
    $null = Get-Command curl.exe
    $container = Assert-ManagedNfrContainer -ContainerName $DockerContainer -ExpectedDatabase $Database -DockerRunner ${function:Invoke-DefaultDockerCommand}
    $ready = $container.IsRunning
} catch { }

$selectedOrganicIds = New-Object 'System.Collections.Generic.List[string]'
$cases = [ordered]@{
    'BR01-REMOVE-LISTING' = 'Remove'
    'BR01-PENDING-MODERATION' = 'Pending'
    'BR01-LOCK-OWNER' = 'Lock'
    'BR06-ACTIVE-BOOST-ONLY-SPONSORED' = 'Active'
    'BR06-EXPIRED-BOOST-RETURNS-ORGANIC' = 'Expired'
}
$results = @(foreach ($name in $cases.Keys) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $probe = [pscustomobject]@{
        name = $name; startedAtUtc = [DateTimeOffset]::UtcNow.ToString('o'); finishedAtUtc = $null
        elapsedMs = $null; listingId = $null; ownerId = $null; listingNumber = $null; fixture = $null
        before = $null; after = $null; restored = $null; passed = $false; detail = $setupFailure
    }
    if ($ready) {
        try { Invoke-SearchProbe -Probe $probe -Mode $cases[$name] } catch { $probe.passed = $false }
    }
    $probe.finishedAtUtc = [DateTimeOffset]::UtcNow.ToString('o')
    $probe.elapsedMs = $timer.ElapsedMilliseconds
    $probe
})

$summary = [pscustomobject]@{
    runId = $RunId; baseUrl = $origin; gitCommit = $gitCommit
    startedAtUtc = $started; finishedAtUtc = [DateTimeOffset]::UtcNow.ToString('o')
    allPassed = @($results | Where-Object { -not $_.passed }).Count -eq 0
    probes = $results
}
$null = New-Item -ItemType Directory -Path $runDir -Force
$runDir = (Get-Item -LiteralPath $runDir).FullName
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[IO.File]::WriteAllText((Join-Path $runDir 'nfr-01-br-probe.json'), ($summary | ConvertTo-Json -Depth 10), $utf8NoBom)
$markdown = @(
    '# NFR-01 BR-01 and BR-06 probe'
    ''
    "- Run-ID: $RunId"
    "- BaseUrl: $origin"
    "- GitCommit: $gitCommit"
    "- StartedAtUtc: $($summary.startedAtUtc)"
    "- FinishedAtUtc: $($summary.finishedAtUtc)"
    "- allPassed: $($summary.allPassed)"
    ''
    '| Probe | HTTP before | HTTP after | Elapsed (ms) | Passed | Detail |'
    '|---|---:|---:|---:|---|---|'
    foreach ($probe in $results) {
        $before = if ($null -ne $probe.before) { $probe.before.httpStatus } else { '-' }
        $after = if ($null -ne $probe.after) { $probe.after.httpStatus } else { '-' }
        "| $($probe.name) | $before | $after | $($probe.elapsedMs) | $($probe.passed) | $($probe.detail) |"
    }
)
[IO.File]::WriteAllLines((Join-Path $runDir 'nfr-01-br-probe.md'), [string[]]$markdown, $utf8NoBom)
$results | Format-Table name, passed, elapsedMs, detail -AutoSize
if ($summary.allPassed) { exit 0 }
exit 1
