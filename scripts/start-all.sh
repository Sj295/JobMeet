#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
LOG_DIR="$ROOT_DIR/.runtime-logs"
PID_DIR="$ROOT_DIR/.runtime-pids"
mkdir -p "$LOG_DIR" "$PID_DIR"

# 可选加载 .env（不打印任何敏感值，且不覆盖环境中已存在的非空变量，也不以空值覆盖已有变量）
if [ -f "$ROOT_DIR/.env" ]; then
  while IFS= read -r line || [ -n "$line" ]; do
    line="${line%$'\r'}"
    case "$line" in
      ''|'#'*) continue ;;
    esac
    if [[ "$line" == *=* ]]; then
      key="${line%%=*}"
      val="${line#*=}"
      key="${key#"${key%%[![:space:]]*}"}"
      key="${key%"${key##*[![:space:]]}"}"
      if [[ "$key" =~ ^[A-Za-z_][A-Za-z0-9_]*$ ]] && [ -n "$val" ]; then
        eval "cur=\${$key:-}"
        if [ -z "$cur" ]; then
          export "$key=$val"
        fi
      fi
    fi
  done < "$ROOT_DIR/.env"
fi

# 若从非交互 shell 启动且未传入密钥，尝试从用户登录交互式 zsh 环境中安全继承（不输出值）
if [ -z "${DASHSCOPE_API_KEY:-}" ] && [ -z "${LLM_API_KEY:-}" ] && command -v zsh >/dev/null 2>&1; then
  for _var in DASHSCOPE_API_KEY LLM_API_KEY EMBEDDING_API_KEY LLM_BASE_URL LLM_MODEL EMBEDDING_BASE_URL EMBEDDING_MODEL; do
    eval "_cur=\${$_var:-}"
    if [ -z "$_cur" ]; then
      _inherited="$(zsh -l -i -c "printf '%s' \"\${$_var:-}\"" 2>/dev/null || true)"
      if [ -n "$_inherited" ]; then
        export "$_var=$_inherited"
      fi
    fi
  done
  unset _var _cur _inherited
fi

export NACOS_ENABLED="${NACOS_ENABLED:-false}"
export KAFKA_ENABLED="${KAFKA_ENABLED:-false}"

start_bg() {
  local name="$1"
  shift
  local pid_file="$PID_DIR/$name.pid"
  if [ -f "$pid_file" ] && kill -0 "$(cat "$pid_file")" 2>/dev/null; then
    echo "[SKIP] $name already running (PID $(cat "$pid_file"))"
    return 0
  fi
  if [[ "$name" == recruit-* ]]; then
    # Spring Boot 会延迟读取嵌套依赖，重新打包 target 时不能覆盖运行中的 jar。
    local runtime_jar="$PID_DIR/$name.jar"
    cp "$1" "$runtime_jar.tmp"
    mv -f "$runtime_jar.tmp" "$runtime_jar"
    set -- java -Xms128m -Xmx256m -jar "$runtime_jar"
  fi
  # 独立会话，避免启动终端退出时连带停止服务。
  "$ROOT_DIR/ai-service/.venv/bin/python" - "$pid_file" "$LOG_DIR/$name.log" "$@" <<'PYTHON'
import subprocess
import sys
from pathlib import Path

with open(sys.argv[2], "wb") as log:
    proc = subprocess.Popen(sys.argv[3:], start_new_session=True,
                            stdin=subprocess.DEVNULL, stdout=log, stderr=subprocess.STDOUT)
Path(sys.argv[1]).write_text(f"{proc.pid}\n")
PYTHON
  echo "[START] $name (PID $(cat "$pid_file"))"
}

# 1. 启动 Python AI & 7大智能体服务 (8200)
start_bg "ai-service" "$ROOT_DIR/ai-service/.venv/bin/uvicorn" app.main:app --app-dir "$ROOT_DIR/ai-service" --host "${AI_HOST:-127.0.0.1}" --port 8200
# 模型密钥只交给 AI 服务，Java 服务通过 HTTP 调用。
unset DASHSCOPE_API_KEY LLM_API_KEY EMBEDDING_API_KEY
export SERVER_ADDRESS="${SERVER_ADDRESS:-127.0.0.1}"

# 2. 启动 9 个 Java 业务微服务 + BFF + Gateway
JAVA_SERVICES=(
  "recruit-user-service"
  "recruit-company-service"
  "recruit-job-service"
  "recruit-resume-service"
  "recruit-application-service"
  "recruit-interview-service"
  "recruit-jobfair-service"
  "recruit-notification-service"
  "recruit-analytics-service"
  "recruit-bff"
  "recruit-gateway"
)

for svc in "${JAVA_SERVICES[@]}"; do
  jar="$ROOT_DIR/backend-java/$svc/target/$svc-1.0.0.jar"
  if [ ! -f "$jar" ]; then
    echo "[ERROR] Missing jar: $jar (run 'make java-build' first)"
    exit 1
  fi
  start_bg "$svc" "$jar"
done

"$ROOT_DIR/ai-service/.venv/bin/python" "$ROOT_DIR/scripts/wait-ready.py" ai-service "${JAVA_SERVICES[@]}"
echo "Backend services are listening. Logs: $LOG_DIR"
