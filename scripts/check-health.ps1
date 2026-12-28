. "$PSScriptRoot/common.ps1"
$failed = $false
foreach ($service in @(@{Name='management';Port=8081},@{Name='gateway';Port=8080},@{Name='analytics';Port=8082})) {
    try {
        Wait-HttpHealth $service.Name "http://localhost:$($service.Port)/health" 5
        Write-Host "$($service.Name): UP"
    } catch { Write-Warning $_.Exception.Message; $failed = $true }
}
if ($failed) { exit 1 }
