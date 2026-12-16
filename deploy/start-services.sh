#!/usr/bin/env bash
set -euo pipefail

# ezPracticeExercises 生产轻量启动脚本（5 个核心服务，不启动独立的 LoggingModule 8104）
# 使用前提：
#   1. 已用 Java 21 打包（mvn clean package -DskipTests）并将 5 个 jar 放到 JAR_DIR（默认 ../jars 或各模块 target）
#      优先加载 <Module>.jar，并向后兼容旧版 <Module>-0.0.1-SNAPSHOT.jar
#   2. 已启动 Nacos / MySQL / Redis（docker compose --profile core up -d）
#   3. 已配置 deploy/.env

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
ENV_FILE="${SCRIPT_DIR}/.env"
LOG_DIR="${SCRIPT_DIR}/logs"
PID_DIR="${SCRIPT_DIR}/pids"
JAVA_BIN="${JAVA_BIN:-java}"

mkdir -p "${LOG_DIR}" "${PID_DIR}"

if [[ -f "${ENV_FILE}" ]]; then
  set -a
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
  set +a
else
  echo "[WARN] 未找到 ${ENV_FILE}，将使用当前 Shell 环境变量与默认配置启动"
fi

COMMON_JVM_OPTS=(
  "-Xss256k"
  "-XX:+UseG1GC"
  "-XX:MaxGCPauseMillis=100"
  "-XX:+UseStringDeduplication"
  "-XX:+ExitOnOutOfMemoryError"
  "-Dfile.encoding=UTF-8"
  "-Duser.timezone=Asia/Shanghai"
  "-Dspring.profiles.active=prod"
)

find_jar() {
  local module="$1"
  if [[ -n "${JAR_DIR:-}" && -f "${JAR_DIR}/${module}.jar" ]]; then
    echo "${JAR_DIR}/${module}.jar"
  elif [[ -f "${ROOT_DIR}/${module}/target/${module}.jar" ]]; then
    echo "${ROOT_DIR}/${module}/target/${module}.jar"
  elif [[ -n "${JAR_DIR:-}" && -f "${JAR_DIR}/${module}-0.0.1-SNAPSHOT.jar" ]]; then
    echo "${JAR_DIR}/${module}-0.0.1-SNAPSHOT.jar"
  elif [[ -f "${ROOT_DIR}/${module}/target/${module}-0.0.1-SNAPSHOT.jar" ]]; then
    echo "${ROOT_DIR}/${module}/target/${module}-0.0.1-SNAPSHOT.jar"
  else
    echo ""
  fi
}

wait_port() {
  local name="$1"
  local host="$2"
  local port="$3"
  local timeout="${4:-45}"
  echo "[WAIT] 等待 ${name} (${host}:${port}) 就绪..."
  for ((i=1; i<=timeout; i++)); do
    if (echo > "/dev/tcp/${host}/${port}") >/dev/null 2>&1; then
      echo "[OK]   ${name} 已就绪 (${i}s)"
      return 0
    fi
    sleep 1
  done
  echo "[ERR]  等待 ${name} (${host}:${port}) 超时（${timeout}s），请检查日志"
  return 1
}

start_service() {
  local module="$1"
  local xms="$2"
  local xmx="$3"
  local metaspace="$4"
  local port="$5"

  local pid_file="${PID_DIR}/${module}.pid"
  if [[ -f "${pid_file}" ]] && kill -0 "$(cat "${pid_file}")" >/dev/null 2>&1; then
    echo "[SKIP] ${module} 已在运行 (PID=$(cat "${pid_file}"))"
    return 0
  fi

  local jar
  jar="$(find_jar "${module}")"
  if [[ -z "${jar}" ]]; then
    echo "[ERR]  找不到 ${module} 的可执行 jar，请先执行 mvn clean package -DskipTests"
    exit 1
  fi

  echo "[START] 启动 ${module} (port=${port}, Xms=${xms}, Xmx=${xmx}, Metaspace=${metaspace})..."
  nohup "${JAVA_BIN}" \
    "-Xms${xms}" "-Xmx${xmx}" "-XX:MaxMetaspaceSize=${metaspace}" \
    "${COMMON_JVM_OPTS[@]}" \
    -jar "${jar}" \
    > "${LOG_DIR}/${module}.log" 2>&1 &

  echo $! > "${pid_file}"
  wait_port "${module}" "127.0.0.1" "${port}" 60
}

# Step 0: 确认 Nacos 已就绪
NACOS_HOST="${NACOS_ADDR%%:*}"
NACOS_PORT="${NACOS_ADDR##*:}"
wait_port "Nacos" "${NACOS_HOST:-127.0.0.1}" "${NACOS_PORT:-8848}" 30

# Step 1: 启动底层核心业务服务
start_service "AuthModule"     "128m" "256m" "128m" 8103
start_service "UserModule"     "128m" "256m" "128m" 8101
start_service "PracticeModule" "256m" "512m" "160m" 8102

# Step 2: 启动 AI 中枢与统一网关
start_service "AIModule"       "256m" "512m" "160m" 8105
start_service "GatewayModule"  "128m" "256m" "128m" 8100

echo ""
echo "============================================================"
echo " 全部 5 个核心微服务已启动完成！（未启动独立的 LoggingModule）"
echo " 日志目录: ${LOG_DIR}"
echo " 网关入口: http://127.0.0.1:8100"
echo "============================================================"
