. "$PSScriptRoot/common.ps1"
Import-LocalEnvironment
$demoFile = Join-Path $script:ProjectRoot '.gatekeeper-demo.json'
$envFile = Join-Path $script:ProjectRoot '.env'
$demoPassword = [Environment]::GetEnvironmentVariable('GATEKEEPER_DEMO_TENANT_PASSWORD', 'Process')
if (-not $demoPassword) {
    $demoPassword = New-LocalSecret
    [System.IO.File]::AppendAllText($envFile, "`nGATEKEEPER_DEMO_TENANT_PASSWORD=$demoPassword`n", [System.Text.UTF8Encoding]::new($false))
    [Environment]::SetEnvironmentVariable('GATEKEEPER_DEMO_TENANT_PASSWORD', $demoPassword, 'Process')
    Write-Host 'Created a separate ignored demo tenant password in .env.'
}
if ($demoPassword.Length -lt 16) { throw 'GATEKEEPER_DEMO_TENANT_PASSWORD must contain at least 16 characters.' }
function DemoApi([string]$Method, [string]$Path, $Body, $Headers) {
    $options = @{ Method=$Method; Uri="http://127.0.0.1:8081$Path"; Headers=$Headers; TimeoutSec=15; ErrorAction='Stop' }
    if ($null -ne $Body) { $options.ContentType='application/json'; $options.Body=($Body | ConvertTo-Json -Depth 10 -Compress) }
    return Invoke-RestMethod @options
}
$login = DemoApi 'POST' '/api/auth/login' @{ username='platform-admin'; password=$env:GATEKEEPER_PLATFORM_PASSWORD } @{}
$adminHeaders = @{ Authorization="Bearer $($login.token)" }
if (Test-Path -LiteralPath $demoFile) {
    $demo = Get-Content -Raw -LiteralPath $demoFile | ConvertFrom-Json
    $org = DemoApi 'GET' "/api/platform/organizations/$($demo.organizationId)" $null $adminHeaders
    if ($org.slug -ne $demo.slug -or $org.status -eq 'SUSPENDED') { throw 'Recorded demo organization changed or is suspended; no existing data was modified.' }
} else {
    $suffix = [guid]::NewGuid().ToString('N').Substring(0, 10)
    $slug = "gatekeeper-demo-$suffix"
    $org = DemoApi 'POST' '/api/platform/organizations' @{ name="GateKeeper Demo $suffix"; slug=$slug } $adminHeaders
    $demo = @{ organizationId=$org.id; slug=$slug; username="demo-$suffix" }
    $demo | ConvertTo-Json | Set-Content -LiteralPath $demoFile -Encoding UTF8
    Write-Host "Created demo organization $slug."
}
if ($org.status -eq 'PENDING') { $org = DemoApi 'PATCH' "/api/platform/organizations/$($demo.organizationId)/status" @{ status='ACTIVE' } $adminHeaders }
$existingAdmin = $null
try { $existingAdmin = DemoApi 'GET' "/api/platform/organizations/$($demo.organizationId)/tenant-admin" $null $adminHeaders }
catch { if (-not $_.Exception.Response -or [int]$_.Exception.Response.StatusCode -ne 404) { throw } }
if ($existingAdmin -and $existingAdmin.username -ne $demo.username) { throw 'The demo organization has a different tenant administrator; no account was modified.' }
if (-not $existingAdmin) { $null = DemoApi 'POST' "/api/platform/organizations/$($demo.organizationId)/tenant-admin" @{ username=$demo.username; password=$demoPassword; enabled=$true } $adminHeaders }
$tenant = DemoApi 'POST' '/api/auth/login' @{ username=$demo.username; password=$demoPassword } @{}
$tenantHeaders = @{ Authorization="Bearer $($tenant.token)" }
$routes = DemoApi 'GET' '/api/tenant/routes' $null $tenantHeaders
foreach ($definition in @(
    @{ id='demo'; name='Demo upstream'; path='demo'; timeout=2000; rate=$null },
    @{ id='limited'; name='Rate limit demo'; path='limited'; timeout=2000; rate=3 },
    @{ id='timeout'; name='Timeout demo'; path='timeout'; timeout=200; rate=$null }
)) {
    if (@($routes | Where-Object { $null -ne $_ -and $_.PSObject.Properties['routeId'] -and $_.routeId -eq $definition.id }).Count -eq 0) {
        $body = @{ routeId=$definition.id; name=$definition.name; pathPattern="/$($demo.slug)/$($definition.path)/**"; targetBaseUrl="http://127.0.0.1:$($env:GATEKEEPER_DEMO_PORT)"; targetPathPrefix='/'; requestsPerMinute=$definition.rate; responseTimeoutMs=$definition.timeout; idempotencyEnabled=$false; active=$true; allowedMethods=@('GET','POST'); headerRules=@(@{direction='REQUEST';action='ADD';headerName='X-Gateway-Demo';headerValue='yes'},@{direction='RESPONSE';action='ADD';headerName='X-GateKeeper-Demo';headerValue='enabled'}) }
        $null = DemoApi 'POST' '/api/tenant/routes' $body $tenantHeaders
        Write-Host "Created demo route $($definition.id)."
    } else { Write-Host "Preserved existing demo route $($definition.id)." }
}
Write-Host "Demo tenant username: $($demo.username)"
Write-Host 'Demo tenant password is stored only in your ignored .env as GATEKEEPER_DEMO_TENANT_PASSWORD.'
