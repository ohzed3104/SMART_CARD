param(
    [string]$JCardSimJar,
    [string]$BuildDirectory = (Join-Path $PSScriptRoot 'target'),
    [switch]$Test
)

$ErrorActionPreference = 'Stop'
$buildDir = $BuildDirectory
$classes = Join-Path $buildDir 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
if (-not $JCardSimJar) {
    $JCardSimJar = Join-Path $buildDir 'jcardsim-3.0.6.0.jar'
    if (-not (Test-Path -LiteralPath $JCardSimJar)) {
        $uri = 'https://repo.maven.apache.org/maven2/com/klinec/jcardsim/3.0.6.0/jcardsim-3.0.6.0.jar'
        $downloadPath = "$JCardSimJar.download"
        Invoke-WebRequest -Uri $uri -OutFile $downloadPath
        Move-Item -LiteralPath $downloadPath -Destination $JCardSimJar
    }
}
$JCardSimJar = (Resolve-Path -LiteralPath $JCardSimJar).Path
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/main/java') -Recurse -Filter '*.java')
if ($Test) {
    $sources += @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/test/java') -Recurse -Filter '*.java')
}
& javac -encoding UTF-8 -cp $JCardSimJar -d $classes $sources.FullName
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
if ($Test) {
    $classPath = $classes + [IO.Path]::PathSeparator + $JCardSimJar
    & java -cp $classPath salon.terminal.SimulatorSmoke
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
