"""Generate missing local secrets once. Do not commit infrastructure/.env."""
import base64
import secrets
from pathlib import Path

target = Path(__file__).resolve().parents[1] / "infrastructure/.env"
existing = target.read_text(encoding="utf-8-sig") if target.exists() else ""
names = {line.partition("=")[0] for line in existing.splitlines() if "=" in line}
with target.open("a", encoding="utf-8") as out:
    for name in ("JENKINS_LOCAL_PASSWORD", "POSTGRES_PASSWORD", "AQUASMART_API_PASSWORD", "AQUASMART_API_ADMIN_PASSWORD",
                 "RABBIT_PASSWORD", "AQUASMART_JWT_SECRET"):
        if name not in names:
            value = base64.b64encode(secrets.token_bytes(32)).decode() if name == "AQUASMART_JWT_SECRET" else secrets.token_hex(16)
            out.write(f"\n{name}={value}\n")
