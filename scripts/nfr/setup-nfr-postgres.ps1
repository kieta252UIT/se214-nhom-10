<#
.SYNOPSIS
    Dung container PostgreSQL 17 co lap (s3_nfr_load), chay Flyway migrate/validate
    tu ma nguon backend, seed 10.000 tin / 1.000 tai khoan va verify phan bo dataset.

.DESCRIPTION
    Moi container NFR tao ra duoc gan nhan rieng:
      - se214.managed=true
      - se214.role=nfr-postgres
      - se214.nfr.database=<s3_nfr_*>
    Truoc khi xoa (-Recreate) hoac dung lai container da ton tai, script bat buoc
    chay `docker inspect` kiem tra du nhan NFR, bien POSTGRES_DB thuc te va anh xa
    cong 5432/tcp khop 127.0.0.1:<HostPort> truoc khi chay Flyway.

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

Import-Module (Join-Path $PSScriptRoot 'NfrHelpers.psm1') -Force -DisableNameChecking

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$backendDir = Join-Path $repoRoot 'backend'
$seedSqlPath = Join-Path $PSScriptRoot 'seed-nfr-sprint-3.sql'
$verifySqlPath = Join-Path $PSScriptRoot 'verify-nfr-dataset.sql'

$result = Invoke-NfrPostgresSetup `
    -ContainerName $ContainerName `
    -Database $Database `
    -PgUser $PgUser `
    -PgPassword $PgPassword `
    -HostPort $HostPort `
    -Recreate:$Recreate `
    -SkipSeed:$SkipSeed `
    -BackendDir $backendDir `
    -SeedSqlPath $seedSqlPath `
    -VerifySqlPath $verifySqlPath

Write-Host ''
Write-Host '=== HOAN TAT DUNG DB NFR CO LAP ==='
Write-Host "JDBC URL : $($result.JdbcUrl)"
Write-Host "Username : $PgUser"
Write-Host "Container: $($result.ContainerName)"
