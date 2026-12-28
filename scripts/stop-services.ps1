. "$PSScriptRoot/common.ps1"
foreach ($name in @('frontend','smart-gateway-service','analytics-service','api-management-service','demo-upstream')) {
    $record = Join-Path $script:RunDir "$name.json"
    if (-not (Test-Path -LiteralPath $record)) { Write-Host "$name has no project PID record."; continue }
    $saved = Get-Content -Raw -LiteralPath $record | ConvertFrom-Json
    $process = Get-Process -Id $saved.Id -ErrorAction SilentlyContinue
    if ($null -ne $process) {
        try { $details = Get-CimInstance Win32_Process -Filter "ProcessId = $($saved.Id)" -ErrorAction Stop }
        catch {
            Write-Warning "Cannot inspect PID $($saved.Id) for $name; leaving it and its PID record untouched. Run PowerShell with permission to inspect your own processes."
            continue
        }
        $started = [DateTime]::Parse($saved.Started).ToUniversalTime()
        $expectedProcess = if ($name -eq 'frontend') { 'node' } else { 'java' }
        if ($null -eq $details -or -not $details.CommandLine -or $process.ProcessName -ne $expectedProcess -or [Math]::Abs(($process.StartTime.ToUniversalTime() - $started).TotalSeconds) -gt 1 -or -not $details.CommandLine.Contains($saved.Jar)) {
            Write-Warning "PID $($saved.Id) no longer matches the recorded $name process; leaving it untouched and retaining $record."
            continue
        }
        # Windows console processes may not accept a non-forced close request.
        # Try the normal taskkill request first, then terminate only this verified PID if needed.
        $previousPreference = $ErrorActionPreference
        try { $ErrorActionPreference = 'Continue'; & taskkill.exe /PID $saved.Id *> $null }
        finally { $ErrorActionPreference = $previousPreference }
        $deadline = (Get-Date).AddSeconds(10)
        while ((Get-Process -Id $saved.Id -ErrorAction SilentlyContinue) -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 200 }
        if (-not $process.HasExited) {
            Write-Warning "$name did not exit after a normal close request; terminating the verified project process."
            try { $process.Kill(); $process.WaitForExit(10000) | Out-Null }
            catch { throw "Could not stop verified project PID $($saved.Id); PID record retained." }
            if (-not $process.HasExited) { throw "Project PID $($saved.Id) did not exit; PID record retained." }
        }
        Write-Host "Stopped $name (PID $($saved.Id))."
    } else { Write-Host "$name is already stopped." }
    Remove-Item -LiteralPath $record
}
Write-Host 'Infrastructure containers remain running. Use docker compose stop to stop them without removing data.'
