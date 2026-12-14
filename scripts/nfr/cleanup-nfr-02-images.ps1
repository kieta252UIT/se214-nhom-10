<#
.SYNOPSIS
    Xoa sach cac anh tong hop NFR-02 trong prefix co lap nfr-s3/<ListingId>/
    tren Supabase Storage sau khi hoan tat do NFR-02.
#>
[CmdletBinding()]
param(
    [ValidateRange(8, 12)]
    [int]$ImageCount = 8,

    [string]$ListingId = '32000000-0000-4000-8010-000000000004',
    [string]$Extension = '.jpg',
    [string]$EnvFile = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if (-not [string]::IsNullOrWhiteSpace($EnvFile) -and (Test-Path -LiteralPath $EnvFile)) {
    foreach ($line in (Get-Content -LiteralPath $EnvFile)) {
        if ([string]::IsNullOrWhiteSpace($line) -or $line.TrimStart().StartsWith('#')) { continue }
        $parts = $line -split '=', 2
        if ($parts.Length -eq 2) {
            $k = $parts[0].Trim()
            $v = $parts[1].Trim().Trim('"').Trim("'")
            if (-not [string]::IsNullOrWhiteSpace($k) -and [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($k))) {
                [Environment]::SetEnvironmentVariable($k, $v, 'Process')
            }
        }
    }
}

$supabaseUrl = [Environment]::GetEnvironmentVariable('SUPABASE_URL')
$serviceRoleKey = [Environment]::GetEnvironmentVariable('SUPABASE_SERVICE_ROLE_KEY')
$bucket = [Environment]::GetEnvironmentVariable('SUPABASE_STORAGE_BUCKET')
if ([string]::IsNullOrWhiteSpace($bucket)) { $bucket = 'anh-tin' }

if ([string]::IsNullOrWhiteSpace($supabaseUrl) -or [string]::IsNullOrWhiteSpace($serviceRoleKey)) {
    throw 'Thieu SUPABASE_URL hoac SUPABASE_SERVICE_ROLE_KEY trong bien moi truong (hoac truyen -EnvFile).'
}

$baseUrl = $supabaseUrl.TrimEnd('/')
$headers = @{
    'apikey'        = $serviceRoleKey.Trim()
    'Authorization' = "Bearer $($serviceRoleKey.Trim())"
}

for ($idx = 1; $idx -le $ImageCount; $idx++) {
    $objectKey = ("nfr-s3/$ListingId/anh-{0:D2}$Extension" -f $idx)
    $uri = "$baseUrl/storage/v1/object/$bucket/$objectKey"
    try {
        Invoke-RestMethod -Method Delete -Uri $uri -Headers $headers | Out-Null
        Write-Host "  [DELETED] $objectKey"
    } catch {
        Write-Warning "  [SKIP] Khong xoa duoc (co the khong ton tai): $objectKey - $($_.Exception.Message)"
    }
}

Write-Host 'Da hoan tat don dep prefix nfr-s3/ tren Supabase Storage.'
