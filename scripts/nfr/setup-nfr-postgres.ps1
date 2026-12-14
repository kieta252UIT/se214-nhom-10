<#
.SYNOPSIS
    Dung container PostgreSQL 17 co lap (s3_nfr_load), chay Flyway migrate/validate
    tu ma nguon backend, seed 10.000 tin / 1.000 tai khoan va verify phan bo dataset.

.EXAMPLE
    .\scripts\nfr\setup-nfr-postgres.ps1
    .\scripts\nfr\setup-nfr-postgres.ps1 -Recreate
#>
[CmdletBinding()]
param(
    [string]$ContainerName = 'se214-nfr-postgres',
    [string]$Database = 's3_nfr_load',
    [string]$PgUser = 'se214_nfr',
    [string]$PgPassword = 'local-nfr-only-change-if-needed',
    [int]$HostPort = 55433,
    [switch]$Recreate,
    [switch]$SkipSeed
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ($Database -notmatch '^s3_nfr_') {
    throw "Ten CSDL phai bat dau bang 's3_nfr_' de bao ve DB chinh. Gia tri nhan duoc: $Database"
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$backendDir = Join-Path $repoRoot 'backend'
$seedSqlPath = Join-Path $PSScriptRoot 'seed-nfr-sprint-3.sql'
$verifySqlPath = Join-Path $PSScriptRoot 'verify-nfr-dataset.sql'

if ($Recreate) {
    $existing = & docker ps -a --filter "name=^/$ContainerName$" --format '{{.Names}}'
    if ($existing -eq $ContainerName) {
        Write-Host "Dang xoa container cu '$ContainerName'..."
        & docker rm -f $ContainerName | Out-Null
    }
}

$running = & docker ps --filter "name=^/$ContainerName$" --format '{{.Names}}'
if ($running -ne $ContainerName) {
    $stopped = & docker ps -a --filter "name=^/$ContainerName$" --format '{{.Names}}'
    if ($stopped -eq $ContainerName) {
        Write-Host "Dang khoi dong lai container '$ContainerName'..."
        & docker start $ContainerName | Out-Null
    } else {
        Write-Host "Dang tao container PostgreSQL 17 '$ContainerName' (port $HostPort, DB $Database)..."
        & docker run -d `
            --name $ContainerName `
            -p "${HostPort}:5432" `
            -e "POSTGRES_DB=$Database" `
            -e "POSTGRES_USER=$PgUser" `
            -e "POSTGRES_PASSWORD=$PgPassword" `
            postgres:17 | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Khong the khoi chay container postgres:17 (exit code $LASTEXITCODE)."
        }
    }
}

Write-Host 'Dang cho PostgreSQL 17 san sang...'
$ready = $false
for ($attempt = 1; $attempt -le 30; $attempt++) {
    & docker exec $ContainerName pg_isready -U $PgUser -d $Database | Out-Null
    if ($LASTEXITCODE -eq 0) {
        $ready = $true
        break
    }
    Start-Sleep -Seconds 1
}
if (-not $ready) {
    throw "PostgreSQL trong container '$ContainerName' khong san sang sau 30 giay."
}

Write-Host 'Dang chay Flyway migrate + validate tu backend (mvnw.cmd)...'
$prevUrl = $env:FLYWAY_DB_URL
$prevUser = $env:FLYWAY_DB_USERNAME
$prevPass = $env:FLYWAY_DB_PASSWORD
try {
    $env:FLYWAY_DB_URL = "jdbc:postgresql://127.0.0.1:${HostPort}/${Database}"
    $env:FLYWAY_DB_USERNAME = $PgUser
    $env:FLYWAY_DB_PASSWORD = $PgPassword

    Push-Location $backendDir
    try {
        & .\mvnw.cmd --batch-mode flyway:migrate flyway:validate
        if ($LASTEXITCODE -ne 0) {
            throw "Flyway migrate/validate that bai (exit code $LASTEXITCODE)."
        }
    } finally {
        Pop-Location
    }
} finally {
    $env:FLYWAY_DB_URL = $prevUrl
    $env:FLYWAY_DB_USERNAME = $prevUser
    $env:FLYWAY_DB_PASSWORD = $prevPass
}

if (-not $SkipSeed) {
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8

    function Invoke-ContainerSqlFile {
        param([string]$LocalSqlPath, [string]$RemoteName)
        $remotePath = "/tmp/$RemoteName"
        & docker cp $LocalSqlPath "${ContainerName}:${remotePath}" | Out-Null
        if ($LASTEXITCODE -ne 0) {
            throw "Khong the sao chep $LocalSqlPath vao container $ContainerName."
        }
        try {
            & docker exec -e PGCLIENTENCODING=UTF8 $ContainerName psql -X -v ON_ERROR_STOP=1 -U $PgUser -d $Database -f $remotePath
            if ($LASTEXITCODE -ne 0) {
                throw "Chay SQL '$RemoteName' that bai (exit code $LASTEXITCODE)."
            }
        } finally {
            & docker exec $ContainerName rm -f $remotePath | Out-Null
        }
    }

    Write-Host "Dang chay seed NFR ($seedSqlPath)..."
    Invoke-ContainerSqlFile -LocalSqlPath $seedSqlPath -RemoteName 'seed-nfr-sprint-3.sql'

    Write-Host "Dang chay kiem tra phan bo dataset ($verifySqlPath)..."
    Invoke-ContainerSqlFile -LocalSqlPath $verifySqlPath -RemoteName 'verify-nfr-dataset.sql'
}

Write-Host ''
Write-Host '=== HOAN TAT DUNG DB NFR CO LAP ==='
Write-Host "JDBC URL : jdbc:postgresql://127.0.0.1:${HostPort}/${Database}"
Write-Host "Username : $PgUser"
Write-Host "Container: $ContainerName"
