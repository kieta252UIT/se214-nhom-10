# Execute in a child PowerShell process. All credentials belong to this disposable DB.
param([ValidateSet('stop','kill')][string]$Mode = 'stop')
$env:NFR04_MODE = $Mode
$ErrorActionPreference = 'Stop'
$backend = Resolve-Path (Join-Path $PSScriptRoot '../../backend')
$env:DB_TEST_USERNAME = 'se214_test'
$env:DB_TEST_PASSWORD = [guid]::NewGuid().ToString('N')
$env:ALLOW_TEST_SCHEMA_RESET = 'true'
$env:POSTGRES_PASSWORD = $env:DB_TEST_PASSWORD
# Request a fixed port so Docker keeps the same JDBC endpoint after restart.
$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, 0)
$listener.Start()
$port = $listener.LocalEndpoint.Port
$listener.Stop()
$env:NFR04_CONTAINER = docker run -d --label se214.nfr04=disposable --publish "127.0.0.1:${port}:5432" -e POSTGRES_PASSWORD -e POSTGRES_USER=se214_test -e POSTGRES_DB=s3_nfr_04_test postgres:17-alpine
if ($LASTEXITCODE -ne 0 -or $env:NFR04_CONTAINER -notmatch '^[0-9a-f]{64}$') { throw 'Cannot start isolated PostgreSQL' }
Push-Location $backend
try {
    $endpoint = docker port $env:NFR04_CONTAINER 5432/tcp
    if ($endpoint -notmatch '^127\.0\.0\.1:\d+$') { throw 'Unexpected port binding' }
    $env:DB_TEST_URL = 'jdbc:postgresql://' + $endpoint + '/s3_nfr_04_test'
    for ($attempt=0; $attempt -lt 60; $attempt++) {
        docker exec $env:NFR04_CONTAINER pg_isready -h 127.0.0.1 -U se214_test -d s3_nfr_04_test *> $null
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep -Seconds 1
    }
    if ($attempt -eq 60) { throw 'DB startup timeout' }
    docker exec $env:NFR04_CONTAINER psql -U se214_test -d s3_nfr_04_test -Atc 'SHOW server_version'
    & ./mvnw.cmd -ntp '-Dtest=Nfr04IT' test
    if ($LASTEXITCODE -ne 0) { throw 'NFR-04 failed' }
} finally {
    Pop-Location
    docker rm -f -v $env:NFR04_CONTAINER | Out-Null
    $store = Join-Path $backend "target/nfr04-$($env:NFR04_CONTAINER).json"
    if (Test-Path -LiteralPath $store -PathType Leaf) {
        Remove-Item -LiteralPath $store -ErrorAction Stop
    }
}
