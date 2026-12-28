param([ValidateRange(1,25)][int]$Count = 8)
. "$PSScriptRoot/common.ps1"
Import-LocalEnvironment
$demoFile = Join-Path $script:ProjectRoot '.gatekeeper-demo.json'
if (-not (Test-Path -LiteralPath $demoFile)) { throw 'Run scripts/initialize-demo.ps1 first.' }
$demo = Get-Content -Raw -LiteralPath $demoFile | ConvertFrom-Json
$login = Invoke-RestMethod -Method Post -Uri 'http://127.0.0.1:8081/api/auth/login' -ContentType 'application/json' -Body (@{username=$demo.username;password=$env:GATEKEEPER_DEMO_TENANT_PASSWORD} | ConvertTo-Json -Compress)
$headers = @{ Authorization="Bearer $($login.token)" }
for ($i = 1; $i -le $Count; $i++) {
    try { $r = Invoke-WebRequest -UseBasicParsing -Uri "http://127.0.0.1:8080/$($demo.slug)/demo/items" -Headers $headers -TimeoutSec 10; Write-Host "Request $i`: $($r.StatusCode)" }
    catch { if ($_.Exception.Response) { Write-Host "Request $i`: $([int]$_.Exception.Response.StatusCode)" } else { throw } }
    Start-Sleep -Milliseconds 150
}
Write-Host 'Traffic is limited to the recorded local demo route.'
