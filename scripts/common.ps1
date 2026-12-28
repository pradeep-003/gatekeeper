Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$script:ProjectRoot = Split-Path -Parent $PSScriptRoot
$script:RunDir = Join-Path $script:ProjectRoot '.gatekeeper-run'

function New-LocalSecret {
    $bytes = New-Object byte[] 24
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes)).Replace('-', '').ToLowerInvariant()
}

function Initialize-LocalEnvironment {
    $file = Join-Path $script:ProjectRoot '.env'
    if (Test-Path -LiteralPath $file) { return }
    $values = @(
        'GATEKEEPER_DB_HOST=localhost'
        'GATEKEEPER_DB_PORT=13306'
        'GATEKEEPER_DB_NAME=gatekeeper_management'
        'GATEKEEPER_DB_USERNAME=gatekeeper'
        "GATEKEEPER_DB_PASSWORD=$(New-LocalSecret)"
        "GATEKEEPER_DB_ROOT_PASSWORD=$(New-LocalSecret)"
        "GATEKEEPER_JWT_SECRET=$(New-LocalSecret)$(New-LocalSecret)"
        "GATEKEEPER_PLATFORM_PASSWORD=$(New-LocalSecret)"
        'GATEKEEPER_GATEWAY_USERNAME=gateway-service'
        "GATEKEEPER_GATEWAY_PASSWORD=$(New-LocalSecret)"
        'GATEKEEPER_LOCAL_BOOTSTRAP=true'
        'GATEKEEPER_BIND_ADDRESS=127.0.0.1'
        'GATEKEEPER_MANAGEMENT_URL=http://localhost:8081'
        'GATEKEEPER_UPSTREAM_ALLOWLIST=127.0.0.1:8090'
        'GATEKEEPER_ANALYTICS_TOPIC=gateway-request-events'
        'GATEKEEPER_ANALYTICS_GROUP=analytics-gateway-requests'
        'GATEKEEPER_DEMO_PORT=8090'
        'GATEKEEPER_CONFIGURATION_TOPIC=gateway-configuration-events'
        'GATEKEEPER_CONFIGURATION_GROUP=smart-gateway-configuration'
        'GATEKEEPER_KAFKA_PORT=9092'
        'GATEKEEPER_KAFKA_SERVERS=localhost:9092'
        'GATEKEEPER_REDIS_HOST=localhost'
        'GATEKEEPER_REDIS_PORT=6379'
        'GATEKEEPER_MONGODB_URI=mongodb://localhost:27017/gatekeeper_analytics'
    )
    try {
        $stream = [System.IO.File]::Open($file, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write, [System.IO.FileShare]::None)
        $writer = New-Object System.IO.StreamWriter($stream, (New-Object System.Text.UTF8Encoding($false)))
        try { foreach ($line in $values) { $writer.WriteLine($line) } } finally { $writer.Dispose() }
        Write-Host 'Created ignored .env with unique local development credentials.'
    } catch [System.IO.IOException] {
        if (-not (Test-Path -LiteralPath $file)) { throw }
    }
}

function Import-LocalEnvironment {
    $file = Join-Path $script:ProjectRoot '.env'
    if (-not (Test-Path -LiteralPath $file)) { throw 'Missing .env; run scripts/start-infrastructure.ps1 first.' }
    foreach ($line in [System.IO.File]::ReadAllLines($file)) {
        $trimmed = $line.Trim()
        if (-not $trimmed -or $trimmed.StartsWith('#')) { continue }
        if ($trimmed -notmatch '^(GATEKEEPER_[A-Z0-9_]+)=([^\s#"'']+)$') {
            throw 'Invalid .env line. Use unquoted GATEKEEPER_NAME=value entries without spaces or inline comments.'
        }
        [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
    foreach ($key in @('GATEKEEPER_DB_PASSWORD','GATEKEEPER_DB_ROOT_PASSWORD','GATEKEEPER_JWT_SECRET','GATEKEEPER_PLATFORM_PASSWORD','GATEKEEPER_GATEWAY_PASSWORD')) {
        $value = [Environment]::GetEnvironmentVariable($key, 'Process')
        if (-not $value -or $value.StartsWith('replace-') -or $value.Length -lt 16) { throw "$key must be set to a unique value of at least 16 characters in .env." }
    }
    if ($env:GATEKEEPER_JWT_SECRET.Length -lt 32) { throw 'GATEKEEPER_JWT_SECRET must contain at least 32 characters.' }
}

function Assert-Docker {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker CLI not found. Install and start Docker Desktop with Linux containers.' }
    $previousPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & docker compose version *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Docker Compose is unavailable.' }
        & docker info --format '{{.ServerVersion}}' *> $null
        if ($LASTEXITCODE -ne 0) { throw 'Docker daemon unavailable. Start Docker Desktop and wait until it is ready.' }
    } finally { $ErrorActionPreference = $previousPreference }
}

function Wait-HttpHealth([string]$Name, [string]$Url, [int]$Seconds = 420) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    while ((Get-Date) -lt $deadline) {
        try {
            $response = Invoke-RestMethod -Uri $Url -TimeoutSec 3
            if ($Name -eq 'management') {
                if ($response.serviceStatus -eq 'UP' -and $response.dbStatus -eq 'UP') { return }
            } elseif ($response.appStatus -eq 'UP') { return }
        } catch { }
        Start-Sleep -Seconds 2
    }
    throw "$Name did not become healthy at $Url within $Seconds seconds; inspect .gatekeeper-run logs."
}
