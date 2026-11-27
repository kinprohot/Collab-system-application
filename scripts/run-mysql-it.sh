#!/usr/bin/env bash
# ============================================================
# run-mysql-it.sh
# Spins up MySQL 8.0 via Docker Compose, waits until healthy,
# runs the @Tag("mysql-it") integration tests, then tears down.
# Usage: bash scripts/run-mysql-it.sh
# ============================================================
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

DB_URL="jdbc:mysql://127.0.0.1:3306/collab_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC"
DB_USER="collab_user"
DB_PASS="TestPass123!"

cleanup() {
    echo "[mysql-it] Stopping MySQL container..."
    docker compose down
}
trap cleanup EXIT

# ---- 1. Start MySQL container ----
echo "[mysql-it] Starting MySQL container..."
docker compose up -d mysql

# ---- 2. Wait until healthy (max 90 s) ----
DEADLINE=$(( $(date +%s) + 90 ))
while true; do
    STATUS=$(docker inspect --format '{{.State.Health.Status}}' collab_mysql 2>/dev/null || echo "unknown")
    if [[ "$STATUS" == "healthy" ]]; then
        echo "[mysql-it] MySQL is healthy."
        break
    fi
    if (( $(date +%s) >= DEADLINE )); then
        docker compose logs mysql
        echo "[mysql-it] ERROR: MySQL did not become healthy within 90 s (status: $STATUS)"
        exit 1
    fi
    echo "[mysql-it] Waiting for MySQL health ($STATUS)..."
    sleep 4
done

# ---- 3. Run mysql-it tests ----
echo "[mysql-it] Running: mvn verify -Pmysql-it ..."
mvn -B verify -Pmysql-it \
    "-DDB_URL=$DB_URL" \
    "-DDB_USER=$DB_USER" \
    "-DDB_PASSWORD=$DB_PASS"

echo "[mysql-it] ALL mysql-it TESTS PASSED"
