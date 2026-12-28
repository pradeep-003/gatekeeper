param([switch]$NoDemo)
. "$PSScriptRoot/scripts/common.ps1"
try {
    $memory = Get-CimInstance Win32_OperatingSystem -ErrorAction Stop
    $availableMiB = [math]::Floor($memory.FreePhysicalMemory / 1024)
} catch {
    throw 'Cannot check available Windows memory. Check that the Windows Management Instrumentation service is available, then retry.'
}
if ($availableMiB -lt 1536) {
    throw "Only $availableMiB MiB of physical memory is available. Close other applications until at least 1536 MiB is available, then retry. No services were started."
}
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    $dockerBin = Join-Path $env:LOCALAPPDATA 'Programs/DockerDesktop/resources/bin'
    if (Test-Path -LiteralPath (Join-Path $dockerBin 'docker.exe')) { $env:PATH = "$dockerBin;$env:PATH" }
}
if (-not (Get-Command node -ErrorAction SilentlyContinue) -or -not (Get-Command npm.cmd -ErrorAction SilentlyContinue)) { throw 'Node.js 22 and npm are required.' }
Initialize-LocalEnvironment
Import-LocalEnvironment
Assert-Docker
& "$PSScriptRoot/scripts/start-infrastructure.ps1"
if (-not (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'frontend/node_modules/vite/bin/vite.js'))) {
    Push-Location (Join-Path $PSScriptRoot 'frontend')
    try { & npm.cmd ci --no-audit --no-fund; if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' } } finally { Pop-Location }
}
& "$PSScriptRoot/scripts/start-services.ps1"
if (-not $NoDemo) {
    & "$PSScriptRoot/scripts/start-demo.ps1"
    & "$PSScriptRoot/scripts/initialize-demo.ps1"
}
$frontendRecord = Join-Path $script:RunDir 'frontend.json'
if (Test-Path -LiteralPath $frontendRecord) {
    $saved = Get-Content -Raw -LiteralPath $frontendRecord | ConvertFrom-Json
    $existing = Get-Process -Id $saved.Id -ErrorAction SilentlyContinue
    if ($existing) {
        $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($saved.Id)" -ErrorAction Stop
        if ($existing.ProcessName -ne 'node' -or -not $details.CommandLine -or -not $details.CommandLine.Contains($saved.Jar) -or [Math]::Abs(($existing.StartTime.ToUniversalTime() - [DateTime]::Parse($saved.Started).ToUniversalTime()).TotalSeconds) -gt 1) { throw 'Frontend PID record does not match its process.' }
        $response = Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:5173/' -TimeoutSec 5
        if ($response.StatusCode -ne 200) { throw 'Existing frontend is not healthy.' }
        Write-Host 'GateFlow frontend is already running: http://127.0.0.1:5173/'
        return
    }
    Remove-Item -LiteralPath $frontendRecord
}
$portPattern = '^\s*TCP\s+\S+:5173\s+\S+\s+LISTENING\s+\d+\s*$'
if (@(& netstat -ano -p tcp | Where-Object { $_ -match $portPattern }).Count -gt 0) { throw 'Frontend port 5173 is already in use; existing processes were not stopped.' }
New-Item -ItemType Directory -Force -Path $script:RunDir | Out-Null
$vite = Join-Path $PSScriptRoot 'frontend/node_modules/vite/bin/vite.js'
$process = Start-Process -FilePath (Get-Command node).Source -ArgumentList @(('"' + $vite + '"'),'--host','127.0.0.1','--port','5173','--strictPort') -WorkingDirectory (Join-Path $PSScriptRoot 'frontend') -RedirectStandardOutput (Join-Path $script:RunDir 'frontend.out.log') -RedirectStandardError (Join-Path $script:RunDir 'frontend.err.log') -PassThru -WindowStyle Hidden
@{ Id=$process.Id; Started=$process.StartTime.ToUniversalTime().ToString('o'); Jar=$vite } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $script:RunDir 'frontend.json') -Encoding UTF8
$deadline = (Get-Date).AddSeconds(60); $ready = $false
do { try { $r=Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:5173/' -TimeoutSec 3; $ready = $r.StatusCode -eq 200 } catch { Start-Sleep -Seconds 1 } } while (-not $ready -and (Get-Date) -lt $deadline)
if (-not $ready) { throw 'Frontend failed to start; inspect .gatekeeper-run/frontend.*.log.' }
Write-Host 'GateFlow frontend: http://127.0.0.1:5173/'
if (-not $NoDemo) { Write-Host 'Demo credentials: username in .gatekeeper-demo.json, password in ignored .env (GATEKEEPER_DEMO_TENANT_PASSWORD).' }
