. "$PSScriptRoot/common.ps1"
Import-LocalEnvironment
$management = 'http://127.0.0.1:8081'
$gateway = 'http://127.0.0.1:8080'
$gatewayLog = Join-Path $script:RunDir 'smart-gateway-service.out.log'
$analyticsLog = Join-Path $script:RunDir 'analytics-service.out.log'
$suffix = [guid]::NewGuid().ToString('N').Substring(0, 10)
$organizationIds = @()
$routeId = $null
$tenantHeaders = $null

function Api([string]$Method, [string]$Url, $Body, $Headers) {
    $parameters = @{ Method=$Method; Uri=$Url; Headers=$Headers; TimeoutSec=15; ErrorAction='Stop' }
    if ($null -ne $Body) { $parameters.ContentType='application/json'; $parameters.Body=($Body | ConvertTo-Json -Depth 10 -Compress) }
    return Invoke-RestMethod @parameters
}
function Status([string]$Method, [string]$Url, $Headers, [string]$Body = '') {
    try {
        $parameters = @{ Method=$Method; Uri=$Url; Headers=$Headers; UseBasicParsing=$true; TimeoutSec=15; ErrorAction='Stop' }
        if ($Body) { $parameters.Body=$Body; $parameters.ContentType='application/json' }
        $result = Invoke-WebRequest @parameters
        return @{ Code=[int]$result.StatusCode; Content=$result.Content; RequestId=$result.Headers['X-Request-Id']; Headers=$result.Headers }
    } catch {
        if ($_.Exception.Response) { return @{ Code=[int]$_.Exception.Response.StatusCode; Content=''; RequestId=''; Headers=@{} } }
        throw
    }
}
function Expect([bool]$Condition, [string]$Message) { if (-not $Condition) { throw "Verification failed: $Message" }; Write-Host "PASS: $Message" }
function Wait-Sync([string]$Route, [long]$Version) {
    $deadline = (Get-Date).AddSeconds(35)
    do {
        if (Test-Path -LiteralPath $gatewayLog) {
            $expected = 'Gateway configuration updated routeId=' + $Route + ' configurationVersion=' + $Version
            $lines = @(Select-String -LiteralPath $gatewayLog -SimpleMatch $expected -ErrorAction SilentlyContinue | Where-Object { $_.Line -match ([regex]::Escape($expected) + '$') })
            if ($lines.Count -gt 0) { return }
        }
        Start-Sleep -Seconds 1
    } while ((Get-Date) -lt $deadline)
    throw "Kafka route synchronization not observed for version $Version."
}
function Wait-Analytics([string]$RequestId) {
    $deadline = (Get-Date).AddSeconds(30)
    do {
        if ((Test-Path -LiteralPath $analyticsLog) -and (Select-String -LiteralPath $analyticsLog -SimpleMatch "Gateway event requestId=$RequestId " -Quiet)) { return }
        Start-Sleep -Seconds 1
    } while ((Get-Date) -lt $deadline)
    throw 'Analytics consumer did not log the request metadata event.'
}

try {
    $admin = Api 'POST' "$management/api/auth/login" @{ username='platform-admin'; password=$env:GATEKEEPER_PLATFORM_PASSWORD } @{}
    $adminHeaders = @{ Authorization="Bearer $($admin.token)" }
    Expect ($admin.role -eq 'PLATFORM_ADMIN') 'platform JWT login'
    Expect ((Status 'GET' "$management/api/platform/organizations" @{}).Code -eq 401) 'platform API rejects unauthenticated requests'
    $org = Api 'POST' "$management/api/platform/organizations" @{ name="Verification $suffix"; slug="verify-$suffix" } $adminHeaders
    $organizationIds += $org.id
    $org = Api 'PUT' "$management/api/platform/organizations/$($org.id)" @{ name="Verification Updated $suffix"; slug="verify-$suffix" } $adminHeaders
    Expect ($org.name -eq "Verification Updated $suffix") 'organization create/update'
    Expect ((Api 'GET' "$management/api/platform/organizations/$($org.id)" $null $adminHeaders).id -eq $org.id) 'organization read'
    $org = Api 'PATCH' "$management/api/platform/organizations/$($org.id)/status" @{ status='ACTIVE' } $adminHeaders
    $password = New-LocalSecret
    $null = Api 'POST' "$management/api/platform/organizations/$($org.id)/tenant-admin" @{ username="verify-$suffix"; password=$password; enabled=$true } $adminHeaders
    $tenant = Api 'POST' "$management/api/auth/login" @{ username="verify-$suffix"; password=$password } @{}
    $tenantHeaders = @{ Authorization="Bearer $($tenant.token)" }
    Expect ($tenant.role -eq 'TENANT_ADMIN' -and $tenant.organizationId -eq $org.id) 'tenant JWT login'
    Expect ((Status 'GET' "$management/api/platform/organizations" $tenantHeaders).Code -eq 403) 'role-based authorization'
    $otherOrg = Api 'POST' "$management/api/platform/organizations" @{ name="Other Verification $suffix"; slug="other-$suffix" } $adminHeaders
    $organizationIds += $otherOrg.id
    $null = Api 'PATCH' "$management/api/platform/organizations/$($otherOrg.id)/status" @{ status='ACTIVE' } $adminHeaders
    $otherPassword = New-LocalSecret
    $null = Api 'POST' "$management/api/platform/organizations/$($otherOrg.id)/tenant-admin" @{ username="other-$suffix"; password=$otherPassword; enabled=$true } $adminHeaders
    $other = Api 'POST' "$management/api/auth/login" @{ username="other-$suffix"; password=$otherPassword } @{}
    $otherHeaders = @{ Authorization="Bearer $($other.token)" }
    $path = "/verify-$suffix/demo/**"
    $routeName = "route-$suffix"
    $routeBody = @{ routeId=$routeName; name='Demo verification'; pathPattern=$path; targetBaseUrl='http://127.0.0.1:8090'; targetPathPrefix='/'; responseTimeoutMs=1000; idempotencyEnabled=$false; active=$true; allowedMethods=@('GET','POST'); headerRules=@(@{direction='REQUEST';action='ADD';headerName='X-Gateway-Demo';headerValue='yes'}, @{direction='RESPONSE';action='ADD';headerName='X-Gateway-Verified';headerValue='yes'}) }
    $route = Api 'POST' "$management/api/tenant/routes" $routeBody $tenantHeaders
    $routeId = $route.id
    Wait-Sync $routeName $route.configurationVersion
    Expect ((Api 'GET' "$management/api/tenant/routes/$routeId" $null $tenantHeaders).routeId -eq $routeName) 'route create/read and Kafka notification'
    Expect ((Status 'GET' "$management/api/tenant/routes/$routeId" $otherHeaders).Code -eq 404) 'management route ownership isolation'
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/items" @{}).Code -eq 401) 'gateway rejects unauthenticated request'
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/items" @{ Authorization='Bearer invalid-token' }).Code -eq 401) 'gateway rejects invalid JWT'
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/items" $otherHeaders).Code -eq 404) 'gateway isolates tenants'
    $get = Status 'GET' "$gateway/verify-$suffix/demo/items" $tenantHeaders
    Expect ($get.Code -eq 200 -and $get.Content -match '"requestHeaderApplied":true' -and $get.Headers['X-Gateway-Verified'] -eq 'yes') 'GET forwarding and request/response header rules'
    Wait-Analytics $get.RequestId
    Expect $true 'Kafka gateway event consumed by analytics'
    $marker = "payload-$suffix"
    Expect ((Status 'POST' "$gateway/verify-$suffix/demo/items" $tenantHeaders ('{"marker":"' + $marker + '"}')).Code -eq 201) 'POST forwarding'
    Start-Sleep -Seconds 1
    $bodyInLogs = @(Select-String -LiteralPath $gatewayLog,$analyticsLog -SimpleMatch $marker -ErrorAction SilentlyContinue)
    Expect ($bodyInLogs.Count -eq 0) 'request body omitted from gateway and analytics logs'
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/error" $tenantHeaders).Code -eq 503) 'upstream error status forwarding'
    Expect ((Status 'PUT' "$gateway/verify-$suffix/demo/items" $tenantHeaders).Code -eq 405) 'route HTTP method enforcement'
    $routeBody.responseTimeoutMs=100
    $route = Api 'PUT' "$management/api/tenant/routes/$routeId" $routeBody $tenantHeaders
    Wait-Sync $routeName $route.configurationVersion
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/delay?ms=1000" $tenantHeaders).Code -eq 504) 'updated route timeout and Kafka synchronization'
    $routeBody.responseTimeoutMs=2000; $routeBody.requestsPerMinute=2
    $route = Api 'PUT' "$management/api/tenant/routes/$routeId" $routeBody $tenantHeaders
    Wait-Sync $routeName $route.configurationVersion
    $first = Status 'GET' "$gateway/verify-$suffix/demo/items" $tenantHeaders
    $second = Status 'GET' "$gateway/verify-$suffix/demo/items" $tenantHeaders
    $third = Status 'GET' "$gateway/verify-$suffix/demo/items" $tenantHeaders
    Expect ($first.Code -eq 200 -and $second.Code -eq 200 -and $third.Code -eq 429) 'Redis-backed per-route rate limit'
    $route = Api 'PATCH' "$management/api/tenant/routes/$routeId/status" @{ active=$false } $tenantHeaders
    Wait-Sync $routeName $route.configurationVersion
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/items" $tenantHeaders).Code -eq 404) 'route deactivation enforcement'
    $route = Api 'PATCH' "$management/api/tenant/routes/$routeId/status" @{ active=$true } $tenantHeaders
    Wait-Sync $routeName $route.configurationVersion
    $routeBody.requestsPerMinute=$null
    $routeBody.targetBaseUrl='http://127.0.0.1:13306'
    $route = Api 'PUT' "$management/api/tenant/routes/$routeId" $routeBody $tenantHeaders
    Wait-Sync $routeName $route.configurationVersion
    Expect ((Status 'GET' "$gateway/verify-$suffix/demo/items" $tenantHeaders).Code -eq 502) 'SSRF allowlist blocks a non-allowlisted local database'
    $null = Api 'DELETE' "$management/api/tenant/routes/$routeId" $null $tenantHeaders
    $routeId = $null
    Expect $true 'route deletion'
} finally {
    if ($null -ne $routeId -and $null -ne $tenantHeaders) { try { $null = Api 'DELETE' "$management/api/tenant/routes/$routeId" $null $tenantHeaders } catch { Write-Warning 'Could not remove test route; inspect the verification organization.' } }
    foreach ($id in $organizationIds) {
        try { $null = Api 'DELETE' "$management/api/platform/organizations/$id/tenant-admin" $null $adminHeaders } catch { }
        try { $null = Api 'DELETE' "$management/api/platform/organizations/$id" $null $adminHeaders; Write-Host "Soft-deleted verification organization $id." } catch { Write-Warning "Could not soft-delete verification organization $id." }
    }
}
