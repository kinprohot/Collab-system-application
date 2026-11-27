#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

export COLLAB_ENV_FILE="${COLLAB_ENV_FILE:-$ROOT_DIR/.env}"
MODE="${1:-help}"

case "$MODE" in
  chat-server)
    [ -f server/target/collab-server-1.0.0-SNAPSHOT.jar ] || mvn -B -pl server -am package -DskipTests
    exec java -cp server/target/collab-server-1.0.0-SNAPSHOT.jar com.collab.server.ServerMain
    ;;
  quiz-rmi)
    [ -f server/target/collab-server-1.0.0-SNAPSHOT.jar ] || mvn -B -pl server -am package -DskipTests
    exec java -cp server/target/collab-server-1.0.0-SNAPSHOT.jar com.collab.server.QuizRmiServerMain
    ;;
  client)
    mvn -B -pl common install -DskipTests
    exec mvn -B -pl client javafx:run
    ;;
  *)
    echo "Usage: $0 {chat-server|quiz-rmi|client}"
    exit 1
    ;;
esac
