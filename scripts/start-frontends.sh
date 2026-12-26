#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
LOG_DIR="$ROOT_DIR/.runtime-logs"
PID_DIR="$ROOT_DIR/.runtime-pids"
mkdir -p "$LOG_DIR" "$PID_DIR"
unset DASHSCOPE_API_KEY LLM_API_KEY EMBEDDING_API_KEY

start_front() {
  local name="$1"
  local port="$2"
  local dir="$ROOT_DIR/frontend/$name"
  local pid_file="$PID_DIR/$name.pid"
  if [ -f "$pid_file" ] && kill -0 "$(cat "$pid_file")" 2>/dev/null; then
    echo "[SKIP] $name already running (PID $(cat "$pid_file"))"
    return 0
  fi
  local vite_bin="$dir/node_modules/.bin/vite"
  if [ -x "$vite_bin" ] && command -v python3 >/dev/null 2>&1; then
    python3 - "$dir" "$vite_bin" "$port" "$LOG_DIR/$name.log" "$pid_file" <<'PY'
import os, subprocess, sys
cwd, vite_bin, port, log_path, pid_file = sys.argv[1:6]
env = os.environ.copy()
env["CI"] = "true"
with open(log_path, "wb") as logf:
    proc = subprocess.Popen(
        [vite_bin, "--host", "127.0.0.1", "--port", str(port), "--strictPort"],
        cwd=cwd,
        env=env,
        stdin=subprocess.DEVNULL,
        stdout=logf,
        stderr=subprocess.STDOUT,
        start_new_session=True,
        close_fds=True,
    )
with open(pid_file, "w", encoding="utf-8") as pf:
    pf.write(str(proc.pid) + "\n")
PY
  elif [ -x "$vite_bin" ]; then
    (
      cd "$dir"
      CI=true nohup "$vite_bin" --host 127.0.0.1 --port "$port" --strictPort < /dev/null > "$LOG_DIR/$name.log" 2>&1 &
      echo $! > "$pid_file"
    )
  else
    CI=true nohup npm --prefix "$dir" run dev -- --host 127.0.0.1 --port "$port" --strictPort < /dev/null > "$LOG_DIR/$name.log" 2>&1 &
    echo $! > "$pid_file"
  fi
  echo "[START] $name on http://127.0.0.1:$port (PID $(cat "$pid_file"))"
}

start_front "recruiter-web" 5173
start_front "candidate-web" 5174
start_front "admin-web" 5175

if command -v python3 >/dev/null 2>&1; then
  python3 "$ROOT_DIR/scripts/wait-ready.py" recruiter-web candidate-web admin-web
fi
