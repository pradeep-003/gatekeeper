. "$PSScriptRoot/common.ps1"
Initialize-LocalEnvironment
Import-LocalEnvironment
Assert-Docker
Push-Location $script:ProjectRoot
try {
    & docker compose up -d
    if ($LASTEXITCODE -ne 0) { throw 'Docker Compose could not start infrastructure. Existing data was not deleted.' }
    foreach ($service in @('mysql','kafka','redis')) {
        $id = (& docker compose ps -q $service | Select-Object -First 1)
        if (-not $id) { throw "No container found for $service." }
        $deadline = (Get-Date).AddMinutes(4)
        do {
            $state = (& docker inspect --format '{{.State.Health.Status}}' $id).Trim()
            if ($state -eq 'healthy') { break }
            if ($state -eq 'unhealthy') { throw "$service is unhealthy. Check docker compose logs $service." }
            Start-Sleep -Seconds 3
        } while ((Get-Date) -lt $deadline)
        if ($state -ne 'healthy') { throw "$service did not become healthy in time. Check docker compose logs $service." }
        Write-Host "$service is healthy."
    }
} finally { Pop-Location }
