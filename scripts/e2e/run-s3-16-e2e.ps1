param(
    [int]$Port = 55441,
    [string]$EvidenceDir = ""
)

$ErrorActionPreference = "Stop"
$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..\..")
$FrontendDir = Join-Path $RepoRoot "frontend"
$BackendDir = Join-Path $RepoRoot "backend"

if (-not (Test-Path (Join-Path $FrontendDir "dist\index.html"))) {
    Write-Host "[S3-16] Chưa thấy frontend/dist — đang chạy npm ci & npm run build..."
    Push-Location $FrontendDir
    try {
        npm ci --no-audit --no-fund
        if ($LASTEXITCODE -ne 0) { throw "npm ci thất bại" }
        npm run build
        if ($LASTEXITCODE -ne 0) { throw "npm run build thất bại" }
    } finally {
        Pop-Location
    }
}

# Kịch bản chạy trên hai trình duyệt; lệnh cài bỏ qua trình duyệt đã có sẵn.
python -m playwright install chromium firefox
if ($LASTEXITCODE -ne 0) { throw "Không cài được trình duyệt Playwright (chromium, firefox)" }

$ContainerId = docker run -d --rm `
    -e POSTGRES_DB=se214_test `
    -e POSTGRES_USER=se214_test `
    -e POSTGRES_PASSWORD=local-ci-only `
    -p "127.0.0.1:${Port}:5432" `
    postgres:17
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($ContainerId)) {
    throw "Không thể khởi động container PostgreSQL tạm trên cổng $Port"
}

try {
    $Ready = $false
    for ($i = 0; $i -lt 30; $i++) {
        docker exec $ContainerId pg_isready -U se214_test -d se214_test *> $null
        if ($LASTEXITCODE -eq 0) {
            $Ready = $true
            break
        }
        Start-Sleep -Seconds 1
    }
    if (-not $Ready) {
        throw "PostgreSQL tạm không sẵn sàng sau 30 giây"
    }

    $env:DB_TEST_URL = "jdbc:postgresql://localhost:${Port}/se214_test"
    $env:DB_TEST_USERNAME = "se214_test"
    $env:DB_TEST_PASSWORD = "local-ci-only"
    $env:ALLOW_TEST_SCHEMA_RESET = "true"
    $env:RUN_S316_E2E = "true"
    if (-not [string]::IsNullOrWhiteSpace($EvidenceDir)) {
        $env:S316_EVIDENCE_DIR = $EvidenceDir
    }

    Push-Location $BackendDir
    try {
        & .\mvnw.cmd -ntp "-Dtest=S316SecurityDesktopMobileE2E" test
        if ($LASTEXITCODE -ne 0) {
            throw "S316SecurityDesktopMobileE2E thất bại (exit code $LASTEXITCODE)"
        }
    } finally {
        Pop-Location
    }
} finally {
    docker rm -f $ContainerId *> $null
    Write-Host "[S3-16] Đã xóa container PostgreSQL tạm $ContainerId"
}
