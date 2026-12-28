param([switch]$WhatIf)
. "$PSScriptRoot/scripts/common.ps1"
if ($WhatIf) {
    Write-Host 'Would stop tracked GateFlow processes, then stop this project''s Docker Compose containers with a 90-second timeout. Named volumes would be retained.'
    return
}
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    $dockerBin = Join-Path $env:LOCALAPPDATA 'Programs/DockerDesktop/resources/bin'
    if (Test-Path -LiteralPath (Join-Path $dockerBin 'docker.exe')) { $env:PATH = "$dockerBin;$env:PATH" }
}
& "$PSScriptRoot/scripts/stop-services.ps1"
$remaining = @(@('frontend','smart-gateway-service','analytics-service','api-management-service','demo-upstream') |
    Where-Object { Test-Path -LiteralPath (Join-Path $script:RunDir "$_.json") })
if ($remaining.Count -gt 0) { throw 'One or more project processes could not be verified or stopped. Infrastructure was left running; inspect .gatekeeper-run PID records.' }
Assert-Docker
Push-Location $script:ProjectRoot
try {
    & docker compose stop --timeout 90
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose could not stop the infrastructure. Existing volumes were not removed.' }
} finally { Pop-Location }
Write-Host 'GateFlow project processes and infrastructure are stopped. Existing named volumes are preserved.'
