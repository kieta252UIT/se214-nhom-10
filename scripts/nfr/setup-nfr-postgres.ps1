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
    chay `docker inspect` kiem tra du ca nhan NFR lan bien POSTGRES_DB thuc te trong
    container, tuyet doi khong xoa hoac ghi nham vao container cua du an khac.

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

$script:NfrLabelManagedKey = 'se214.managed'
$script:NfrLabelManagedVal = 'true'
$script:NfrLabelRoleKey = 'se214.role'
$script:NfrLabelRoleVal = 'nfr-postgres'
$script:NfrLabelDatabaseKey = 'se214.nfr.database'

function Invoke-DefaultDockerCommand {
    param([string[]]$DockerArgs)
    $prevEap = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $out = & docker @DockerArgs 2>&1
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevEap
    }
    return [pscustomobject]@{
        ExitCode = $code
        Output   = ((@($out) | ForEach-Object { $_.ToString() }) -join "`n")
    }
}

function Get-SafeProp {
    param($Object, [string]$Name)
    if ($null -eq $Object) { return $null }
    $p = $Object.PSObject.Properties[$Name]
    if ($null -eq $p) { return $null }
    return $p.Value
}

function Assert-ManagedNfrContainer {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [string]$ExpectedDatabase,
        [Parameter(Mandatory = $true)]
        [scriptblock]$DockerRunner
    )

    if ($ExpectedDatabase -notmatch '^s3_nfr_') {
        throw "Ten CSDL phai bat dau bang 's3_nfr_' de bao ve DB chinh. Gia tri nhan duoc: $ExpectedDatabase"
    }

    $inspectRes = & $DockerRunner @('inspect', $ContainerName)
    if ($inspectRes.ExitCode -ne 0 -or [string]::IsNullOrWhiteSpace($inspectRes.Output)) {
        throw "Khong the inspect container '$ContainerName' de xac minh nhan NFR (exit code $($inspectRes.ExitCode)). Dung de bao ve du lieu."
    }

    $parsed = $inspectRes.Output | ConvertFrom-Json
    $containerObj = @($parsed)[0]
    if ($null -eq $containerObj) {
        throw "Du lieu docker inspect cua '$ContainerName' rong. Dung de bao ve du lieu."
    }

    $config = Get-SafeProp -Object $containerObj -Name 'Config'
    $labels = Get-SafeProp -Object $config -Name 'Labels'
    $envVars = @(Get-SafeProp -Object $config -Name 'Env')

    $managedVal = Get-SafeProp -Object $labels -Name $script:NfrLabelManagedKey
    $roleVal = Get-SafeProp -Object $labels -Name $script:NfrLabelRoleKey
    $labelDbVal = Get-SafeProp -Object $labels -Name $script:NfrLabelDatabaseKey

    if ($managedVal -ne $script:NfrLabelManagedVal -or $roleVal -ne $script:NfrLabelRoleVal) {
        throw "TU CHOI thao tac len container '$ContainerName': thieu nhan quan ly NFR ($($script:NfrLabelManagedKey)=$($script:NfrLabelManagedVal), $($script:NfrLabelRoleKey)=$($script:NfrLabelRoleVal)). Day co the la container ngoai bo NFR."
    }

    if ([string]::IsNullOrWhiteSpace($labelDbVal) -or $labelDbVal -notmatch '^s3_nfr_' -or $labelDbVal -ne $ExpectedDatabase) {
        throw "TU CHOI thao tac len container '$ContainerName': nhan $($script:NfrLabelDatabaseKey)='$labelDbVal' khong khop DB du kien '$ExpectedDatabase'."
    }

    $actualPostgresDb = $null
    foreach ($entry in $envVars) {
        if ($entry -is [string] -and $entry.StartsWith('POSTGRES_DB=')) {
            $actualPostgresDb = $entry.Substring('POSTGRES_DB='.Length)
            break
        }
    }

    if ([string]::IsNullOrWhiteSpace($actualPostgresDb) -or $actualPostgresDb -notmatch '^s3_nfr_' -or $actualPostgresDb -ne $ExpectedDatabase) {
        throw "TU CHOI thao tac len container '$ContainerName': POSTGRES_DB thuc te='$actualPostgresDb' khong khop DB NFR du kien '$ExpectedDatabase'."
    }

    $stateObj = Get-SafeProp -Object $containerObj -Name 'State'
    $isRunning = [bool](Get-SafeProp -Object $stateObj -Name 'Running')

    return [pscustomobject]@{
        ContainerName = $ContainerName
        Database      = $actualPostgresDb
        IsRunning     = $isRunning
    }
}

function Ensure-NfrPostgresContainer {
    param(
        [Parameter(Mandatory = $true)]
        [string]$ContainerName,
        [Parameter(Mandatory = $true)]
        [string]$Database,
        [Parameter(Mandatory = $true)]
        [string]$PgUser,
        [Parameter(Mandatory = $true)]
        [string]$PgPassword,
        [Parameter(Mandatory = $true)]
        [int]$HostPort,
        [switch]$Recreate,
        [scriptblock]$DockerRunner = ${function:Invoke-DefaultDockerCommand}
    )

    if ($Database -notmatch '^s3_nfr_') {
        throw "Ten CSDL phai bat dau bang 's3_nfr_' de bao ve DB chinh. Gia tri nhan duoc: $Database"
    }

    $psAllRes = & $DockerRunner @('ps', '-a', '--filter', "name=^/$ContainerName$", '--format', '{{.Names}}')
    if ($psAllRes.ExitCode -ne 0) {
        throw "Khong the liet ke container Docker (exit code $($psAllRes.ExitCode)): $($psAllRes.Output)"
    }
    $existingNames = @($psAllRes.Output -split "`r?`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne '' })
    $exists = ($existingNames -contains $ContainerName)

    if ($exists) {
        # Bat buoc xac minh container dung nhan NFR + dung DB thuc te TRUOC khi xoa hoac dung lai
        $verified = Assert-ManagedNfrContainer `
            -ContainerName $ContainerName `
            -ExpectedDatabase $Database `
            -DockerRunner $DockerRunner

        if ($Recreate) {
            Write-Host "Dang xoa container NFR da xac minh '$ContainerName' (DB=$Database)..."
            $rmRes = & $DockerRunner @('rm', '-f', $ContainerName)
            if ($rmRes.ExitCode -ne 0) {
                throw "Khong the xoa container NFR '$ContainerName' (exit code $($rmRes.ExitCode)): $($rmRes.Output)"
            }
            $exists = $false
        } elseif (-not $verified.IsRunning) {
            Write-Host "Dang khoi dong lai container NFR da xac minh '$ContainerName'..."
            $startRes = & $DockerRunner @('start', $ContainerName)
            if ($startRes.ExitCode -ne 0) {
                throw "Khong the khoi dong container NFR '$ContainerName' (exit code $($startRes.ExitCode)): $($startRes.Output)"
            }
            return 'started'
        } else {
            return 'already_running'
        }
    }

    if (-not $exists) {
        Write-Host "Dang tao container PostgreSQL 17 '$ContainerName' (port $HostPort, DB $Database)..."
        $runRes = & $DockerRunner @(
            'run', '-d',
            '--name', $ContainerName,
            '--label', "$($script:NfrLabelManagedKey)=$($script:NfrLabelManagedVal)",
            '--label', "$($script:NfrLabelRoleKey)=$($script:NfrLabelRoleVal)",
            '--label', "$($script:NfrLabelDatabaseKey)=$Database",
            '-p', "${HostPort}:5432",
            '-e', "POSTGRES_DB=$Database",
            '-e', "POSTGRES_USER=$PgUser",
            '-e', "POSTGRES_PASSWORD=$PgPassword",
            'postgres:17'
        )
        if ($runRes.ExitCode -ne 0) {
            throw "Khong the khoi chay container postgres:17 (exit code $($runRes.ExitCode)): $($runRes.Output)"
        }
        return $(if ($Recreate) { 'recreated' } else { 'created' })
    }
}

# Cho phep dot-source file nay tu script kiem thu tu dong ma khong tu goi Docker/Flyway
if ($MyInvocation.InvocationName -ne '.') {
    if ($Database -notmatch '^s3_nfr_') {
        throw "Ten CSDL phai bat dau bang 's3_nfr_' de bao ve DB chinh. Gia tri nhan duoc: $Database"
    }

    $repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
    $backendDir = Join-Path $repoRoot 'backend'
    $seedSqlPath = Join-Path $PSScriptRoot 'seed-nfr-sprint-3.sql'
    $verifySqlPath = Join-Path $PSScriptRoot 'verify-nfr-dataset.sql'

    [void](Ensure-NfrPostgresContainer `
        -ContainerName $ContainerName `
        -Database $Database `
        -PgUser $PgUser `
        -PgPassword $PgPassword `
        -HostPort $HostPort `
        -Recreate:$Recreate)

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
}
