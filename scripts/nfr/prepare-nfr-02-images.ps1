<#
.SYNOPSIS
    Tao (hoac doc) 8-12 anh JPEG hop le cho tin muc tieu NFR-02 (>= 8 anh),
    sinh file SQL gan vao se214.anh_tin, va tuy chon upload len Supabase Storage
    duoi prefix co lap nfr-s3/<ListingId>/.

.DESCRIPTION
    Mac dinh script tu ve moi 100% bang .NET System.Drawing (1200x800 px, ~120-260 KB/anh)
    de do FCP/LCP trung thuc, tuyet doi khong doc bat ky anh ca nhan nao tren may.
    Chi upload len Supabase khi nguoi dung chu dong truyen -UploadToSupabase.
#>
[CmdletBinding()]
param(
    [ValidateRange(8, 12)]
    [int]$ImageCount = 8,

    [string]$ListingId = '32000000-0000-4000-8010-000000000004',
    [string]$VersionId = '32000000-0000-4000-8020-000000000004',

    # Tuy chon: neu nguoi dung chu dong muon dung thu muc anh mau rieng
    [string]$SourceImagesDir = '',

    [string]$OutputDir = '',

    [switch]$UploadToSupabase,
    [string]$EnvFile = '',

    [switch]$ApplySql,
    [string]$DockerContainer = 'se214-nfr-postgres',
    [string]$Database = 's3_nfr_load',
    [string]$PgUser = 'se214_nfr'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    $OutputDir = Join-Path $PSScriptRoot '.generated\nfr02-images'
}
$GeneratedRoot = Join-Path $PSScriptRoot '.generated'
New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
New-Item -ItemType Directory -Path $GeneratedRoot -Force | Out-Null

function Load-EnvFileIfNeeded {
    param([string]$Path)
    if ([string]::IsNullOrWhiteSpace($Path) -or -not (Test-Path -LiteralPath $Path)) {
        return
    }
    foreach ($line in (Get-Content -LiteralPath $Path)) {
        if ([string]::IsNullOrWhiteSpace($line) -or $line.TrimStart().StartsWith('#')) {
            continue
        }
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

function New-SyntheticPropertyJpeg {
    param(
        [string]$FilePath,
        [int]$Index,
        [int]$Total
    )
    Add-Type -AssemblyName System.Drawing

    $width = 1200
    $height = 800
    $bmp = New-Object System.Drawing.Bitmap($width, $height, [System.Drawing.Imaging.PixelFormat]::Format24bppRgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    try {
        $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias

        # Bang mau khac nhau theo chi so anh de tao chi tiet thuc cho JPEG (~150-260 KB)
        $palettes = @(
            @([System.Drawing.Color]::FromArgb(24, 62, 102), [System.Drawing.Color]::FromArgb(72, 138, 179)),
            @([System.Drawing.Color]::FromArgb(30, 86, 68),  [System.Drawing.Color]::FromArgb(95, 166, 132)),
            @([System.Drawing.Color]::FromArgb(92, 52, 34),  [System.Drawing.Color]::FromArgb(186, 126, 82)),
            @([System.Drawing.Color]::FromArgb(62, 46, 98),  [System.Drawing.Color]::FromArgb(136, 114, 184)),
            @([System.Drawing.Color]::FromArgb(38, 72, 92),  [System.Drawing.Color]::FromArgb(118, 162, 186)),
            @([System.Drawing.Color]::FromArgb(88, 66, 36),  [System.Drawing.Color]::FromArgb(174, 146, 96)),
            @([System.Drawing.Color]::FromArgb(34, 82, 92),  [System.Drawing.Color]::FromArgb(98, 164, 170)),
            @([System.Drawing.Color]::FromArgb(74, 48, 64),  [System.Drawing.Color]::FromArgb(158, 112, 138))
        )
        $pair = $palettes[($Index - 1) % $palettes.Count]
        $rect = New-Object System.Drawing.Rectangle(0, 0, $width, $height)
        $grad = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, $pair[0], $pair[1], 35.0)
        try {
            $g.FillRectangle($grad, $rect)
        } finally {
            $grad.Dispose()
        }

        # Ve hoa tiet kien truc/nhieu tinh xac dinh theo seed de anh co dung luong thuc te
        $rng = New-Object System.Random(21400 + $Index * 137)
        for ($k = 0; $k -lt 420; $k++) {
            $x = $rng.Next(0, $width - 40)
            $y = $rng.Next(0, $height - 40)
            $w = $rng.Next(20, 140)
            $h = $rng.Next(20, 110)
            $alpha = $rng.Next(18, 65)
            $shade = $rng.Next(180, 255)
            $brush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb($alpha, $shade, $shade, $shade))
            try {
                $g.FillRectangle($brush, $x, $y, $w, $h)
            } finally {
                $brush.Dispose()
            }
        }

        # Ve luoi + khung mo phong mat tien/noi that bat dong san
        $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(90, 255, 255, 255), 2)
        try {
            for ($gx = 40; $gx -lt $width; $gx += 80) {
                $g.DrawLine($pen, $gx, 0, $gx, $height)
            }
            for ($gy = 40; $gy -lt $height; $gy += 80) {
                $g.DrawLine($pen, 0, $gy, $width, $gy)
            }
        } finally {
            $pen.Dispose()
        }

        # Khung chu nhan dien anh NFR-02
        $bannerBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(185, 15, 23, 42))
        $textBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
        $subBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(220, 226, 232, 240))
        $titleFont = New-Object System.Drawing.Font('Segoe UI', 42, [System.Drawing.FontStyle]::Bold)
        $subFont = New-Object System.Drawing.Font('Segoe UI', 20, [System.Drawing.FontStyle]::Regular)
        try {
            $g.FillRectangle($bannerBrush, 80, 280, 1040, 230)
            $g.DrawString(("SE214 NFR-02 - ANH {0:D2}/{1:D2}" -f $Index, $Total), $titleFont, $textBrush, 120, 320)
            $g.DrawString("Anh tong hop phuc vu do Lighthouse Mobile 4G (1200x800 JPEG)", $subFont, $subBrush, 120, 415)
        } finally {
            $bannerBrush.Dispose()
            $textBrush.Dispose()
            $subBrush.Dispose()
            $titleFont.Dispose()
            $subFont.Dispose()
        }

        $jpegCodec = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() |
            Where-Object { $_.MimeType -eq 'image/jpeg' } |
            Select-Object -First 1
        $encParams = New-Object System.Drawing.Imaging.EncoderParameters(1)
        $encParams.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter([System.Drawing.Imaging.Encoder]::Quality, [long]90)
        try {
            $bmp.Save($FilePath, $jpegCodec, $encParams)
        } finally {
            $encParams.Dispose()
        }
    } finally {
        $g.Dispose()
        $bmp.Dispose()
    }
}

$prepared = @()

if (-not [string]::IsNullOrWhiteSpace($SourceImagesDir)) {
    if (-not (Test-Path -LiteralPath $SourceImagesDir)) {
        throw "Khong tim thay thu muc SourceImagesDir: $SourceImagesDir"
    }
    $sourceFiles = Get-ChildItem -LiteralPath $SourceImagesDir -File |
        Where-Object { $_.Extension -match '^\.(jpg|jpeg|png|webp)$' } |
        Sort-Object Name |
        Select-Object -First $ImageCount
    if ($sourceFiles.Count -lt $ImageCount) {
        throw "Thu muc $SourceImagesDir chi co $($sourceFiles.Count) anh hop le, can it nhat $ImageCount anh."
    }
    for ($idx = 1; $idx -le $ImageCount; $idx++) {
        $src = $sourceFiles[$idx - 1]
        $ext = $src.Extension.ToLowerInvariant()
        $mime = switch ($ext) {
            '.png'  { 'image/png' }
            '.webp' { 'image/webp' }
            default { 'image/jpeg' }
        }
        $destName = ('anh-{0:D2}{1}' -f $idx, $ext)
        $destPath = Join-Path $OutputDir $destName
        Copy-Item -LiteralPath $src.FullName -Destination $destPath -Force
        $prepared += [pscustomobject]@{
            Index     = $idx
            ImageId   = ('32000000-0000-4000-8050-{0:D12}' -f $idx)
            FilePath  = $destPath
            MimeType  = $mime
            SizeBytes = (Get-Item -LiteralPath $destPath).Length
            ObjectKey = "nfr-s3/$ListingId/$destName"
        }
    }
} else {
    for ($idx = 1; $idx -le $ImageCount; $idx++) {
        $destName = ('anh-{0:D2}.jpg' -f $idx)
        $destPath = Join-Path $OutputDir $destName
        New-SyntheticPropertyJpeg -FilePath $destPath -Index $idx -Total $ImageCount
        $item = Get-Item -LiteralPath $destPath
        $prepared += [pscustomobject]@{
            Index     = $idx
            ImageId   = ('32000000-0000-4000-8050-{0:D12}' -f $idx)
            FilePath  = $destPath
            MimeType  = 'image/jpeg'
            SizeBytes = $item.Length
            ObjectKey = "nfr-s3/$ListingId/$destName"
        }
    }
}

Write-Host "Da chuan bi $($prepared.Count) anh NFR-02 tai: $OutputDir"
$prepared | Select-Object Index, ImageId, MimeType, SizeBytes, ObjectKey | Format-Table -AutoSize

# Sinh file SQL gan anh vao se214.anh_tin cho tin NFR-02 (co bao ve s3_nfr_*)
$sqlLines = New-Object System.Collections.Generic.List[string]
$sqlLines.Add('-- Auto-generated by prepare-nfr-02-images.ps1 (S3-13)')
$sqlLines.Add('BEGIN;')
$sqlLines.Add('DO $$')
$sqlLines.Add('BEGIN')
$sqlLines.Add("    IF current_database() !~ '^s3_nfr_' THEN")
$sqlLines.Add("        RAISE EXCEPTION 'Tu choi gan anh NFR-02: chi chay tren DB s3_nfr_*';")
$sqlLines.Add('    END IF;')
$sqlLines.Add('END $$;')
$sqlLines.Add('')
$sqlLines.Add("DELETE FROM se214.anh_tin WHERE phien_ban_tin_id = '$VersionId'::uuid;")
$sqlLines.Add('')

foreach ($img in $prepared) {
    $sqlLines.Add(@"
INSERT INTO se214.anh_tin (
    id, chu_id, phien_ban_tin_id, khoa_tep_goc, khoa_anh_hien_thi,
    mime_type, kich_thuoc_byte, thu_tu, trang_thai
)
SELECT
    '$($img.ImageId)'::uuid,
    t.chu_id,
    '$VersionId'::uuid,
    '$($img.ObjectKey)',
    '$($img.ObjectKey)',
    '$($img.MimeType)',
    $($img.SizeBytes),
    $($img.Index),
    'da_gan'
FROM se214.tin_bat_dong_san t
WHERE t.id = '$ListingId'::uuid
ON CONFLICT (id) DO UPDATE SET
    khoa_tep_goc = EXCLUDED.khoa_tep_goc,
    khoa_anh_hien_thi = EXCLUDED.khoa_anh_hien_thi,
    mime_type = EXCLUDED.mime_type,
    kich_thuoc_byte = EXCLUDED.kich_thuoc_byte,
    thu_tu = EXCLUDED.thu_tu,
    trang_thai = EXCLUDED.trang_thai;
"@)
}

$sqlLines.Add('COMMIT;')

$sqlPath = Join-Path $GeneratedRoot 'seed-nfr-02-images.sql'
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllLines($sqlPath, $sqlLines, $utf8NoBom)
Write-Host "Da sinh file SQL gan anh: $sqlPath"

if ($UploadToSupabase) {
    Load-EnvFileIfNeeded -Path $EnvFile
    $supabaseUrl = [Environment]::GetEnvironmentVariable('SUPABASE_URL')
    $serviceRoleKey = [Environment]::GetEnvironmentVariable('SUPABASE_SERVICE_ROLE_KEY')
    $bucket = [Environment]::GetEnvironmentVariable('SUPABASE_STORAGE_BUCKET')
    if ([string]::IsNullOrWhiteSpace($bucket)) { $bucket = 'anh-tin' }

    if ([string]::IsNullOrWhiteSpace($supabaseUrl) -or [string]::IsNullOrWhiteSpace($serviceRoleKey)) {
        throw 'Thieu SUPABASE_URL hoac SUPABASE_SERVICE_ROLE_KEY trong bien moi truong (hoac truyen -EnvFile).'
    }

    $baseUrl = $supabaseUrl.TrimEnd('/')
    Write-Host "Dang tai $($prepared.Count) anh len Supabase Storage bucket '$bucket' (prefix nfr-s3/$ListingId/)..."
    foreach ($img in $prepared) {
        $uri = "$baseUrl/storage/v1/object/$bucket/$($img.ObjectKey)"
        $bytes = [System.IO.File]::ReadAllBytes($img.FilePath)
        $headers = @{
            'apikey'        = $serviceRoleKey.Trim()
            'Authorization' = "Bearer $($serviceRoleKey.Trim())"
            'x-upsert'      = 'true'
        }
        Invoke-RestMethod -Method Post -Uri $uri -Headers $headers -ContentType $img.MimeType -Body $bytes | Out-Null
        Write-Host "  [OK] Uploaded $($img.ObjectKey) ($($img.SizeBytes) bytes)"
    }
}

if ($ApplySql) {
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    Write-Host "Dang ap dung $sqlPath vao container '$DockerContainer', DB '$Database'..."
    $remotePath = '/tmp/seed-nfr-02-images.sql'
    & docker cp $sqlPath "${DockerContainer}:${remotePath}" | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "Khong the sao chep $sqlPath vao container $DockerContainer."
    }
    try {
        & docker exec -e PGCLIENTENCODING=UTF8 $DockerContainer psql -X -v ON_ERROR_STOP=1 -U $PgUser -d $Database -f $remotePath
        if ($LASTEXITCODE -ne 0) {
            throw "Ap dung SQL gan anh that bai (exit code $LASTEXITCODE)."
        }
    } finally {
        & docker exec $DockerContainer rm -f $remotePath | Out-Null
    }
    Write-Host "Da gan thanh cong $($prepared.Count) anh vao se214.anh_tin cho tin $ListingId."
}
