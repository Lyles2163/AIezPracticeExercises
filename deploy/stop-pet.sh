#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PID_FILE="${SCRIPT_DIR}/pids/pet-server.pid"
DSH_HOME_DIR="${DSH_HOME:-${HOME}/.dsh}"
MANIFEST_FILE="${DSH_HOME_DIR}/dsh-pet/standalone-runtime.json"

if [[ ! -f "${PID_FILE}" ]]; then
  echo "[SKIP] pet-server 无 PID 文件"
  exit 0
fi

pid="$(cat "${PID_FILE}")"
if kill -0 "${pid}" >/dev/null 2>&1; then
  echo "[STOP] 正在优雅停止 pet-server (PID=${pid})..."
  kill "${pid}"
  for _ in $(seq 1 15); do
    if ! kill -0 "${pid}" >/dev/null 2>&1; then
      break
    fi
    sleep 1
  done
  if kill -0 "${pid}" >/dev/null 2>&1; then
    echo "[KILL] pet-server 超时未退出，强制终止 (PID=${pid})"
    kill -9 "${pid}" || true
  fi
  echo "[OK]   pet-server 已停止"
else
  echo "[SKIP] pet-server 进程已不存在 (PID=${pid})"
fi

rm -f "${PID_FILE}"

# 仅当运行清单指向当前已停 PID 时清理，避免误删其他实例清单
if [[ -f "${MANIFEST_FILE}" ]] && command -v node >/dev/null 2>&1; then
  node -e '
    const fs = require("node:fs");
    try {
      const d = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
      if (String(d.pid) === process.argv[2]) fs.unlinkSync(process.argv[1]);
    } catch {}
  ' "${MANIFEST_FILE}" "${pid}" || true
fi
