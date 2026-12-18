#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
DB_USERNAME="${DB_USERNAME:-root}"
DB_PASSWORD="${DB_PASSWORD:-123456}"

echo "[ChronicleTavern] Initializing MySQL databases (${DB_HOST}:${DB_PORT})..."
MYSQL_PWD="${DB_PASSWORD}" mysql -u "${DB_USERNAME}" -h "${DB_HOST}" -P "${DB_PORT}" < "${ROOT_DIR}/sql/init.sql"
echo "[ChronicleTavern] Database initialization complete (idempotent)."
