. "$PSScriptRoot/common.ps1"
$problems = @()
foreach ($tool in @('java','javac','mvn')) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) { $problems += "$tool is missing from PATH" }
}
if (-not $problems) {
    $javaVersion = (& java --version | Out-String)
    $javacVersion = (& javac -version 2>&1 | Out-String)
    $previousPreference = $ErrorActionPreference
    try { $ErrorActionPreference = 'Continue'; $mavenVersion = (& mvn -version 2>&1 | Out-String) }
    finally { $ErrorActionPreference = $previousPreference }
    if ($javaVersion -notmatch '(?m)^(?:openjdk|java) 21([.\s]|$)') { $problems += 'java must use JDK 21' }
    if ($javacVersion -notmatch 'javac 21([.\s]|$)') { $problems += 'javac must use JDK 21' }
    if ($mavenVersion -notmatch 'Java version: 21([.,\s]|$)') { $problems += 'Maven must run with JDK 21; check JAVA_HOME' }
    Write-Host "java: $($javaVersion.Split("`n")[0].Trim())"
    Write-Host "javac: $($javacVersion.Trim())"
    $mavenLine = @($mavenVersion -split "`n" | Where-Object { $_ -match '^Apache Maven ' } | Select-Object -First 1)
    if ($mavenLine.Count -gt 0) { Write-Host "Maven: $($mavenLine[0].Trim())" }
    else { $problems += 'Maven version could not be determined' }
}
try { Assert-Docker; Write-Host 'Docker Desktop daemon and Compose are reachable.' } catch { $problems += $_.Exception.Message }
$ports = @(8080, 8081, 8082, 13306, 6379, 9092)
if (Test-Path -LiteralPath (Join-Path $script:ProjectRoot '.env')) {
    Import-LocalEnvironment
    $ports = @(8080,8081,8082,[int]$env:GATEKEEPER_DB_PORT,[int]$env:GATEKEEPER_REDIS_PORT,[int]$env:GATEKEEPER_KAFKA_PORT)
}
$connections = @(& netstat -ano -p tcp | Where-Object { $_ -match '^\s*TCP\s+\S+:(\d+)\s+\S+\s+LISTENING\s+(\d+)\s*$' } | ForEach-Object {
    if ($_ -match '^\s*TCP\s+\S+:(\d+)\s+\S+\s+LISTENING\s+(\d+)\s*$') { [pscustomobject]@{ Port=[int]$Matches[1]; PidValue=[int]$Matches[2] } }
})
foreach ($port in $ports) {
    $listeners = @($connections | Where-Object Port -eq $port)
    if ($listeners.Count -gt 0) { Write-Warning "Port $port is already listening (PID $($listeners[0].PidValue)); verify it belongs to this project before starting." }
    else { Write-Host "Port $port is available." }
}
if ($problems.Count) { $problems | ForEach-Object { Write-Host "BLOCKER: $_" }; exit 1 }
Write-Host 'Prerequisite checks passed.'
