<#
.SYNOPSIS
    Nap du lieu demo: 5 tai khoan dang nhap duoc, 25 tin co anh, vi co so du, bao cao vi pham cho xu ly.

.DESCRIPTION
    Chay sau khi da migrate va cap quyen (README buoc 3) va Supabase da san sang (buoc 4).
    Script tao tai khoan qua Supabase Auth, tai anh len Storage roi nap scripts/demo/du-lieu-demo.sql.
    Chi dung cho database demo tren may. Khong in khoa Supabase ra man hinh.

    Tai khoan: demo.user, demo.user2, demo.user3, demo.mod, demo.admin @test.com, mat khau mac dinh 123456.
    Mat khau nay cong khai trong repo. Khi nguoi khac truy cap duoc vao may chu thi dat mat khau rieng bang -MatKhau.

    Khoa Supabase lay theo thu tu: bien moi truong SUPABASE_URL va SUPABASE_SERVICE_ROLE_KEY,
    neu thieu thi hoi Supabase local qua "npx supabase status".

.EXAMPLE
    .\scripts\demo\nap-du-lieu-demo.ps1

.EXAMPLE
    .\scripts\demo\nap-du-lieu-demo.ps1 -MatKhau (Read-Host 'Mat khau' -AsSecureString)
#>
[CmdletBinding()]
param(
    [string]$DockerContainer = 'se214-pg',
    [string]$Database = 'se214_demo',
    [string]$PgUser = 'postgres',
    [string]$TenMienEmail = 'test.com',
    [securestring]$MatKhau,
    [string]$BucketAnhTin = 'anh-tin',
    [string]$BucketBangChung = 'anh-bang-chung'
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$thuMucAnh = Join-Path $PSScriptRoot 'anh'
$tepSql = Join-Path $PSScriptRoot 'du-lieu-demo.sql'
# Ma trong du-lieu-demo.sql -> phan ten email demo.<ten>@<ten mien>
$taiKhoan = [ordered]@{ chutin = 'user'; chutin2 = 'user2'; nguoixem = 'user3'; kdv = 'mod'; qtv = 'admin' }
$matKhauMacDinh = '123456'

function Get-EmailDemo([string]$Ma) {
    return "demo.$($taiKhoan[$Ma])@$TenMienEmail".ToLowerInvariant()
}

function ConvertTo-PlainText([securestring]$Value) {
    return [Net.NetworkCredential]::new('', $Value).Password
}

function Invoke-Psql([string[]]$Arguments) {
    $ket = & docker exec -e PGCLIENTENCODING=UTF8 $DockerContainer psql -X -v ON_ERROR_STOP=1 -U $PgUser -d $Database @Arguments
    if ($LASTEXITCODE -ne 0) { throw "psql that bai (ma $LASTEXITCODE)." }
    return $ket
}

function Get-HttpStatus($ErrorRecord) {
    $resp = $ErrorRecord.Exception.Response
    if ($null -eq $resp) { return 0 }
    return [int]$resp.StatusCode
}

# --- 1. Database ---
$daNap = Invoke-Psql @('-Atc', "SELECT count(*) FROM se214.tai_khoan WHERE id::text LIKE 'd1400000-%'")
if ([int]($daNap | Select-Object -Last 1) -gt 0) {
    Write-Host 'Du lieu demo da co trong database nay, khong nap lai.' -ForegroundColor Yellow
    return
}

# --- 2. Khoa Supabase ---
$url = $env:SUPABASE_URL
$khoa = $env:SUPABASE_SERVICE_ROLE_KEY
if ([string]::IsNullOrWhiteSpace($url) -or [string]::IsNullOrWhiteSpace($khoa)) {
    Write-Host 'Chua co SUPABASE_URL / SUPABASE_SERVICE_ROLE_KEY, thu lay tu Supabase local...'
    Push-Location $repoRoot
    # PowerShell 5.1 coi stderr cua lenh ngoai la loi khi ErrorActionPreference = Stop.
    $ErrorActionPreference = 'Continue'
    try {
        $trangThai = & npx.cmd --yes supabase status -o env 2>$null
    } finally {
        $ErrorActionPreference = 'Stop'
        Pop-Location
    }
    foreach ($dong in $trangThai) {
        if ($dong -match '^API_URL="?(.*?)"?$') { $url = $Matches[1] }
        if ($dong -match '^SERVICE_ROLE_KEY="?(.*?)"?$') { $khoa = $Matches[1] }
    }
}
if ([string]::IsNullOrWhiteSpace($url) -or [string]::IsNullOrWhiteSpace($khoa)) {
    throw 'Khong co khoa Supabase. Dat SUPABASE_URL va SUPABASE_SERVICE_ROLE_KEY nhu README buoc 5 roi chay lai.'
}
$url = $url.TrimEnd('/')
$tieuDe = @{ apikey = $khoa; Authorization = "Bearer $khoa" }

# --- 3. Mat khau demo ---
# Supabase Auth yeu cau it nhat 6 ky tu. Quy tac 8 ky tu cua ung dung chi ap dung khi dang ky va doi mat khau.
$dungMacDinh = $null -eq $MatKhau
$matKhauRo = if ($dungMacDinh) { $matKhauMacDinh } else { ConvertTo-PlainText $MatKhau }
if ($matKhauRo.Length -lt 6) { throw 'Mat khau demo phai co it nhat 6 ky tu.' }

# --- 4. Bucket ---
$bucketCo = @(Invoke-RestMethod -Uri "$url/storage/v1/bucket" -Headers $tieuDe | ForEach-Object { $_.id })
foreach ($b in @($BucketAnhTin, $BucketBangChung)) {
    if ($bucketCo -notcontains $b) {
        $than = @{ id = $b; name = $b; public = $false } | ConvertTo-Json
        Invoke-RestMethod -Method Post -Uri "$url/storage/v1/bucket" -Headers $tieuDe -ContentType 'application/json' -Body $than | Out-Null
        Write-Host "Da tao bucket private $b."
    }
}

# --- 5. Tai khoan Auth ---
$authId = @{}
$danhSachCu = $null
foreach ($ma in $taiKhoan.Keys) {
    $email = Get-EmailDemo $ma
    $than = @{ email = $email; password = $matKhauRo; email_confirm = $true } | ConvertTo-Json
    try {
        $nguoi = Invoke-RestMethod -Method Post -Uri "$url/auth/v1/admin/users" -Headers $tieuDe -ContentType 'application/json' -Body $than
        $authId[$ma] = $nguoi.id
    } catch {
        $ma_http = Get-HttpStatus $_
        if ($ma_http -ne 422 -and $ma_http -ne 400 -and $ma_http -ne 409) { throw "Tao tai khoan Auth $email that bai (HTTP $ma_http)." }
        if ($null -eq $danhSachCu) {
            $danhSachCu = (Invoke-RestMethod -Uri "$url/auth/v1/admin/users?page=1&per_page=1000" -Headers $tieuDe).users
        }
        $cu = @($danhSachCu | Where-Object { $_.email -eq $email })
        if ($cu.Count -ne 1) { throw "Tao tai khoan Auth $email that bai (HTTP $ma_http) va khong tim thay tai khoan cu." }
        $capNhat = @{ password = $matKhauRo; email_confirm = $true } | ConvertTo-Json
        Invoke-RestMethod -Method Put -Uri "$url/auth/v1/admin/users/$($cu[0].id)" -Headers $tieuDe -ContentType 'application/json' -Body $capNhat | Out-Null
        $authId[$ma] = $cu[0].id
    }
}
$matKhauRo = $null
Write-Host "Da san sang $($authId.Count) tai khoan Auth."

# --- 6. Anh ---
function Send-Anh([string]$Bucket, [string]$Khoa, [string]$DuongDan) {
    $dau = $tieuDe.Clone()
    $dau['x-upsert'] = 'true'
    Invoke-RestMethod -Method Post -Uri "$url/storage/v1/object/$Bucket/$Khoa" -Headers $dau -ContentType 'image/jpeg' -InFile $DuongDan | Out-Null
}
$tepAnh = @(Get-ChildItem -LiteralPath $thuMucAnh -Filter 'demo-*.jpg')
if ($tepAnh.Count -eq 0) { throw "Khong thay anh demo trong $thuMucAnh." }
foreach ($tep in $tepAnh) { Send-Anh $BucketAnhTin $tep.Name $tep.FullName }
Send-Anh $BucketBangChung 'demo-bang-chung-01.jpg' (Join-Path $thuMucAnh 'demo-phong-khach-03.jpg')
Write-Host "Da tai $($tepAnh.Count) anh tin va 1 anh bang chung."

# --- 7. SQL ---
$tepTrongContainer = '/tmp/du-lieu-demo.sql'
& docker cp $tepSql "${DockerContainer}:${tepTrongContainer}" | Out-Null
if ($LASTEXITCODE -ne 0) { throw "Khong chep duoc SQL vao container $DockerContainer." }
$bien = @()
foreach ($ma in $taiKhoan.Keys) {
    $bien += @('-v', "auth_$ma=$($authId[$ma])", '-v', "email_$ma=$(Get-EmailDemo $ma)")
}
try {
    Invoke-Psql ($bien + @('-q', '-f', $tepTrongContainer)) | ForEach-Object { Write-Host $_ }
} finally {
    & docker exec $DockerContainer rm -f $tepTrongContainer | Out-Null
}

Write-Host ''
$ghiMatKhau = if ($dungMacDinh) { "mat khau $matKhauMacDinh" } else { 'mat khau vua nhap' }
Write-Host "Nap xong. Dang nhap bang ${ghiMatKhau}:" -ForegroundColor Green
Write-Host "  Chu tin (vi 500.000 d)  $(Get-EmailDemo 'chutin')    /dang-nhap"
Write-Host "  Chu tin thu hai         $(Get-EmailDemo 'chutin2')   /dang-nhap"
Write-Host "  Nguoi xem               $(Get-EmailDemo 'nguoixem')   /dang-nhap"
Write-Host "  Kiem duyet vien         $(Get-EmailDemo 'kdv')     /staff/login"
Write-Host "  Quan tri vien           $(Get-EmailDemo 'qtv')   /staff/login"
