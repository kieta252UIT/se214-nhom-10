<#
Đăng ký địa chỉ webhook với payOS cho kênh thanh toán hiện tại.

Chuẩn bị:
  - Backend đang chạy với PAYMENT_GATEWAY_MODE=payos và ba khóa PAYOS_CLIENT_ID, PAYOS_API_KEY, PAYOS_CHECKSUM_KEY.
  - Backend truy cập được từ Internet (ví dụ qua đường hầm), vì payOS gửi một webhook mẫu để kiểm tra.
  - Hai biến môi trường PAYOS_CLIENT_ID và PAYOS_API_KEY đã đặt trong phiên PowerShell này.

Dùng:
  .\scripts\payos\dang-ky-webhook.ps1 -DiaChiCongKhai https://ten-mien-cong-khai
#>
param(
    [Parameter(Mandatory = $true)][string]$DiaChiCongKhai
)

$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($env:PAYOS_CLIENT_ID) -or [string]::IsNullOrWhiteSpace($env:PAYOS_API_KEY)) {
    throw 'Thiếu PAYOS_CLIENT_ID hoặc PAYOS_API_KEY trong biến môi trường.'
}
$goc = $DiaChiCongKhai.Trim().TrimEnd('/')
if ($goc -notmatch '^https://') { throw 'Địa chỉ công khai phải bắt đầu bằng https://' }
$webhookUrl = "$goc/api/payments/webhook/payos"
$baseUrl = if ([string]::IsNullOrWhiteSpace($env:PAYOS_BASE_URL)) { 'https://api-merchant.payos.vn' } else { $env:PAYOS_BASE_URL.TrimEnd('/') }

$body = @{ webhookUrl = $webhookUrl } | ConvertTo-Json -Compress
try {
    $res = Invoke-RestMethod -Method Post -Uri "$baseUrl/confirm-webhook" -ContentType 'application/json' -Body $body `
        -Headers @{ 'x-client-id' = $env:PAYOS_CLIENT_ID; 'x-api-key' = $env:PAYOS_API_KEY }
} catch {
    throw "payOS không xác nhận được webhook ${webhookUrl}: $($_.Exception.Message)"
}
if ($res.code -ne '00') { throw "payOS từ chối webhook ${webhookUrl}: code=$($res.code) desc=$($res.desc)" }
Write-Host "Đã đăng ký webhook: $webhookUrl" -ForegroundColor Green
