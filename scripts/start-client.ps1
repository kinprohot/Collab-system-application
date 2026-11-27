$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

$EnvFile = Join-Path $RootDir ".env"
if (Test-Path $EnvFile) {
    $env:COLLAB_ENV_FILE = $EnvFile
}

Write-Host "Ensuring shared common module is installed..."
mvn -B -pl common install -DskipTests
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}

Write-Host "Launching CollabSystem JavaFX Client..."
mvn -B -pl client javafx:run
