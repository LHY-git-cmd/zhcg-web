# Run from the project root with JDK 17, Maven and npm. Isolate the build from mapped Windows paths.
# The package goes to a new directory. No previous JAR or SQLite database is replaced.
param([switch]$Offline)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath '.').Path
$work = Join-Path ([System.IO.Path]::GetTempPath()) ('service-spaces-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
Write-Output "Build directory $work"
Copy-Item -LiteralPath 'frontend','src','pom.xml','package.json','package-lock.json','index.html','vite.config.js' -Destination $work -Recurse
Push-Location -LiteralPath $work
try {
    $install = @('ci','--no-audit','--no-fund')
    $build = @('-B','package')
    if ($Offline) { $install += '--offline'; $build += '-o' }
    npm.cmd @install
    if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' }
    npm.cmd run build
    if ($LASTEXITCODE -ne 0) { throw 'Vite build failed' }
    mvn.cmd @build
    if ($LASTEXITCODE -ne 0) { throw 'Maven package failed' }
    $output = Join-Path $root ('target/' + (Split-Path $work -Leaf))
    New-Item -ItemType Directory -Path $output | Out-Null
    Copy-Item -LiteralPath 'target/service-spaces-1.0.0.jar' -Destination $output
    Write-Output "JAR directory $output"
} finally {
    Pop-Location
}
