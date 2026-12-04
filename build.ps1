param(
    [string]$JCardSimJar,
    [string]$BuildDirectory = (Join-Path $PSScriptRoot 'target'),
    [switch]$Test,
    [switch]$Maven
)

$ErrorActionPreference = 'Stop'
$java17 = Get-ChildItem -Path (Join-Path ${env:ProgramFiles} 'Eclipse Adoptium') -Directory -ErrorAction SilentlyContinue `
    | Where-Object { $_.Name -like 'jdk-17*' } | Sort-Object Name -Descending | Select-Object -First 1
if ($java17) {
    $env:JAVA_HOME = $java17.FullName
    $env:Path = (Join-Path $java17.FullName 'bin') + [IO.Path]::PathSeparator + $env:Path
}
$useMaven = $Maven -or -not $PSBoundParameters.ContainsKey('Maven')
if ($useMaven -and (Test-Path (Join-Path $PSScriptRoot 'pom.xml'))) {
    $mvn = Get-Command mvn -ErrorAction SilentlyContinue
    if (-not $mvn) {
        $mvnPath = Join-Path ${env:ProgramData} 'chocolatey\lib\maven\apache-maven-3.10.2\bin\mvn.cmd'
        if (Test-Path $mvnPath) { $mvn = Get-Item $mvnPath }
    }
    if (-not $mvn) { throw 'Không tìm thấy Maven. Mở terminal mới, cài Maven 3.9+, hoặc dùng -Maven:$false.' }
    Push-Location $PSScriptRoot
    try {
        $mvnExe = if ($mvn.Source) { $mvn.Source } else { $mvn.FullName }
        & $mvnExe $(if ($Test) { 'test' } else { 'package' })
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
    finally { Pop-Location }
    exit 0
}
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
