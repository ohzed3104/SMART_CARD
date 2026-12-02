param([int]$ApiPort = 8081, [int]$WebPort = 5173)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$runtime = Join-Path $root '.demo-runtime'
New-Item -ItemType Directory -Force $runtime | Out-Null
$java17 = Get-ChildItem -Path (Join-Path ${env:ProgramFiles} 'Eclipse Adoptium') -Directory -ErrorAction SilentlyContinue | Where-Object Name -like 'jdk-17*' | Sort-Object Name -Descending | Select-Object -First 1
if ($java17) { $env:JAVA_HOME = $java17.FullName; $env:Path = (Join-Path $java17.FullName 'bin') + ';' + $env:Path }
$mvn = Get-Command mvn -ErrorAction SilentlyContinue
if (-not $mvn) { $candidate = Join-Path ${env:ProgramData} 'chocolatey\lib\maven\apache-maven-3.10.2\bin\mvn.cmd'; if (Test-Path $candidate) { $env:Path = (Split-Path $candidate) + ';' + $env:Path; $mvn = Get-Command mvn -ErrorAction SilentlyContinue } }
if (-not $mvn) { throw 'Maven not found. Run .\check-env.ps1.' }
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { throw 'npm not found. Install Node.js.' }
if (Get-NetTCPConnection -LocalPort $ApiPort -State Listen -ErrorAction SilentlyContinue) { throw "API port $ApiPort is busy. Run .\stop-demo.ps1 or choose another port." }
if (Get-NetTCPConnection -LocalPort $WebPort -State Listen -ErrorAction SilentlyContinue) { throw "Web port $WebPort is busy. Run .\stop-demo.ps1 or choose another port." }
Push-Location $root
try {
    & mvn -q -DskipTests compile
    if ($LASTEXITCODE -ne 0) { throw 'Backend compile failed.' }
    if (-not (Test-Path 'frontend\node_modules')) { Push-Location frontend; & npm install; if ($LASTEXITCODE -ne 0) { throw 'npm install failed.' }; Pop-Location }
    $jar = Join-Path $env:USERPROFILE '.m2\repository\com\klinec\jcardsim\3.0.6.0\jcardsim-3.0.6.0.jar'
    if (-not (Test-Path $jar)) { throw 'jCardSim was not found after Maven compile.' }
    $apiOut = Join-Path $runtime 'api.out'; $apiErr = Join-Path $runtime 'api.err'; $webOut = Join-Path $runtime 'web.out'; $webErr = Join-Path $runtime 'web.err'
    $api = Start-Process java -WindowStyle Hidden -ArgumentList '-cp',("target\classes;" + $jar),'salon.terminal.DemoServer',$ApiPort -WorkingDirectory $root -RedirectStandardOutput $apiOut -RedirectStandardError $apiErr -PassThru
    Set-Content (Join-Path $runtime 'api.pid') $api.Id
    $health = $null
    for ($i=0; $i -lt 20; $i++) { try { $health = Invoke-RestMethod "http://127.0.0.1:$ApiPort/api/health" -TimeoutSec 1; if ($health.ok) { break } } catch { Start-Sleep -Milliseconds 300 } }
    if (-not $health -or -not $health.ok) { throw 'Backend health failed. Check .demo-runtime\api.err and .demo-runtime\api.out.' }
    $npm = (Get-Command npm.cmd -ErrorAction SilentlyContinue).Source
    if (-not $npm) { $npm = (Get-Command npm -ErrorAction Stop).Source }
    $env:VITE_API_URL = "http://localhost:$ApiPort"
    $web = Start-Process $npm -WindowStyle Hidden -ArgumentList 'run','dev','--','--host','localhost','--port',$WebPort,'--strictPort' -WorkingDirectory (Join-Path $root 'frontend') -RedirectStandardOutput $webOut -RedirectStandardError $webErr -PassThru
    Set-Content (Join-Path $runtime 'web.pid') $web.Id
    Write-Host 'Demo is running:' -ForegroundColor Green
    Write-Host "  Web: http://localhost:$WebPort"
    Write-Host "  API: http://localhost:$ApiPort/api/health"
    Write-Host 'Stop with: .\stop-demo.ps1'
} finally { Pop-Location }
