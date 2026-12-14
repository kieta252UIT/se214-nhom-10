<#
.SYNOPSIS
    Cap phien thu hop le (se214.phien_xac_thuc) cho nhom 'nguoi_moi' va 'co_lich_su'
    tren CSDL co lap s3_nfr_* de chay k6 NFR-03 (khong ghi cookie vao Git/JSON).

.DESCRIPTION
    Su dung dung thuat toan bam ma_cookie_bam = Base64UrlNoPadding(SHA-256(rawCookie))
    khop 100% voi DefaultAuthBrowserSessionLifecycleAdapter.java.
    Xuat tep local scripts/nfr/session-env.local.ps1 (da nam trong .gitignore) de dot-source.
#>
[CmdletBinding()]
param(
    [string]$DockerContainer = 'se214-nfr-postgres',
    [string]$Database = 's3_nfr_load',
    [string]$PgUser = 'se214_nfr',
    [int]$SessionsPerGroup = 3,
    [string]$OutputEnvScript = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($OutputEnvScript)) {
    $OutputEnvScript = Join-Path $PSScriptRoot 'session-env.local.ps1'
}

function ConvertTo-Base64UrlNoPadding {
    param([byte[]]$Bytes)
    return [Convert]::ToBase64String($Bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

function New-RawSessionCookie {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
    } finally {
        $rng.Dispose()
    }
    return ConvertTo-Base64UrlNoPadding -Bytes $bytes
}

function Get-SessionCookieHash {
    param([string]$RawCookie)
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $inputBytes = [System.Text.Encoding]::UTF8.GetBytes($RawCookie.Trim())
        $hashBytes = $sha.ComputeHash($inputBytes)
        return ConvertTo-Base64UrlNoPadding -Bytes $hashBytes
    } finally {
        $sha.Dispose()
    }
}

# Tai khoan hoat_dong (i % 37 != 0):
#   nguoi_moi  : i = 3, 4, 5, ... (KHONG co lich_su_xem)
#   co_lich_su : i = 501, 502, 503, ... (CO lich_su_xem + hang doi tinh diem)
$newUserIndices = @()
$cand = 3
while ($newUserIndices.Count -lt $SessionsPerGroup) {
    if (($cand % 37) -ne 0) { $newUserIndices += $cand }
    $cand++
}

$historyUserIndices = @()
$cand = 501
while ($historyUserIndices.Count -lt $SessionsPerGroup) {
    if (($cand % 37) -ne 0) { $historyUserIndices += $cand }
    $cand++
}

$sqlLines = New-Object System.Collections.Generic.List[string]
$envLines = New-Object System.Collections.Generic.List[string]

$sqlLines.Add('-- Auto-generated transient NFR-03 test sessions (isolated s3_nfr_* DB only)')
$sqlLines.Add('BEGIN;')
$sqlLines.Add('DO $$')
$sqlLines.Add('BEGIN')
$sqlLines.Add("    IF current_database() !~ '^s3_nfr_' THEN")
$sqlLines.Add("        RAISE EXCEPTION 'Tu choi cap phien NFR: chi chay tren DB s3_nfr_*';")
$sqlLines.Add('    END IF;')
$sqlLines.Add('END $$;')
$sqlLines.Add("DELETE FROM se214.phien_xac_thuc WHERE id::text LIKE '32000000-0000-4000-8090-%';")

$envLines.Add('# Generated locally by provision-nfr-sessions.ps1 — DO NOT COMMIT (gitignored)')
$envLines.Add('# Dot-source before running k6 NFR-03:  . .\scripts\nfr\session-env.local.ps1')

$seq = 1
$dummyCipherHex = '000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f'

for ($k = 0; $k -lt $newUserIndices.Count; $k++) {
    $accIdx = $newUserIndices[$k]
    $accId = ('32000000-0000-4000-8000-{0:D12}' -f $accIdx)
    $sessionId = ('32000000-0000-4000-8090-{0:D12}' -f $seq)
    $supaSessId = ('32000000-0000-4000-8091-{0:D12}' -f $seq)
    $rawCookie = New-RawSessionCookie
    $cookieHash = Get-SessionCookieHash -RawCookie $rawCookie
    $envVarName = ('S3_NEW_SESSION_{0:D2}' -f ($k + 1))

    $sqlLines.Add(@"
INSERT INTO se214.phien_xac_thuc (
    id, tai_khoan_id, ma_cookie_bam, moc_thu_hoi_luc_cap,
    supabase_session_id, access_token_ma_hoa, refresh_token_ma_hoa,
    access_token_het_han_luc, phien_ban_khoa_ma_hoa
) VALUES (
    '$sessionId'::uuid, '$accId'::uuid, '$cookieHash', 0,
    '$supaSessId'::uuid, decode('$dummyCipherHex', 'hex'), decode('$dummyCipherHex', 'hex'),
    CURRENT_TIMESTAMP + interval '7 days', 'v1'
);
"@)
    $envLines.Add("`$env:$envVarName = '$rawCookie'")
    $seq++
}

for ($k = 0; $k -lt $historyUserIndices.Count; $k++) {
    $accIdx = $historyUserIndices[$k]
    $accId = ('32000000-0000-4000-8000-{0:D12}' -f $accIdx)
    $sessionId = ('32000000-0000-4000-8090-{0:D12}' -f $seq)
    $supaSessId = ('32000000-0000-4000-8091-{0:D12}' -f $seq)
    $rawCookie = New-RawSessionCookie
    $cookieHash = Get-SessionCookieHash -RawCookie $rawCookie
    $envVarName = ('S3_HISTORY_SESSION_{0:D2}' -f ($k + 1))

    $sqlLines.Add(@"
INSERT INTO se214.phien_xac_thuc (
    id, tai_khoan_id, ma_cookie_bam, moc_thu_hoi_luc_cap,
    supabase_session_id, access_token_ma_hoa, refresh_token_ma_hoa,
    access_token_het_han_luc, phien_ban_khoa_ma_hoa
) VALUES (
    '$sessionId'::uuid, '$accId'::uuid, '$cookieHash', 0,
    '$supaSessId'::uuid, decode('$dummyCipherHex', 'hex'), decode('$dummyCipherHex', 'hex'),
    CURRENT_TIMESTAMP + interval '7 days', 'v1'
);
"@)
    $envLines.Add("`$env:$envVarName = '$rawCookie'")
    $seq++
}

$sqlLines.Add('COMMIT;')

$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$tempSqlPath = Join-Path ([System.IO.Path]::GetTempPath()) ("se214-nfr-sessions-" + [Guid]::NewGuid().ToString('N') + '.sql')
[System.IO.File]::WriteAllLines($tempSqlPath, $sqlLines, $utf8NoBom)
$remotePath = '/tmp/provision-nfr-sessions.sql'
try {
    & docker cp $tempSqlPath "${DockerContainer}:${remotePath}" | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Khong the sao chep SQL cap phien vao container $DockerContainer."
    }
    try {
        & docker exec -e PGCLIENTENCODING=UTF8 $DockerContainer psql -X -v ON_ERROR_STOP=1 -U $PgUser -d $Database -f $remotePath
        if ($LASTEXITCODE -ne 0) {
            throw "Cap phien NFR-03 vao PostgreSQL that bai (exit code $LASTEXITCODE)."
        }
    } finally {
        & docker exec $DockerContainer rm -f $remotePath | Out-Null
    }
} finally {
    Remove-Item -LiteralPath $tempSqlPath -Force -ErrorAction SilentlyContinue
}

[System.IO.File]::WriteAllLines($OutputEnvScript, $envLines, $utf8NoBom)

Write-Host "Da cap xong $($newUserIndices.Count) phien nguoi_moi va $($historyUserIndices.Count) phien co_lich_su tren DB '$Database'."
Write-Host "File bien moi truong cuc bo (gitignored): $OutputEnvScript"
Write-Host 'De nap cookie vao PowerShell hien tai (khong in gia tri ra man hinh), chay:'
Write-Host "  . `"$OutputEnvScript`""
