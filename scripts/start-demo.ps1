. "$PSScriptRoot/common.ps1"
Import-LocalEnvironment
if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'JDK 21 is required.' }
$version = (& java --version | Out-String)
if ($version -notmatch '(?m)^(?:openjdk|java) 21([.\s]|$)') { throw 'Demo requires Java 21.' }
$port = if ($env:GATEKEEPER_DEMO_PORT) { [int]$env:GATEKEEPER_DEMO_PORT } else { 8090 }
$record = Join-Path $script:RunDir 'demo-upstream.json'
if (Test-Path -LiteralPath $record) {
    $saved = Get-Content -Raw -LiteralPath $record | ConvertFrom-Json
    $existing = Get-Process -Id $saved.Id -ErrorAction SilentlyContinue
    if ($existing) {
        $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($saved.Id)" -ErrorAction Stop
        if ($existing.ProcessName -ne 'java' -or -not $details.CommandLine -or -not $details.CommandLine.Contains($saved.Jar) -or [Math]::Abs(($existing.StartTime.ToUniversalTime() - [DateTime]::Parse($saved.Started).ToUniversalTime()).TotalSeconds) -gt 1) { throw 'Demo PID record does not match its process.' }
        Wait-HttpHealth 'demo' "http://127.0.0.1:$port/health" 60
        Write-Host 'Demo upstream is already running and healthy.'
        return
    }
    Remove-Item -LiteralPath $record
}
$pattern = '^\s*TCP\s+\S+:' + $port + '\s+\S+\s+LISTENING\s+\d+\s*$'
if (@(& netstat -ano -p tcp | Where-Object { $_ -match $pattern }).Count) { throw "Demo port $port is already in use." }
New-Item -ItemType Directory -Force -Path $script:RunDir | Out-Null
$source = Join-Path $script:ProjectRoot 'demo-upstream/DemoUpstream.java'
$process = Start-Process -FilePath (Get-Command java).Source -ArgumentList @('--source','21',('"' + $source + '"')) -WorkingDirectory $script:ProjectRoot -RedirectStandardOutput (Join-Path $script:RunDir 'demo-upstream.out.log') -RedirectStandardError (Join-Path $script:RunDir 'demo-upstream.err.log') -PassThru -WindowStyle Hidden
@{ Id=$process.Id; Started=$process.StartTime.ToUniversalTime().ToString('o'); Jar=$source } | ConvertTo-Json | Set-Content -LiteralPath $record -Encoding UTF8
Wait-HttpHealth 'demo' "http://127.0.0.1:$port/health" 60
Write-Host "Demo upstream is healthy on port $port (PID $($process.Id))."
