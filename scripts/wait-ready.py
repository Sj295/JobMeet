"""Check the local development processes before handing control back to the shell."""
import os
from pathlib import Path
import socket
import sys
import time


root = Path(__file__).resolve().parents[1]
ports = {
    "ai-service": 8200,
    "recruit-gateway": 8080,
    "recruit-bff": 8081,
    "recruiter-web": 5173,
    "candidate-web": 5174,
    "admin-web": 5175,
}
for port, service in enumerate(
    "user company job resume application interview jobfair notification analytics".split(), 8101
):
    ports[f"recruit-{service}-service"] = port

pending = set(sys.argv[1:])
deadline = time.monotonic() + 90
while pending:
    for name in list(pending):
        pid = int((root / ".runtime-pids" / f"{name}.pid").read_text())
        try:
            os.kill(pid, 0)
        except ProcessLookupError:
            raise SystemExit(f"{name} 启动失败，请查看 .runtime-logs/{name}.log")
        host = "127.0.0.1"
        if name == "ai-service":
            host = os.getenv("AI_HOST") or host
        elif not name.endswith("-web"):
            host = os.getenv("SERVER_ADDRESS") or host
        try:
            with socket.create_connection((host, ports[name]), timeout=0.3):
                pending.remove(name)
        except OSError:
            pass
    if pending:
        if time.monotonic() > deadline:
            raise SystemExit(f"等待服务监听端口超时：{', '.join(sorted(pending))}，请查看 .runtime-logs/")
        time.sleep(0.3)
