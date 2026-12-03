#!/usr/bin/env bash
set -euo pipefail

check() {
  local name=$1
  local url=$2
  local i
  for i in $(seq 1 30); do
    if curl -sf "$url" >/dev/null; then
      echo "$name: OK"
      return 0
    fi
    sleep 1
  done
  echo "$name: FAIL (timeout after 30s)" >&2
  return 1
}

check Frontend http://localhost:3000
check Terminal http://localhost:3001/health
check Backend http://localhost:8080/api/health
echo "All services healthy!"
