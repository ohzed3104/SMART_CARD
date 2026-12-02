$ErrorActionPreference = 'Continue'
$root = $PSScriptRoot
$ok = $true
function Check-Command($name, $label, $required = $true) {
    $cmd = Get-Command $name -ErrorAction SilentlyContinue
    if ($cmd) { Write-Host "[OK] ${label}: $(& $name --version 2>$null | Select-Object -First 1)" -ForegroundColor Green }
    elseif ($required) { Write-Host "[MISS] $label ($name)" -ForegroundColor Red; $script:ok = $false }
    else { Write-Host "[SKIP] $label (optional)" -ForegroundColor Yellow }
}
$java = Get-Command java -ErrorAction SilentlyContinue
if ($java) {
    $version = (& java -version 2>&1 | Select-String 'version' | Select-Object -First 1).ToString()
    if ($version -match '"17\.') { Write-Host "[OK] JDK 17: $version" -ForegroundColor Green }
    else { Write-Host "[WARN] Java found but JDK 17 is recommended: $version" -ForegroundColor Yellow }
} else { Write-Host '[MISS] Java/JDK 17' -ForegroundColor Red; $ok = $false }
Check-Command 'mvn' 'Maven 3.9+'
Check-Command 'node' 'Node.js (frontend)'
Check-Command 'npm' 'npm (frontend)'
Check-Command 'docker' 'Docker (optional)' $false
$jar = Join-Path $env:USERPROFILE '.m2\repository\com\klinec\jcardsim\3.0.6.0\jcardsim-3.0.6.0.jar'
if (Test-Path $jar) { Write-Host "[OK] jCardSim: $jar" -ForegroundColor Green } else { Write-Host '[INFO] jCardSim will be downloaded by Maven' -ForegroundColor Cyan }
if (Test-Path (Join-Path $root 'frontend\node_modules')) { Write-Host '[OK] Frontend dependencies installed' -ForegroundColor Green } else { Write-Host '[INFO] Run npm install in frontend on first use' -ForegroundColor Cyan }
if (-not $ok) { Write-Host "`nInstall missing required tools, reopen VS Code, and run this script again." -ForegroundColor Yellow; exit 1 }
Write-Host "`nEnvironment is ready for the virtual-card demo." -ForegroundColor Green
