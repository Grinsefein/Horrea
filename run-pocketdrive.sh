#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$SCRIPT_DIR/server"

PORT="${PORT:-8443}"
GRPC_PORT="${GRPC_PORT:-50051}"
HOST="${HOST:-0.0.0.0}"
DATA_DIR="${DATA_DIR:-$SERVER_DIR/data}"
AUTO_PURGE_DAYS="${AUTO_PURGE_DAYS:-30}"
PUBLIC_URL="${PUBLIC_URL:-}"
MODE="node"
RUN_TESTS=0
FORCE_INSTALL=0

usage() {
  cat <<EOF
PocketDrive Runner — Backend API (Android) + Web Drive Frontend

Usage:
  ./run-pocketdrive.sh [options]

Options:
  --port <num>          HTTP API & Web UI port (default: 8443)
  --grpc-port <num>     gRPC HTTP/2 sync port (default: 50051)
  --host <addr>         Bind host (default: 0.0.0.0)
  --data-dir <path>     Data directory for SQLite DB & blobs (default: ./server/data)
  --purge-days <num>    Trash/Spam auto-purge retention in days (default: 30)
  --public-url <url>    Public base URL for shared links (optional)
  --docker              Run via docker compose instead of local Node.js
  --install             Force npm install in ./server before starting
  --test                Run backend test suite and exit
  -h, --help            Show this help message

Examples:
  ./run-pocketdrive.sh
  ./run-pocketdrive.sh --port 9000 --purge-days 15
  ./run-pocketdrive.sh --docker
  ./run-pocketdrive.sh --test
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --port)
      PORT="$2"
      shift 2
      ;;
    --grpc-port)
      GRPC_PORT="$2"
      shift 2
      ;;
    --host)
      HOST="$2"
      shift 2
      ;;
    --data-dir)
      DATA_DIR="$2"
      shift 2
      ;;
    --purge-days)
      AUTO_PURGE_DAYS="$2"
      shift 2
      ;;
    --public-url)
      PUBLIC_URL="$2"
      shift 2
      ;;
    --docker)
      MODE="docker"
      shift
      ;;
    --install)
      FORCE_INSTALL=1
      shift
      ;;
    --test)
      RUN_TESTS=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ ! -d "$SERVER_DIR" ]]; then
  echo "Error: server directory not found at $SERVER_DIR" >&2
  exit 1
fi

if [[ "$RUN_TESTS" -eq 1 ]]; then
  echo "Running PocketDrive backend test suite..."
  exec node --test "$SERVER_DIR/server.test.js"
fi

if [[ "$MODE" == "docker" ]]; then
  if ! command -v docker >/dev/null 2>&1; then
    echo "Error: docker is not installed or not in PATH." >&2
    exit 1
  fi
  echo "Starting PocketDrive backend & web frontend with Docker Compose..."
  cd "$SERVER_DIR"
  exec docker compose up --build
fi

if ! command -v node >/dev/null 2>&1; then
  echo "Error: Node.js (>= 22.13.0) is required to run PocketDrive server." >&2
  exit 1
fi

NODE_VERSION="$(node -v | sed 's/^v//')"
NODE_MAJOR="${NODE_VERSION%%.*}"
if [[ "$NODE_MAJOR" -lt 22 ]]; then
  echo "Warning: Detected Node.js v$NODE_VERSION. Node.js 22.13+ is recommended (uses node:sqlite)." >&2
fi

if [[ ! -f "$SERVER_DIR/.env" && -f "$SERVER_DIR/.env.example" ]]; then
  cp "$SERVER_DIR/.env.example" "$SERVER_DIR/.env"
  echo "Created $SERVER_DIR/.env from .env.example"
fi

if [[ "$FORCE_INSTALL" -eq 1 || ! -d "$SERVER_DIR/node_modules" ]]; then
  if command -v npm >/dev/null 2>&1; then
    echo "Installing server dependencies in $SERVER_DIR..."
    (cd "$SERVER_DIR" && npm install)
  else
    echo "Error: npm is required to install server dependencies." >&2
    exit 1
  fi
fi

mkdir -p "$DATA_DIR"

LAN_IP="$(hostname -I 2>/dev/null | awk '{print $1}' || true)"
if [[ -z "$LAN_IP" ]]; then
  LAN_IP="127.0.0.1"
fi

echo ""
echo "============================================================"
echo "  PocketDrive Server (Android Backend + Web Drive Frontend)"
echo "============================================================"
echo "  Local Web UI:      http://localhost:${PORT}"
echo "  Android App URL:   http://${LAN_IP}:${PORT} (gRPC + REST API)"
echo "  API Base URL:      http://${LAN_IP}:${PORT}/api"
echo "  gRPC Sync (H2C):   grpc://${LAN_IP}:${GRPC_PORT}"
echo "  gRPC Live Status:  http://${LAN_IP}:${PORT}/api/grpc/status"
echo "  Storage Breakdown: http://${LAN_IP}:${PORT}/api/storage/breakdown"
echo "  Trash Status:      http://${LAN_IP}:${PORT}/api/trash/status"
echo "  Data Directory:    ${DATA_DIR}"
echo "  Auto-Purge Days:   ${AUTO_PURGE_DAYS}"
echo "------------------------------------------------------------"
echo "  Press Ctrl+C to stop cleanly."
echo "============================================================"
echo ""

export PORT GRPC_PORT HOST DATA_DIR AUTO_PURGE_DAYS
if [[ -n "$PUBLIC_URL" ]]; then
  export PUBLIC_URL
fi

cd "$SERVER_DIR"
trap 'echo ""; echo "Stopping PocketDrive server..."; exit 0' INT TERM
exec node server.js
