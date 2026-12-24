"""Prepare local credentials once. Existing configuration is never overwritten."""
from pathlib import Path
import os
import secrets

root = Path(__file__).resolve().parents[1]
template = (root / ".env.example").read_text()
password = os.environ.get("MYSQL_PASSWORD") or secrets.token_hex(20)
values = {
    "MYSQL_PASSWORD": password,
    "JWT_SECRET": secrets.token_hex(32),
    "INTERNAL_CALLBACK_TOKEN": secrets.token_hex(32),
    "MINIO_SECRET_KEY": secrets.token_hex(20),
    "MONGO_URI": f"mongodb://recruit:{password}@127.0.0.1:27017/recruit_ai?authSource=admin",
}
try:
    fd = os.open(root / ".env", os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
except FileExistsError:
    raise SystemExit(".env 已存在，保留原配置。")
with os.fdopen(fd, "w") as file:
    for line in template.splitlines():
        key = line.partition("=")[0]
        print(f"{key}={values[key]}" if key in values else line, file=file)
