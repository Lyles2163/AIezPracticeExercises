#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_DIR="${SCRIPT_DIR}/pids"

SERVICES=(
  "GatewayModule"
  "AIModule"
  "PracticeModule"
  "UserModule"
  "AuthModule"
)

for module in "${SERVICES[@]}"; do
  pid_file="${PID_DIR}/${module}.pid"
  if [[ ! -f "${pid_file}" ]]; then
    echo "[SKIP] ${module} 无 PID 文件"
    continue
  fi
  pid="$(cat "${pid_file}")"
  if kill -0 "${pid}" >/dev/null 2>&1; then
    echo "[STOP] 正在优雅停止 ${module} (PID=${pid})..."
    kill "${pid}"
    for _ in $(seq 1 20); do
      if ! kill -0 "${pid}" >/dev/null 2>&1; then
        break
      fi
      sleep 1
    done
    if kill -0 "${pid}" >/dev/null 2>&1; then
      echo "[KILL] ${module} 超时未退出，强制终止 (PID=${pid})"
      kill -9 "${pid}" || true
    fi
    echo "[OK]   ${module} 已停止"
  else
    echo "[SKIP] ${module} 进程已不存在 (PID=${pid})"
  fi
  rm -f "${pid_file}"
done
