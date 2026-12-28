. "$PSScriptRoot/common.ps1"
Import-LocalEnvironment
$demoFile = Join-Path $script:ProjectRoot '.gatekeeper-demo.json'
if (-not (Test-Path -LiteralPath $demoFile)) { throw 'Start the application with start.ps1 first.' }
$demo = Get-Content -Raw -LiteralPath $demoFile | ConvertFrom-Json
$env:GATEKEEPER_DEMO_USERNAME = $demo.username
$chrome = Join-Path $env:ProgramFiles 'Google/Chrome/Application/chrome.exe'
if (-not (Test-Path -LiteralPath $chrome)) { $chrome = Join-Path ${env:ProgramFiles(x86)} 'Microsoft/Edge/Application/msedge.exe' }
if (Test-Path -LiteralPath $chrome) { $env:PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH = $chrome }
Push-Location (Join-Path $script:ProjectRoot 'frontend')
try { & npm.cmd run test:e2e; if ($LASTEXITCODE -ne 0) { throw 'Browser tests failed.' } } finally { Pop-Location }
