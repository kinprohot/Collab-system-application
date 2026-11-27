# ============================================================
# run-mysql-it.ps1
# Spins up MySQL 8.0 via Docker Compose, waits until healthy,
# runs the @Tag("mysql-it") integration tests, then tears down.
# Usage: .\scripts\run-mysql-it.ps1
# ============================================================
Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $PSScriptRoot

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker CLI ('docker') not found on PATH. Install Docker Desktop or run 'mvn -B verify -Pmysql-it -DDB_URL=... -DDB_USER=... -DDB_PASSWORD=...' against a local MySQL 8.0 instance."
}

Push-Location $Root
try {
    # ---- 1. Start MySQL container ----
    Write-Host "[mysql-it] Starting MySQL container..." -ForegroundColor Cyan
    docker compose up -d mysql
    if ($LASTEXITCODE -ne 0) { throw "docker compose up failed (exit $LASTEXITCODE). Is Docker Desktop running?" }

    # ---- 2. Wait until healthy (max 90 s) ----
    $deadline = [System.DateTime]::UtcNow.AddSeconds(90)
    while ([System.DateTime]::UtcNow -lt $deadline) {
        $status = docker inspect --format "{{.State.Health.Status}}" collab_mysql 2>&1
        if ($status -eq "healthy") {
            Write-Host "[mysql-it] MySQL is healthy." -ForegroundColor Green
            break
        }
        Write-Host "[mysql-it] Waiting for MySQL health ($status)..."
        Start-Sleep -Seconds 4
    }

    $finalStatus = docker inspect --format "{{.State.Health.Status}}" collab_mysql 2>&1
    if ($finalStatus -ne "healthy") {
        docker compose logs mysql
        throw "MySQL container did not become healthy within 90 s (status: $finalStatus)"
    }

    # ---- 3. Run mysql-it tests ----
    $DB_URL  = "jdbc:mysql://127.0.0.1:3306/collab_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
    $DB_USER = "collab_user"
    $DB_PASS = "TestPass123!"

    Write-Host "[mysql-it] Running: mvn verify -Pmysql-it ..." -ForegroundColor Cyan
    mvn -B verify -Pmysql-it `
        "-DDB_URL=$DB_URL" `
        "-DDB_USER=$DB_USER" `
        "-DDB_PASSWORD=$DB_PASS"
    $mvnExit = $LASTEXITCODE
} finally {
    # ---- 4. Always tear down ----
    Write-Host "[mysql-it] Stopping MySQL container..." -ForegroundColor Cyan
    docker compose down
    Pop-Location
}

if ($mvnExit -ne 0) {
    Write-Host "[mysql-it] TESTS FAILED (exit $mvnExit)" -ForegroundColor Red
    exit $mvnExit
}
Write-Host "[mysql-it] ALL mysql-it TESTS PASSED" -ForegroundColor Green
