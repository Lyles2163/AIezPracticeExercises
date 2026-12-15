#!/usr/bin/env bash
set -euo pipefail

# dsh-pet 独立模式生产轻量启动脚本（无界面 web 模式，不拉起 Electron）
# 功能：
#   1. 校验 Node.js >= 22.12 及 pet-server 依赖
#   2. 若缺少 ~/.dsh/dsh-pet/main-config.jsonc，自动生成 display="web" 防止 Linux 无桌面环境拉起 Electron
#   3. 若缺少 ~/.dsh/dsh-pet/standalone-ai.json 且 .env 配置了有效 EZ_PET_API_KEY，自动对接本机网关 /ai/v1
#   4. 后台启动 node lib/standalone.js --port 3080，等待运行清单生成
#   5. 提取本次随机 x-dsh-pet-token 写入 Nginx include 片段并自动 reload Nginx

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENV_FILE="${SCRIPT_DIR}/.env"
LOG_DIR="${SCRIPT_DIR}/logs"
PID_DIR="${SCRIPT_DIR}/pids"
NODE_BIN="${NODE_BIN:-node}"

mkdir -p "${LOG_DIR}" "${PID_DIR}"

if [[ -f "${ENV_FILE}" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
  set +a
fi

PET_DIR="${PET_DIR:-/opt/ez-practice/pet-server}"
PET_PORT="${PET_PORT:-3080}"
PET_TOKEN_INC="${PET_TOKEN_INC:-${SCRIPT_DIR}/pet-token.inc}"
PET_AI_MODEL="${PET_AI_MODEL:-nvidia/nemotron-3-ultra-550b-a55b}"
DSH_HOME_DIR="${DSH_HOME:-${HOME}/.dsh}"
PET_STATE_DIR="${DSH_HOME_DIR}/dsh-pet"
MANIFEST_FILE="${PET_STATE_DIR}/standalone-runtime.json"
MAIN_CONFIG_FILE="${PET_STATE_DIR}/main-config.jsonc"
AI_CONFIG_FILE="${PET_STATE_DIR}/standalone-ai.json"
PID_FILE="${PID_DIR}/pet-server.pid"

# 1. 基础环境检查
if ! command -v "${NODE_BIN}" >/dev/null 2>&1; then
  echo "[ERR]  未找到 node，请先安装 Node.js >= 22.12"
  exit 1
fi

NODE_OK="$("${NODE_BIN}" -e 'const [maj,min]=process.versions.node.split(".").map(Number); console.log(maj>22 || (maj===22 && min>=12) ? "1" : "0")')"
if [[ "${NODE_OK}" != "1" ]]; then
  echo "[ERR]  dsh-pet 需要 Node.js >= 22.12，当前版本：$("${NODE_BIN}" -v)"
  exit 1
fi

if [[ ! -f "${PET_DIR}/lib/standalone.js" ]]; then
  echo "[ERR]  未找到 ${PET_DIR}/lib/standalone.js，请先上传 EZ_frontend/pet-server 至 ${PET_DIR}"
  exit 1
fi

if [[ ! -d "${PET_DIR}/node_modules/openai" ]]; then
  echo "[ERR]  缺少依赖 ${PET_DIR}/node_modules，请先执行：npm install --omit=dev --prefix ${PET_DIR}"
  exit 1
fi

mkdir -p "${PET_STATE_DIR}"

# 2. 初始化无界面 web 模式配置（仅首次不存在时写入，避免覆盖自定义配置）
if [[ ! -f "${MAIN_CONFIG_FILE}" ]]; then
  cat > "${MAIN_CONFIG_FILE}" <<'EOF'
{
  // 云服务器无图形桌面：固定 display="web"，仅在浏览器 iframe 中渲染，绝不拉起 Electron 窗口
  "pets": [
    {
      "name": "蓝毛小女仆",
      "id": "main",
      "size": 462,
      "balanceEnabled": false,
      "whisperEnabled": true,
      "workStatusEnabled": true,
      "fixedEnabled": false,
      "display": "web",
      "position": {
        "corner": "bottom-right",
        "marginX": 24,
        "marginY": 24
      }
    }
  ]
}
EOF
  echo "[INIT] 已生成无界面配置 ${MAIN_CONFIG_FILE} (display=web)"
fi

# 3. 若未配置 standalone-ai.json 且 .env 提供了有效 EZ_PET_API_KEY，自动对接本机网关 /ai/v1
if [[ ! -f "${AI_CONFIG_FILE}" && -n "${EZ_PET_API_KEY:-}" && "${EZ_PET_API_KEY}" != CHANGE_ME* ]]; then
  "${NODE_BIN}" -e '
    const fs = require("node:fs");
    const data = {
      protocol: "openai-compatible",
      baseUrl: "http://127.0.0.1:8100/ai/v1",
      model: process.env.PET_AI_MODEL || "nvidia/nemotron-3-ultra-550b-a55b",
      enabled: true,
      automaticWhispers: false,
      whisperIntervalSec: 300,
      maxTokens: 1024,
      timeoutMs: 30000,
      apiKey: process.env.EZ_PET_API_KEY
    };
    fs.writeFileSync(process.argv[1], JSON.stringify(data, null, 2) + "\n", { mode: 0o600 });
  ' "${AI_CONFIG_FILE}"
  echo "[INIT] 已生成桌宠 AI 凭据 ${AI_CONFIG_FILE} -> http://127.0.0.1:8100/ai/v1"
fi

# 4. 启动或复用已有进程
NEED_START="1"
if [[ -f "${PID_FILE}" ]]; then
  OLD_PID="$(cat "${PID_FILE}")"
  if kill -0 "${OLD_PID}" >/dev/null 2>&1; then
    echo "[SKIP] pet-server 已在运行 (PID=${OLD_PID})，将重新同步 Nginx token"
    PET_PID="${OLD_PID}"
    NEED_START="0"
  fi
fi

if [[ "${NEED_START}" == "1" ]]; then
  echo "[START] 启动 dsh-pet standalone (port=${PET_PORT}, dir=${PET_DIR})..."
  (
    cd "${PET_DIR}"
    nohup "${NODE_BIN}" lib/standalone.js --port "${PET_PORT}" \
      > "${LOG_DIR}/pet-server.log" 2>&1 &
    echo $! > "${PID_FILE}"
  )
  PET_PID="$(cat "${PID_FILE}")"
fi

# 5. 等待运行清单就绪并读取本次随机 token
echo "[WAIT] 等待 ${MANIFEST_FILE} 就绪 (PID=${PET_PID})..."
TOKEN=""
ACTUAL_PORT=""
for _ in $(seq 1 30); do
  if ! kill -0 "${PET_PID}" >/dev/null 2>&1; then
    echo "[ERR]  pet-server 进程提前退出，请查看日志：${LOG_DIR}/pet-server.log"
    exit 1
  fi
  if [[ -f "${MANIFEST_FILE}" ]]; then
    PARSED="$("${NODE_BIN}" -e '
      const fs = require("node:fs");
      try {
        const d = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
        if (String(d.pid) === process.argv[2] && typeof d.token === "string" && d.token.length === 43) {
          console.log(d.port + " " + d.token);
        }
      } catch {}
    ' "${MANIFEST_FILE}" "${PET_PID}")"
    if [[ -n "${PARSED}" ]]; then
      ACTUAL_PORT="${PARSED%% *}"
      TOKEN="${PARSED#* }"
      break
    fi
  fi
  sleep 0.5
done

if [[ -z "${TOKEN}" ]]; then
  echo "[ERR]  等待 pet-server 运行清单超时，请检查日志：${LOG_DIR}/pet-server.log"
  exit 1
fi

if [[ "${ACTUAL_PORT}" != "${PET_PORT}" ]]; then
  echo "[WARN] 期望端口 ${PET_PORT} 被占用，实际监听在 ${ACTUAL_PORT}，请释放 ${PET_PORT} 后重启以确保 Nginx 代理一致"
fi

# 6. 原子写入 Nginx token include 文件并重载 Nginx
TMP_INC="${PET_TOKEN_INC}.tmp"
printf '# Auto-generated by start-pet.sh (PID=%s). Do NOT commit to Git.\nproxy_set_header x-dsh-pet-token "%s";\n' \
  "${PET_PID}" "${TOKEN}" > "${TMP_INC}"
chmod 644 "${TMP_INC}"
mv -f "${TMP_INC}" "${PET_TOKEN_INC}"
echo "[OK]   已写入桌宠令牌至 ${PET_TOKEN_INC}"

NGINX_BIN=""
if command -v nginx >/dev/null 2>&1; then
  NGINX_BIN="$(command -v nginx)"
elif [[ -x "/www/server/nginx/sbin/nginx" ]]; then
  NGINX_BIN="/www/server/nginx/sbin/nginx"
fi

if [[ -n "${NGINX_BIN}" ]]; then
  if "${NGINX_BIN}" -t >/dev/null 2>&1 && "${NGINX_BIN}" -s reload >/dev/null 2>&1; then
    echo "[OK]   Nginx (${NGINX_BIN}) 已重载，/pet/ 代理已生效"
  elif command -v sudo >/dev/null 2>&1 && sudo -n "${NGINX_BIN}" -t >/dev/null 2>&1 && sudo -n "${NGINX_BIN}" -s reload >/dev/null 2>&1; then
    echo "[OK]   Nginx (${NGINX_BIN}) 已通过 sudo 重载，/pet/ 代理已生效"
  else
    echo "[WARN] 无法自动重载 Nginx（权限不足或尚未配置站点），请手动执行：sudo ${NGINX_BIN} -t && sudo ${NGINX_BIN} -s reload"
  fi
fi

echo ""
echo "============================================================"
echo " dsh-pet 桌宠服务已启动 (PID=${PET_PID}, port=${ACTUAL_PORT})"
echo " 日志文件: ${LOG_DIR}/pet-server.log"
echo " 健康检查: curl -s http://127.0.0.1:${ACTUAL_PORT}/health"
echo "============================================================"
