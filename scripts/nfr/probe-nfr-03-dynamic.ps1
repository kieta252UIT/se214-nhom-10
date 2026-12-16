[CmdletBinding()]
param(
    [string]$BaseUrl = 'https://localhost',
    [string]$DockerContainer = 'se214-nfr-postgres',
    [string]$Database = 's3_nfr_load',
    [string]$PgUser = 'se214_nfr',
    [string]$SessionEnvScript = '',
    [string]$SessionCookieName = '__Host-se214_session',
    [string]$CsrfCookieName = '__Host-se214_csrf',
    [int]$MaxUpdateWaitSeconds = 300,
    [int]$PollIntervalSeconds = 5,
    [string]$RunId = '',
    [string]$OutputBaseDir = '',
    [switch]$InsecureTls,
    [ValidateRange(1, [int]::MaxValue)]
    [int]$LeaseWaitSeconds = 30
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$sqlGuard = @'
DO $$ BEGIN IF current_database() !~ '^s3_nfr_' THEN RAISE EXCEPTION 'NFR probes require a s3_nfr_ database'; END IF; END $$;
'@
$nfr02Listing = '32000000-0000-4000-8010-000000000004'
$jobName = 'JOB_TINH_DIEM_GOI_Y'

function Invoke-ProbeSql {
    param([string]$Sql, [switch]$Mutating)

    if ($Mutating) { $Sql = "$sqlGuard`n$Sql" }
    # Keep SQL on stdin and use ASCII or hex for values crossing the PS 5.1 native pipe.
    $ErrorActionPreference = 'Continue'
    $result = $Sql | & docker exec -i -e PGCLIENTENCODING=UTF8 -e PGOPTIONS=-cstatement_timeout=10000 $DockerContainer psql -X -qAtw -v ON_ERROR_STOP=1 -U $PgUser -d $Database 2>$null
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL probe command failed.' }
    return $result
}

function Invoke-ProbeHttp {
    param($Probe, [string]$Path, [string]$Session, [string]$Csrf = '')

    if ($Session -notmatch '^[A-Za-z0-9._~-]+$' -or ($Csrf -and $Csrf -notmatch '^[A-Za-z0-9._~-]+$')) {
        throw 'Missing or invalid NFR request credentials.'
    }
    $receipt = [pscustomobject]@{
        path = $Path; requestedAtUtc = [DateTimeOffset]::UtcNow.ToString('o')
        httpStatus = $null; elapsedMs = $null; curlExitCode = $null
    }
    $Probe.http.Add($receipt)
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $tmp = $null
    try {
        $destination = '-'
        $writeOut = '\n%{http_code}'
        if ($Path -ne '/api/csrf') {
            $tmp = [IO.Path]::GetTempFileName()
            $destination = $tmp
            $writeOut = '%{http_code}'
        }
        $cookie = "$SessionCookieName=$Session"
        $curlArgs = @('-q', '-sS', '--max-time', '20', '-o', $destination, '-w', $writeOut)
        if ($InsecureTls) { $curlArgs += '-k' }
        if ($Csrf) {
            $cookie += "; $CsrfCookieName=$Csrf"
            $curlArgs += @('-X', 'POST', '-H', "Origin: $origin", '-H', "X-CSRF-Token: $Csrf")
        }
        $curlArgs += @('-H', "Cookie: $cookie", '--url', "$origin$Path")
        $ErrorActionPreference = 'Continue'
        $lines = @(& curl.exe @curlArgs 2>$null)
        $receipt.curlExitCode = $LASTEXITCODE
        $ErrorActionPreference = 'Stop'
        $receipt.elapsedMs = $timer.ElapsedMilliseconds
        if ($lines.Count -gt 0 -and $lines[-1] -match '^\d{3}$') { $receipt.httpStatus = [int]$lines[-1] }
        $body = $null
        if ($receipt.curlExitCode -eq 0 -and $receipt.httpStatus -eq 200) {
            try {
                if ($null -ne $tmp) {
                    $body = [IO.File]::ReadAllText($tmp, [Text.Encoding]::UTF8) | ConvertFrom-Json
                } elseif ($lines.Count -ge 2) {
                    # The CSRF response is captured in memory, including on HTTP failure.
                    $body = ($lines[0..($lines.Count - 2)] -join "`n") | ConvertFrom-Json
                }
            } catch { }
        }
        return [pscustomobject]@{ receipt = $receipt; body = $body }
    } finally {
        if ($null -ne $tmp) { [IO.File]::Delete($tmp) }
    }
}

function Get-SessionUserId {
    param($Probe, [string]$Session, [string]$EnvName)

    $Probe.detail = "Could not resolve the fixture account via /api/me using $EnvName."
    $response = Invoke-ProbeHttp -Probe $Probe -Path '/api/me' -Session $Session
    $id = [guid]::Empty
    if (-not [guid]::TryParse((Get-OptionalPropertyValue $response.body 'id'), [ref]$id) -or $id -eq [guid]::Empty) {
        throw 'Missing fixture account ID.'
    }
    return $id.ToString()
}

function Get-RecommendationState {
    param($Probe, [string]$Session, [int]$Limit)

    $response = Invoke-ProbeHttp -Probe $Probe -Path "/api/recommendations?viDo=10.7769&kinhDo=106.7009&limit=$Limit" -Session $Session
    $state = [ordered]@{
        httpStatus = $response.receipt.httpStatus; elapsedMs = $response.receipt.elapsedMs; validResponse = $false
        context = $null; usedDefaultLocation = $null; organicCount = $null; sponsoredCount = $null
        overlapCount = $null; distanceNonDecreasing = $null; organicIds = @(); sponsoredIds = @(); organicItems = @()
    }
    try {
        $body = $response.body
        if ($null -eq $body -or $body.goiYTuNhien -isnot [array] -or $body.duocTaiTro -isnot [array] -or
            $body.dungViTriMacDinh -isnot [bool] -or $body.tongSoTuNhien -ne $body.goiYTuNhien.Count -or
            $body.tongSoTaiTro -ne $body.duocTaiTro.Count) { return $state }
        $state.organicItems = @($body.goiYTuNhien | ForEach-Object {
            [pscustomobject]@{
                tinId = ([guid]$_.tinId).ToString()
                loaiBds = Get-OptionalPropertyValue $_ 'loaiBds'
                khuVuc = Get-OptionalPropertyValue $_ 'khuVuc'
                diemGoiY = Get-OptionalPropertyValue $_ 'diemGoiY'
            }
        })
        $state.organicIds = @($state.organicItems | ForEach-Object { $_.tinId })
        $state.sponsoredIds = @($body.duocTaiTro | ForEach-Object { ([guid]$_.tinId).ToString() })
        $state.organicCount = $state.organicIds.Count
        $state.sponsoredCount = $state.sponsoredIds.Count
        $state.overlapCount = @($state.sponsoredIds | Where-Object { $state.organicIds -contains $_ }).Count
        $state.context = if ($body.nguCanh -ceq 'C4_NGUOI_DUNG_CO_GPS') { 'C4_NGUOI_DUNG_CO_GPS' } else { 'unexpected' }
        $state.usedDefaultLocation = $body.dungViTriMacDinh
        $state.distanceNonDecreasing = $true
        $previous = 0.0
        foreach ($item in $body.goiYTuNhien) {
            $distance = ConvertTo-ValidNonNegativeDouble $item.khoangCachKm
            if ($null -eq $distance -or $distance -lt $previous) { $state.distanceNonDecreasing = $false; break }
            $previous = $distance
        }
        $state.validResponse = $true
    } catch { }
    return $state
}

function Test-RecommendationState {
    param($State, [switch]$FallbackOrder)

    return $State.validResponse -and ($State.context -eq 'C4_NGUOI_DUNG_CO_GPS') -and (-not $State.usedDefaultLocation) -and
        ($State.organicCount -gt 0) -and ($State.sponsoredCount -le 5) -and ($State.overlapCount -eq 0) -and
        (-not $FallbackOrder -or $State.distanceNonDecreasing)
}

function Test-IdSequence {
    param($First, $Second)
    return ($First -join ',') -ceq ($Second -join ',')
}

function Get-MatchingOrganicCount {
    param($State, [string]$ListingId, [string]$LoaiBds, [string]$KhuVuc)

    return @($State.organicItems | Where-Object {
        $_.tinId -eq $ListingId -or ($_.loaiBds -eq $LoaiBds -and $_.khuVuc -eq $KhuVuc)
    }).Count
}

function Invoke-MissingScoresProbe {
    param($Probe)

    $newUserId1 = Get-SessionUserId $Probe $env:S3_NEW_SESSION_01 'S3_NEW_SESSION_01'
    $Probe.detail = 'Could not confirm that the first new-user fixture has zero scores.'
    $scoreCount = Invoke-ProbeSql "SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id = '$newUserId1'::uuid;"
    $Probe.before = [ordered]@{ userId = $newUserId1; scoreCount = [long]$scoreCount }
    if ($scoreCount -ne '0') { return }
    $Probe.detail = 'Expected a valid GPS fallback response ordered by non-decreasing distance.'
    $Probe.after = Get-RecommendationState $Probe $env:S3_NEW_SESSION_01 20
    $Probe.passed = Test-RecommendationState $Probe.after -FallbackOrder
    if ($Probe.passed) { $Probe.detail = 'The scoreless fixture received distance-ordered organic results.' }
}

function Clear-InteractionFixture {
    param([string]$UserId)

    # The worker computes outside its write transaction. Wait until there is no valid
    # lease while holding the table lock so a pre-cleanup computation cannot land later.
    $timer = [Diagnostics.Stopwatch]::StartNew()
    do {
        $quiet = $false
        try {
            $quiet = (Invoke-ProbeSql -Mutating -Sql @"
BEGIN;
LOCK TABLE se214.job_lease IN EXCLUSIVE MODE;
WITH quiet AS MATERIALIZED (
    SELECT NOT EXISTS (SELECT 1 FROM se214.job_lease WHERE job_name = '$jobName' AND lease_until > clock_timestamp()) AS ready
), views AS (
    DELETE FROM se214.lich_su_xem WHERE tai_khoan_id = '$UserId'::uuid AND (SELECT ready FROM quiet)
), scores AS (
    DELETE FROM se214.diem_goi_y WHERE tai_khoan_id = '$UserId'::uuid AND (SELECT ready FROM quiet)
), queued AS (
    DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = '$UserId'::uuid AND (SELECT ready FROM quiet)
)
SELECT ready::int FROM quiet;
COMMIT;
"@) -eq '1'
        } catch { }
        if ($quiet) { return $true }
        Start-Sleep -Seconds 1
    } while ($timer.Elapsed.TotalSeconds -lt 30)

    # Still remove the test rows if the job stayed busy. A late write remains possible.
    $null = Invoke-ProbeSql -Mutating -Sql @"
BEGIN;
DELETE FROM se214.lich_su_xem WHERE tai_khoan_id = '$UserId'::uuid;
DELETE FROM se214.diem_goi_y WHERE tai_khoan_id = '$UserId'::uuid;
DELETE FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = '$UserId'::uuid;
COMMIT;
"@
    return $false
}

function Invoke-InteractionProbe {
    param($Probe)

    $session = $env:S3_NEW_SESSION_03
    $newUserId3 = Get-SessionUserId $Probe $session 'S3_NEW_SESSION_03'
    $Probe.detail = 'The interaction requires a fresh fixture with no views, scores, or queued work.'
    $baseline = Invoke-ProbeSql @"
SELECT json_build_object('scoreCount', (SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id = '$newUserId3'::uuid),
                         'viewCount', (SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id = '$newUserId3'::uuid),
                         'queueCount', (SELECT count(*) FROM se214.goi_y_tai_khoan_can_tinh WHERE tai_khoan_id = '$newUserId3'::uuid));
"@ | ConvertFrom-Json
    $Probe.before = [ordered]@{ userId = $newUserId3; fixture = $baseline; recommendations = $null }
    if ($baseline.scoreCount -ne 0 -or $baseline.viewCount -ne 0 -or $baseline.queueCount -ne 0) { return }
    $Probe.detail = 'Could not capture the interaction account baseline recommendations.'
    $Probe.before.recommendations = Get-RecommendationState $Probe $session 20
    if (-not (Test-RecommendationState $Probe.before.recommendations -FallbackOrder)) { return }

    $Probe.detail = 'Could not obtain the interaction CSRF token or select a public organic listing.'
    $response = Invoke-ProbeHttp -Probe $Probe -Path '/api/csrf' -Session $session
    $csrf = Get-OptionalPropertyValue $response.body 'csrfToken'
    if ($csrf -notmatch '^[A-Za-z0-9._~-]+$') { return }
    $topId = $Probe.before.recommendations.organicIds[0]
    $baselineIdsSql = ($Probe.before.recommendations.organicIds | ForEach-Object { "'$_'" }) -join ', '
    # Return the UTF-8 JSON as one ASCII line for PowerShell 5.1 native stdout.
    $targetJsonBase64 = Invoke-ProbeSql @"
WITH baseline_groups AS (
    SELECT DISTINCT lower(pb.loai_bds) AS loai_bds, lower(pb.khu_vuc) AS khu_vuc
    FROM se214.tin_bat_dong_san t
    JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
    WHERE t.id = ANY(ARRAY[$baselineIdsSql]::uuid[])
), top_baseline AS (
    SELECT lower(pb.loai_bds) AS loai_bds, lower(pb.khu_vuc) AS khu_vuc
    FROM se214.tin_bat_dong_san t
    JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
    WHERE t.id = '$topId'::uuid
)
SELECT replace(encode(convert_to(json_build_object('id', t.id, 'loaiBds', pb.loai_bds, 'khuVuc', pb.khu_vuc)::text,
                                 'UTF8'), 'base64'), chr(10), '')
FROM se214.tin_bat_dong_san t
JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
JOIN se214.tai_khoan tk ON tk.id = t.chu_id
LEFT JOIN top_baseline tb ON true
WHERE t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong'
  AND t.id <> '$nfr02Listing'::uuid AND tk.id <> '$newUserId3'::uuid
  AND NOT EXISTS (SELECT 1 FROM se214.goi_day_tin g WHERE g.tin_id = t.id
                  AND g.trang_thai = 'dang_hoat_dong' AND g.het_han_luc > CURRENT_TIMESTAMP)
ORDER BY (NOT EXISTS (
             SELECT 1 FROM baseline_groups bg
             WHERE bg.loai_bds = lower(pb.loai_bds) AND bg.khu_vuc = lower(pb.khu_vuc)
         )) DESC,
         (lower(pb.loai_bds) <> tb.loai_bds OR lower(pb.khu_vuc) <> tb.khu_vuc) DESC NULLS LAST,
         t.id LIMIT 1;
"@
    if (-not $targetJsonBase64) { return }
    $listing = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($targetJsonBase64)) | ConvertFrom-Json
    $target = ([guid]$listing.id).ToString()
    $targetLoaiBdsHex = [BitConverter]::ToString([Text.Encoding]::UTF8.GetBytes($listing.loaiBds)).Replace('-', '')
    $targetKhuVucHex = [BitConverter]::ToString([Text.Encoding]::UTF8.GetBytes($listing.khuVuc)).Replace('-', '')
    $Probe.before.targetLoaiBds = $listing.loaiBds
    $Probe.before.targetKhuVuc = $listing.khuVuc
    $Probe.listingId = $target
    $Probe.after = [ordered]@{
        interactionStartedAtUtc = $null; interactionFinishedAtUtc = $null; viewCount = $null
        scoreCount = 0; latestScoreEpoch = $null; elapsedSeconds = $null; recommendations = $null
        targetScored = $false; matchingGroupScoreCount = 0
        beforeMatchingRecsCount = Get-MatchingOrganicCount $Probe.before.recommendations $target $listing.loaiBds $listing.khuVuc
        afterMatchingRecsCount = $null; topIdsChanged = $null; interactionImpactVerified = $false
        cleanupConfirmed = $false
    }

    $Probe.detail = 'The view POST failed or PostgreSQL did not record the view.'
    $t0 = [DateTimeOffset]::UtcNow
    $Probe.after.interactionStartedAtUtc = $t0.ToString('o')
    $epoch = (($t0.ToUnixTimeMilliseconds() / 1000.0) - 2).ToString('0.000', [Globalization.CultureInfo]::InvariantCulture)
    $deadline = $t0.AddSeconds([Math]::Min($MaxUpdateWaitSeconds, 300))
    try {
        $post = Invoke-ProbeHttp -Probe $Probe -Path "/api/listings/$target/views" -Session $session -Csrf $csrf
        if ($post.receipt.curlExitCode -ne 0 -or $post.receipt.httpStatus -ne 200) { return }
        $Probe.after.viewCount = [long](Invoke-ProbeSql "SELECT count(*) FROM se214.lich_su_xem WHERE tai_khoan_id = '$newUserId3'::uuid AND tin_id = '$target'::uuid AND thoi_diem_xem >= to_timestamp($epoch);")
        if ($Probe.after.viewCount -lt 1) { return }

        $Probe.detail = 'No fresh recommendation score rows were observed within the polling deadline.'
        while ([DateTimeOffset]::UtcNow -le $deadline) {
            $scores = Invoke-ProbeSql @"
SELECT json_build_object(
    'scoreCount', count(*),
    'latestScoreEpoch', COALESCE(EXTRACT(EPOCH FROM MAX(d.cap_nhat_luc))::text, ''),
    'targetScored', COALESCE(bool_or(d.tin_id = '$target'::uuid), false),
    'matchingGroupScoreCount', count(*) FILTER (
        WHERE d.tin_id = '$target'::uuid
           OR (lower(pb.loai_bds) = lower(convert_from(decode('$targetLoaiBdsHex', 'hex'), 'UTF8'))
               AND lower(pb.khu_vuc) = lower(convert_from(decode('$targetKhuVucHex', 'hex'), 'UTF8')))
    )
)
FROM se214.diem_goi_y d
JOIN se214.tin_bat_dong_san t ON t.id = d.tin_id
LEFT JOIN se214.phien_ban_tin pb ON pb.id = t.phien_ban_da_duyet_id
WHERE d.tai_khoan_id = '$newUserId3'::uuid AND d.cap_nhat_luc >= to_timestamp($epoch);
"@ | ConvertFrom-Json
            if ($scores.scoreCount -gt 0) {
                $Probe.after.scoreCount = $scores.scoreCount
                $Probe.after.latestScoreEpoch = $scores.latestScoreEpoch
                $Probe.after.targetScored = $scores.targetScored
                $Probe.after.matchingGroupScoreCount = $scores.matchingGroupScoreCount
                $Probe.detail = 'Fresh scores appeared, but could not verify that the viewed listing impacted scores and recommendation ranking.'
                $Probe.after.recommendations = Get-RecommendationState $Probe $session 20
                $t1 = [DateTimeOffset]::UtcNow
                $Probe.after.topIdsChanged = $null
                $Probe.after.afterMatchingRecsCount = $null
                if ($Probe.after.recommendations.validResponse) {
                    $Probe.after.topIdsChanged = -not (Test-IdSequence $Probe.before.recommendations.organicIds $Probe.after.recommendations.organicIds)
                    $Probe.after.afterMatchingRecsCount = Get-MatchingOrganicCount $Probe.after.recommendations $target $listing.loaiBds $listing.khuVuc
                }
                $scoreReflectsView = ($scores.targetScored -eq $true) -or ($scores.matchingGroupScoreCount -gt 0)
                $recReflectsView = ($Probe.after.topIdsChanged -eq $true) -and
                    ($null -ne $Probe.after.afterMatchingRecsCount) -and
                    ($Probe.after.afterMatchingRecsCount -gt $Probe.after.beforeMatchingRecsCount)
                if ($null -ne $Probe.after.afterMatchingRecsCount -and
                    $Probe.after.afterMatchingRecsCount -le $Probe.after.beforeMatchingRecsCount) {
                    $Probe.detail = "Matching recommendations did not increase over baseline (before: $($Probe.after.beforeMatchingRecsCount), after: $($Probe.after.afterMatchingRecsCount))."
                }
                $Probe.after.interactionImpactVerified = $scoreReflectsView -and $recReflectsView
                if ($Probe.after.interactionImpactVerified) {
                    $Probe.detail = 'Fresh relevant scores and a ranking change were observed, but the response or elapsed time failed the update check.'
                    if (($t1 -le $deadline) -and (Test-RecommendationState $Probe.after.recommendations)) {
                        $Probe.after.interactionFinishedAtUtc = $t1.ToString('o')
                        $Probe.after.elapsedSeconds = [Math]::Round(($t1 - $t0).TotalSeconds, 2)
                        $Probe.detail = 'Fresh relevant scores and a changed ranking with more matching recommendations arrived within the update deadline.'
                        $Probe.passed = $true
                        return
                    }
                }
            }
            $remaining = ($deadline - [DateTimeOffset]::UtcNow).TotalMilliseconds
            if ($remaining -gt 0) { Start-Sleep -Milliseconds ([int][Math]::Min($remaining, $PollIntervalSeconds * 1000.0)) }
        }
    } finally {
        if ($null -eq $Probe.after.interactionFinishedAtUtc) {
            $ended = [DateTimeOffset]::UtcNow
            $Probe.after.interactionFinishedAtUtc = $ended.ToString('o')
            $Probe.after.elapsedSeconds = [Math]::Round(($ended - $t0).TotalSeconds, 2)
        }
        try { $Probe.after.cleanupConfirmed = Clear-InteractionFixture -UserId $newUserId3 } catch { }
        if (-not $Probe.after.cleanupConfirmed) {
            $Probe.passed = $false
            $Probe.detail += ' Interaction cleanup could not be confirmed against the scheduler.'
        }
    }
}

function Invoke-ImmediateProbe {
    param($Probe, [bool]$LockOwner, [string]$ExcludedListing)

    $session = $env:S3_HISTORY_SESSION_01
    $historyUserId = Get-SessionUserId $Probe $session 'S3_HISTORY_SESSION_01'
    $Probe.detail = 'Could not find an eligible scored listing in the history account organic response.'
    $Probe.before = Get-RecommendationState $Probe $session 50
    if (-not (Test-RecommendationState $Probe.before)) { return }
    $orderedIds = ($Probe.before.organicIds | ForEach-Object { "'$_'::uuid" }) -join ', '
    $exclude = ''
    if ($ExcludedListing) { $exclude = "AND t.id <> '$ExcludedListing'::uuid" }
    if ($LockOwner) { $exclude += " AND t.chu_id <> '$historyUserId'::uuid" }
    $candidate = Invoke-ProbeSql @"
SELECT json_build_object('id', t.id, 'ownerId', tk.id,
                         'reasonHex', encode(convert_to(t.ly_do_ngung_hien_thi, 'UTF8'), 'hex'))
FROM unnest(ARRAY[$orderedIds]) WITH ORDINALITY AS organic(id, position)
JOIN se214.tin_bat_dong_san t ON t.id = organic.id
JOIN se214.tai_khoan tk ON tk.id = t.chu_id
JOIN se214.diem_goi_y d ON d.tin_id = t.id AND d.tai_khoan_id = '$historyUserId'::uuid
WHERE t.id <> '$nfr02Listing'::uuid AND t.trang_thai = 'da_duyet' AND tk.trang_thai = 'hoat_dong' $exclude
ORDER BY organic.position LIMIT 1;
"@
    if (-not $candidate) { return }
    $candidate = $candidate | ConvertFrom-Json
    $id = ([guid]$candidate.id).ToString()
    $owner = ([guid]$candidate.ownerId).ToString()
    $Probe.listingId = $id
    $Probe.before.scoreRowExists = $true
    $Probe.before.ownerId = $owner
    $Probe.before.userId = $historyUserId
    if ($LockOwner) {
        $change = "UPDATE se214.tai_khoan SET trang_thai = 'bi_khoa' WHERE id = '$owner'::uuid AND trang_thai = 'hoat_dong' RETURNING 1;"
        $restore = "UPDATE se214.tai_khoan SET trang_thai = 'hoat_dong' WHERE id = '$owner'::uuid AND trang_thai = 'bi_khoa' RETURNING 1;"
    } else {
        $originalReason = 'NULL'
        if ($null -ne $candidate.reasonHex) {
            if ($candidate.reasonHex -notmatch '^[0-9a-f]+$') { throw 'Invalid reason snapshot.' }
            $originalReason = "convert_from(decode('$($candidate.reasonHex)', 'hex'), 'UTF8')"
        }
        $reason = 'Probe S3-14 NFR-03'
        $change = "UPDATE se214.tin_bat_dong_san SET trang_thai = 'bi_go_vi_pham', ly_do_ngung_hien_thi = '$reason' WHERE id = '$id'::uuid AND trang_thai = 'da_duyet' AND ly_do_ngung_hien_thi IS NOT DISTINCT FROM $originalReason RETURNING 1;"
        $restore = "UPDATE se214.tin_bat_dong_san SET trang_thai = 'da_duyet', ly_do_ngung_hien_thi = $originalReason WHERE id = '$id'::uuid AND trang_thai = 'bi_go_vi_pham' AND ly_do_ngung_hien_thi = '$reason' RETURNING 1;"
    }
    $changed = $null
    $Probe.detail = 'The guarded visibility fixture update failed.'
    try {
        $changed = @(Invoke-ProbeSql -Sql $change -Mutating)
        if ($changed.Count -ne 1 -or $changed[0] -ne '1') { return }
        $Probe.detail = 'Immediate exclusion or persistence of the original score row could not be verified.'
        $Probe.after = Get-RecommendationState $Probe $session 50
        $Probe.after.checkElapsedMs = $Probe.after.elapsedMs
        $scoreExists = Invoke-ProbeSql "SELECT EXISTS (SELECT 1 FROM se214.diem_goi_y WHERE tai_khoan_id = '$historyUserId'::uuid AND tin_id = '$id'::uuid)::int;"
        $Probe.after.scoreRowExists = $scoreExists -eq '1'
        $Probe.passed = (Test-RecommendationState $Probe.after) -and $Probe.after.scoreRowExists -and
            ($Probe.after.organicIds -notcontains $id) -and ($Probe.after.sponsoredIds -notcontains $id)
        if ($Probe.passed) { $Probe.detail = 'The listing disappeared immediately while its score row remained.' }
    } finally {
        try {
            if ($null -eq $changed -or $changed.Count -eq 1) {
                $Probe.restored = (Invoke-ProbeSql -Sql $restore -Mutating) -eq '1'
            }
        } catch { $Probe.restored = $false }
        if ($Probe.restored -ne $true) {
            $Probe.passed = $false
            $Probe.detail += ' Fixture restoration could not be confirmed.'
        }
    }
}

function New-JobLeaseRestoreSql {
    param([string]$Snapshot, [string]$Token)

    if ($Snapshot -ceq 'absent') {
        return "DELETE FROM se214.job_lease WHERE job_name = '$jobName' AND lease_token = '$Token' RETURNING 1;"
    }
    if ($Snapshot -cnotmatch '^(?:[0-9a-f]{2})+\z') { throw 'Invalid job lease snapshot.' }
    return @"
UPDATE se214.job_lease j
SET (instance_id, lease_token, lease_until, last_heartbeat, last_processed_at, last_failed_at) =
    (old.instance_id, old.lease_token, old.lease_until, old.last_heartbeat, old.last_processed_at, old.last_failed_at)
FROM json_populate_record(NULL::se214.job_lease, convert_from(decode('$Snapshot', 'hex'), 'UTF8')::json) old
WHERE j.job_name = '$jobName' AND j.lease_token = '$Token' RETURNING 1;
"@
}

function Invoke-JobFailureProbe {
    param($Probe, $FallbackTopIds)

    $session = $env:S3_HISTORY_SESSION_01
    $historyUserId = Get-SessionUserId $Probe $session 'S3_HISTORY_SESSION_01'
    $Probe.detail = 'The fallback comparison requires a passing missing-scores probe.'
    if ($FallbackTopIds.Count -eq 0) { return }
    $Probe.detail = 'Could not verify the job_lease migration columns.'
    $columns = @(Invoke-ProbeSql "SELECT column_name FROM information_schema.columns WHERE table_schema = 'se214' AND table_name = 'job_lease';")
    $required = @('job_name', 'instance_id', 'lease_token', 'lease_until', 'last_heartbeat', 'last_processed_at', 'last_failed_at')
    if (@($required | Where-Object { $columns -notcontains $_ }).Count -gt 0) { return }

    $Probe.detail = 'Could not capture the history account baseline and confirm stored scores.'
    $Probe.before = Get-RecommendationState $Probe $session 20
    if (-not (Test-RecommendationState $Probe.before)) { return }
    $currentScores = Invoke-ProbeSql "SELECT count(*) FROM se214.diem_goi_y WHERE tai_khoan_id = '$historyUserId'::uuid;"
    $Probe.before.scoreCount = [long]$currentScores
    if ($currentScores -eq '0') { return }
    $Probe.before.matchesFallbackIds = Test-IdSequence $Probe.before.organicIds $FallbackTopIds

    $Probe.detail = 'The job lease snapshot or guarded failure injection could not be confirmed.'
    $token = 'nfr03-probe-token-' + [guid]::NewGuid().ToString('N')
    $Probe.before.leaseExisted = $null
    $Probe.before.leaseExpiredBeforeInject = $false
    $Probe.before.waitedForExpiredLeaseMs = 0
    $injected = $false
    $mutationAttempted = $false
    $ownsLease = $null
    $lastAttemptRestore = $null
    $lastAttemptLeaseExisted = $null
    $ownsLeaseSql = "SELECT EXISTS (SELECT 1 FROM se214.job_lease WHERE job_name = '$jobName' AND lease_token = '$token')::int;"
    $leaseSnapshotSql = @"
SELECT NOT EXISTS (
    SELECT 1 FROM se214.job_lease WHERE job_name = '$jobName' AND lease_until > clock_timestamp()
) AS expired_or_absent, COALESCE((
    SELECT encode(convert_to(row_to_json(j)::text, 'UTF8'), 'hex')
    FROM se214.job_lease j WHERE j.job_name = '$jobName'
), 'absent') AS snapshot
"@
    $leaseTimer = [Diagnostics.Stopwatch]::StartNew()
    $waitBudgetMs = $LeaseWaitSeconds * 1000.0
    try {
        do {
            $candidate = $null
            try {
                $candidate = Invoke-ProbeSql @"
SELECT json_build_object('expiredOrAbsent', pre.expired_or_absent, 'snapshot', pre.snapshot)
FROM ($leaseSnapshotSql) pre;
"@ | ConvertFrom-Json
            } catch { }
            if ($null -ne $candidate -and $candidate.expiredOrAbsent -eq $true) {
                $remaining = $waitBudgetMs - $leaseTimer.Elapsed.TotalMilliseconds
                if ($remaining -le 0) { break }
                $lockTimeoutMs = [int][Math]::Min(10000, [Math]::Max(1, $remaining))
                $candidateSnapshot = $candidate.snapshot
                # Keep the restore SQL before sending a mutation that may commit without returning a response.
                $lastAttemptRestore = New-JobLeaseRestoreSql -Snapshot $candidateSnapshot -Token $token
                $lastAttemptLeaseExisted = $candidateSnapshot -cne 'absent'
                $mutationAttempted = $true

                try {
                    $attempt = Invoke-ProbeSql -Mutating -Sql @"
BEGIN;
SET LOCAL lock_timeout = '${lockTimeoutMs}ms';
LOCK TABLE se214.job_lease IN EXCLUSIVE MODE;
WITH pre AS MATERIALIZED (
    $leaseSnapshotSql
), injected AS (
    INSERT INTO se214.job_lease (job_name, instance_id, lease_token, lease_until, last_heartbeat, last_processed_at, last_failed_at)
    SELECT '$jobName', 'nfr03-probe-fail-sim', '$token', clock_timestamp() + interval '5 minutes',
           clock_timestamp(), clock_timestamp() - interval '2 minutes', clock_timestamp()
    FROM pre
    WHERE pre.expired_or_absent AND pre.snapshot = '$candidateSnapshot'
    ON CONFLICT (job_name) DO UPDATE SET instance_id = EXCLUDED.instance_id, lease_token = EXCLUDED.lease_token,
        lease_until = EXCLUDED.lease_until, last_heartbeat = EXCLUDED.last_heartbeat,
        last_failed_at = GREATEST(COALESCE(se214.job_lease.last_processed_at, clock_timestamp()) + interval '10 seconds', clock_timestamp())
    WHERE se214.job_lease.lease_until <= clock_timestamp()
    RETURNING 1
)
SELECT json_build_object('expiredOrAbsent', pre.expired_or_absent,
                         'injected', EXISTS (SELECT 1 FROM injected), 'snapshot', pre.snapshot)
FROM pre;
COMMIT;
"@ | ConvertFrom-Json
                    if ($null -eq $attempt -or $attempt.injected -isnot [bool]) { throw 'Invalid job lease injection response.' }
                    $injected = $attempt.injected
                    if ($injected) { break }
                    $ownsLease = '0'
                } catch {
                    $ownsLease = $null
                    try { $ownsLease = Invoke-ProbeSql $ownsLeaseSql } catch { }
                    # Preserve this attempt's snapshot until an uncertain commit has been resolved.
                    if ($ownsLease -ne '0') {
                        $Probe.detail = 'Failure injection SQL did not return a usable response.'
                        return
                    }
                }
            }

            $remaining = $waitBudgetMs - $leaseTimer.Elapsed.TotalMilliseconds
            if ($remaining -gt 0) { Start-Sleep -Milliseconds ([int][Math]::Min(1000, $remaining)) }
        } while ($leaseTimer.Elapsed.TotalMilliseconds -lt $waitBudgetMs)

        $Probe.before.waitedForExpiredLeaseMs = $leaseTimer.ElapsedMilliseconds
        if (-not $injected) {
            $Probe.detail = 'Timed out before failure could be injected into an expired or absent job lease.'
            return
        }
        $Probe.before.leaseExpiredBeforeInject = $true
        $Probe.before.leaseExisted = $lastAttemptLeaseExisted

        $Probe.detail = 'The failure response did not reproduce the missing-scores fallback order or BR-06 behavior.'
        $Probe.after = Get-RecommendationState $Probe $session 20
        $Probe.after.matchesFallbackIds = Test-IdSequence $Probe.after.organicIds $FallbackTopIds
        if ((Test-RecommendationState $Probe.after -FallbackOrder) -and $Probe.after.matchesFallbackIds) {
            $Probe.passed = -not $Probe.before.matchesFallbackIds
            $Probe.detail = if ($Probe.passed) {
                'During the injected failure, organic IDs matched the scoreless GPS fallback sequence.'
            } else {
                'Both history responses matched the scoreless fallback, so the ranking change could not be verified.'
            }
        }
    } finally {
        $restoreNeeded = $injected
        if (-not $injected) {
            $Probe.before.waitedForExpiredLeaseMs = $leaseTimer.ElapsedMilliseconds
            if ($mutationAttempted) {
                # A failed recheck still allows token-guarded restoration if the catch saw our token.
                try {
                    $ownershipCheck = Invoke-ProbeSql $ownsLeaseSql
                    if ($ownershipCheck -in @('0', '1')) { $ownsLease = $ownershipCheck }
                } catch { }
                if ($ownsLease -eq '1') {
                    $restoreNeeded = $true
                    $Probe.before.leaseExpiredBeforeInject = $true
                    $Probe.before.leaseExisted = $lastAttemptLeaseExisted
                    $Probe.passed = $false
                    $Probe.detail = 'Failure injection SQL threw after committing the lease token.'
                } elseif ($ownsLease -ne '0') {
                    $Probe.restored = $false
                    $Probe.passed = $false
                    $Probe.detail += ' Could not determine whether the job lease requires restoration.'
                }
            }
        }
        if ($restoreNeeded) {
            try {
                $Probe.restored = (Invoke-ProbeSql -Sql $lastAttemptRestore -Mutating) -eq '1'
            } catch { $Probe.restored = $false }
            if ($Probe.restored -ne $true) {
                $Probe.passed = $false
                $Probe.detail += ' Job lease restoration could not be confirmed.'
            } elseif (-not $injected) {
                $Probe.detail += ' Restored the pre-injection snapshot.'
            }
        }
    }
}

if ([string]::IsNullOrWhiteSpace($RunId)) { $RunId = 'nfr03-probe-' + (Get-Date -Format 'yyyyMMdd-HHmmss') }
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
    $setupFailure = 'Cookie names and polling intervals must be valid.'
    if ($SessionCookieName -notmatch '^[A-Za-z0-9_.-]+$' -or $CsrfCookieName -notmatch '^[A-Za-z0-9_.-]+$' -or
        $MaxUpdateWaitSeconds -le 0 -or $PollIntervalSeconds -le 0) { throw 'Invalid probe settings.' }

    $setupFailure = 'NFR helper, curl.exe, or managed PostgreSQL container validation failed.'
    Import-Module (Join-Path $PSScriptRoot 'NfrHelpers.psm1') -Force -DisableNameChecking
    $null = Get-Command curl.exe
    $container = Assert-ManagedNfrContainer -ContainerName $DockerContainer -ExpectedDatabase $Database -DockerRunner ${function:Invoke-DefaultDockerCommand}
    if (-not $container.IsRunning) { throw 'Container is stopped.' }

    $setupFailure = 'The NFR session environment script could not be loaded.'
    if (-not $SessionEnvScript -and (-not $env:S3_NEW_SESSION_01 -or -not $env:S3_NEW_SESSION_03 -or -not $env:S3_HISTORY_SESSION_01)) {
        $SessionEnvScript = Join-Path $PSScriptRoot 'session-env.local.ps1'
    }
    if ($SessionEnvScript) { . $SessionEnvScript *> $null }
    $ready = $true
} catch { }

$fallbackTopIds = @()
$removedListing = ''
$cases = [ordered]@{
    'NFR03-FALLBACK-MISSING-SCORES' = { Invoke-MissingScoresProbe $probe }
    'NFR03-INTERACTION-UPDATE-5M' = { Invoke-InteractionProbe $probe }
    'NFR03-REMOVE-LISTING-IMMEDIATE' = { Invoke-ImmediateProbe $probe $false '' }
    'NFR03-LOCK-OWNER-IMMEDIATE' = { Invoke-ImmediateProbe $probe $true $removedListing }
    'NFR03-FALLBACK-JOB-FAILURE' = { Invoke-JobFailureProbe $probe $fallbackTopIds }
}
$results = @(foreach ($name in $cases.Keys) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $probe = [pscustomobject]@{
        name = $name; startedAtUtc = [DateTimeOffset]::UtcNow.ToString('o'); finishedAtUtc = $null
        elapsedMs = $null; listingId = $null; http = (New-Object 'System.Collections.Generic.List[object]')
        before = $null; after = $null; restored = $null; passed = $false; detail = $setupFailure
    }
    if ($ready) {
        try { & $cases[$name] } catch { $probe.passed = $false }
    }
    if ($name -eq 'NFR03-FALLBACK-MISSING-SCORES' -and $probe.passed) { $fallbackTopIds = $probe.after.organicIds }
    if ($name -eq 'NFR03-REMOVE-LISTING-IMMEDIATE' -and $probe.listingId) { $removedListing = $probe.listingId }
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
[IO.File]::WriteAllText((Join-Path $runDir 'nfr-03-dynamic-probe.json'), ($summary | ConvertTo-Json -Depth 12), $utf8NoBom)
$markdown = @(
    '# NFR-03 dynamic probe'
    ''
    "- Run-ID: $RunId"
    "- BaseUrl: $origin"
    "- GitCommit: $gitCommit"
    "- StartedAtUtc: $($summary.startedAtUtc)"
    "- FinishedAtUtc: $($summary.finishedAtUtc)"
    "- allPassed: $($summary.allPassed)"
    ''
    '| Probe | HTTP statuses in request order | Elapsed (ms) | Passed | Detail |'
    '|---|---|---:|---|---|'
    foreach ($probe in $results) {
        $statuses = ($probe.http | ForEach-Object { if ($null -ne $_.httpStatus) { $_.httpStatus } else { '-' } }) -join ', '
        "| $($probe.name) | $statuses | $($probe.elapsedMs) | $($probe.passed) | $($probe.detail) |"
    }
)
[IO.File]::WriteAllLines((Join-Path $runDir 'nfr-03-dynamic-probe.md'), [string[]]$markdown, $utf8NoBom)
$results | Format-Table name, passed, elapsedMs, detail -AutoSize
if ($summary.allPassed) { exit 0 }
exit 1
