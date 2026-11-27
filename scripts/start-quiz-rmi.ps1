$ErrorActionPreference = "Stop"
$RootDir = Split-Path -Parent $PSScriptRoot
Set-Location $RootDir

$EnvFile = Join-Path $RootDir ".env"
if (-not (Test-Path $EnvFile)) {
    Write-Warning ".env not found at $EnvFile. Copy .env.example to .env and configure DB/secret values first."
}
$env:COLLAB_ENV_FILE = $EnvFile

if (-not (Test-Path "$RootDir\server\target\collab-server-1.0.0-SNAPSHOT.jar")) {
    mvn -B -pl server -am package -DskipTests
}

Write-Host "Starting CollabSystem Decoupled Java RMI Quiz Server..."
java -cp "$RootDir\server\target\collab-server-1.0.0-SNAPSHOT.jar" com.collab.server.QuizRmiServerMain
