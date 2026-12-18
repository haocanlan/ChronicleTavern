#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

export DB_HOST="${DB_HOST:-127.0.0.1}"
export DB_PORT="${DB_PORT:-3306}"
export DB_USERNAME="${DB_USERNAME:-root}"
export DB_PASSWORD="${DB_PASSWORD:-123456}"
export SERVER_PORT="${SERVER_PORT:-8080}"

"${ROOT_DIR}/scripts/init-db.sh"

cleanup() {
  echo ""
  echo "[ChronicleTavern] Shutting down dev services..."
  if [[ -n "${BACKEND_PID:-}" ]]; then kill "${BACKEND_PID}" 2>/dev/null || true; fi
  if [[ -n "${FRONTEND_PID:-}" ]]; then kill "${FRONTEND_PID}" 2>/dev/null || true; fi
}
trap cleanup EXIT INT TERM

echo "[ChronicleTavern] Starting Spring Boot backend on http://127.0.0.1:${SERVER_PORT} ..."
(
  cd "${ROOT_DIR}/backend"
  mvn spring-boot:run
) &
BACKEND_PID=$!

echo "[ChronicleTavern] Ensuring frontend dependencies..."
(
  cd "${ROOT_DIR}/frontend"
  if [[ ! -d node_modules ]]; then
    pnpm install
  fi
  echo "[ChronicleTavern] Starting Vite frontend on http://localhost:5173 ..."
  pnpm dev
) &
FRONTEND_PID=$!

wait
