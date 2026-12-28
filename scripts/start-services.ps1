. "$PSScriptRoot/common.ps1"
Import-LocalEnvironment
Assert-Docker
Push-Location $script:ProjectRoot
try {
    foreach ($dependency in @('mysql','kafka','redis')) {
        $id = (& docker compose ps -q $dependency | Select-Object -First 1)
        if (-not $id -or (& docker inspect --format '{{.State.Health.Status}}' $id).Trim() -ne 'healthy') {
            throw "$dependency is not healthy. Run scripts/start-infrastructure.ps1 first."
        }
    }
    if (-not (Get-Command java -ErrorAction SilentlyContinue) -or -not (Get-Command javac -ErrorAction SilentlyContinue) -or -not (Get-Command mvn -ErrorAction SilentlyContinue)) { throw 'JDK 21 and Maven are required.' }
    $javav = (& java --version | Out-String)
    $javacv = (& javac -version | Out-String)
    $previousPreference = $ErrorActionPreference
    try { $ErrorActionPreference = 'Continue'; $mvnv = (& mvn -version 2>&1 | Out-String) }
    finally { $ErrorActionPreference = $previousPreference }
    if ($javav -notmatch '(?m)^(?:openjdk|java) 21([.\s]|$)' -or $javacv -notmatch 'javac 21([.\s]|$)' -or $mvnv -notmatch 'Java version: 21([.,\s]|$)') { throw 'java, javac and Maven must all use JDK 21.' }
    New-Item -ItemType Directory -Force -Path $script:RunDir | Out-Null
    $services = @(
        @{ Name='api-management-service'; Port=8081; Health='management' },
        @{ Name='smart-gateway-service'; Port=8080; Health='gateway' },
        @{ Name='analytics-service'; Port=8082; Health='analytics' }
    )
    foreach ($service in $services) {
        $record = Join-Path $script:RunDir "$($service.Name).json"
        $service.Running = $false
        if (Test-Path -LiteralPath $record) {
            $saved = Get-Content -Raw -LiteralPath $record | ConvertFrom-Json
            $existing = Get-Process -Id $saved.Id -ErrorAction SilentlyContinue
            if ($existing) {
                $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($saved.Id)" -ErrorAction Stop
                $started = [DateTime]::Parse($saved.Started).ToUniversalTime()
                if ($existing.ProcessName -ne 'java' -or -not $details.CommandLine -or -not $details.CommandLine.Contains($saved.Jar) -or [Math]::Abs(($existing.StartTime.ToUniversalTime() - $started).TotalSeconds) -gt 1) { throw "PID record for $($service.Name) does not match its process; inspect $record." }
                Wait-HttpHealth $service.Health "http://127.0.0.1:$($service.Port)/health"
                $service.Running = $true
                Write-Host "$($service.Name) is already running and healthy."
                continue
            }
            Remove-Item -LiteralPath $record
        }
        $portPattern = '^\s*TCP\s+\S+:' + $service.Port + '\s+\S+\s+LISTENING\s+\d+\s*$'
        if (@(& netstat -ano -p tcp | Where-Object { $_ -match $portPattern }).Count -gt 0) { throw "Port $($service.Port) is already in use; refusing to start $($service.Name)." }
    }
    foreach ($service in $services) {
        if ($service.Running) { continue }
        Write-Host "Building and testing $($service.Name)..."
        try { $ErrorActionPreference = 'Continue'; & mvn -B -ntp -f (Join-Path $script:ProjectRoot "$($service.Name)/pom.xml") package }
        finally { $ErrorActionPreference = $previousPreference }
        if ($LASTEXITCODE -ne 0) { throw "Build or tests failed for $($service.Name). No tests were skipped." }
    }
    foreach ($service in $services) {
        if ($service.Running) { continue }
        $jar = Join-Path $script:ProjectRoot "$($service.Name)/target/$($service.Name)-0.0.1-SNAPSHOT.jar"
        if (-not (Test-Path -LiteralPath $jar)) { throw "Built jar not found: $jar" }
        $out = Join-Path $script:RunDir "$($service.Name).out.log"
        $err = Join-Path $script:RunDir "$($service.Name).err.log"
        $process = Start-Process -FilePath (Get-Command java).Source -ArgumentList @('-jar', ('"' + $jar + '"')) -WorkingDirectory $script:ProjectRoot -RedirectStandardOutput $out -RedirectStandardError $err -PassThru -WindowStyle Hidden
        @{ Id=$process.Id; Started=$process.StartTime.ToUniversalTime().ToString('o'); Jar=$jar } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $script:RunDir "$($service.Name).json") -Encoding UTF8
        Write-Host "Started $($service.Name) (PID $($process.Id)); waiting for health..."
        Wait-HttpHealth $service.Health "http://localhost:$($service.Port)/health"
        if ($service.Health -eq 'management') {
            foreach ($account in @(@{User='platform-admin'; Password=$env:GATEKEEPER_PLATFORM_PASSWORD}, @{User=$env:GATEKEEPER_GATEWAY_USERNAME; Password=$env:GATEKEEPER_GATEWAY_PASSWORD})) {
                $deadline = (Get-Date).AddSeconds(30)
                $authenticated = $false
                do {
                    try {
                        $body = @{ username=$account.User; password=$account.Password } | ConvertTo-Json -Compress
                        $login = Invoke-RestMethod -Method Post -Uri 'http://localhost:8081/api/auth/login' -ContentType 'application/json' -Body $body -TimeoutSec 3
                        $authenticated = [bool]$login.token
                    } catch { Start-Sleep -Seconds 2 }
                } while (-not $authenticated -and (Get-Date) -lt $deadline)
                if (-not $authenticated) { throw "Login failed for $($account.User). Check .env and existing database credentials; existing customized passwords are never overwritten." }
            }
        }
        Write-Host "$($service.Name) is healthy."
    }
} finally { Pop-Location }
