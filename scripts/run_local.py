"""Run the AquaSmart development stack on loopback. Stop it with Ctrl+C."""

import argparse
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import time
from contextlib import ExitStack

import httpx


ROOT = Path(__file__).resolve().parents[1]
HOME = Path(os.getenv("LOCALAPPDATA", Path.home() / ".local/share")) / "AquaSmart/demo"
HOST = "127.0.0.1"
DB, AI, WEB = 55433, 8010, 5173
SERVICES = {"auth": 8084, "measurement": 8081, "alert": 8083, "forecast": 8082}


def url(port):
    return f"http://{HOST}:{port}"


def start_database(stack):
    data, password = HOME / "pgdata", HOME / "pgpass"
    if not data.exists():
        if not password.exists():
            with open(password, "x", opener=lambda p, flags: os.open(p, flags, 0o600)) as f:
                f.write(secrets.token_hex(24))
        subprocess.run(["initdb", "-D", data, "-U", "aquasmart", f"--pwfile={password}",
                        "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C"], check=True)
    secret = password.read_text().strip()
    ctl = ["pg_ctl", "-D", data, "-w"]
    subprocess.run([*ctl, "-l", HOME / "postgres.log", "-o",
                    f"-p {DB} -c listen_addresses={HOST}", "start"], check=True)
    stack.callback(subprocess.run, [*ctl, "-m", "fast", "stop"], check=True)
    args = ["-h", HOST, "-p", str(DB), "-U", "aquasmart"]
    env = dict(os.environ, PGPASSWORD=secret)
    exists = subprocess.check_output(
        ["psql", *args, "-d", "postgres", "-Atc", "SELECT 1 FROM pg_database WHERE datname='aquasmart'"],
        env=env, text=True)
    if not exists.strip():
        subprocess.run(["createdb", *args, "aquasmart"], env=env, check=True)
    return secret


def stop(process):
    if process.poll() is None:
        # Windows launchers (notably venv and Oracle javapath) can fork a child
        # that owns the port. End only the tree started by this launcher.
        if os.name == "nt":
            subprocess.run(["taskkill", "/PID", str(process.pid), "/T", "/F"],
                           stdout=subprocess.DEVNULL, check=False)
        else:
            process.terminate()
        try:
            process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            process.kill()
            process.wait()


def launch(stack, name, args, cwd, env, probe):
    log = HOME / f"{name}.log"
    print(f"Starting {name} ...", flush=True)
    with log.open("w") as output:
        process = subprocess.Popen(args, cwd=cwd, env=env, stdout=output, stderr=subprocess.STDOUT)
    stack.callback(stop, process)
    with httpx.Client(trust_env=False, timeout=2) as client:
        for _ in range(120):
            if process.poll() is not None:
                break
            try:
                if client.get(probe).is_success:
                    return process
            except httpx.HTTPError:
                pass
            time.sleep(0.5)
    raise RuntimeError(f"{name} did not start. See {log}")


def import_kit(operator):
    name = "Hourly Water Demand of a Mixed District (KIT / Siemens AG)"
    with httpx.Client(base_url=url(SERVICES["measurement"]), auth=("operator", operator),
                      trust_env=False, timeout=300) as client:
        datasets = client.get("/api/datasets").raise_for_status().json()
        if any(item["name"] == name for item in datasets):
            return
        print("Importing KIT water demand ...", flush=True)
        subprocess.run([sys.executable, "-m", "scripts.export_reference_csv", "--dataset",
                        "instructor", "--out", "exports"], cwd=ROOT / "ai-inference", check=True)
        with (ROOT / "ai-inference/exports/instructor_export.csv").open("rb") as csv:
            client.post("/api/data/import", files={"file": ("instructor.csv", csv, "text/csv")},
                        data={"datasetName": name, "datasetKind": "WATER_CONSUMPTION",
                              "targetVariable": "Consumption", "unit": "m3/h", "frequency": "PT1H",
                              "source": "https://doi.org/10.5281/zenodo.11045013"}).raise_for_status()


def start(stack, kit):
    for cmd in ("java", "node", "initdb", "pg_ctl", "psql", "createdb"):
        if not shutil.which(cmd):
            raise SystemExit(f"Add {cmd} to PATH before starting AquaSmart.")
    jars = {name: ROOT / f"{name}-service/target/{name}-service-local.jar" for name in SERVICES}
    if not all(jar.is_file() for jar in jars.values()):
        raise SystemExit("Build the services with mvn -f backend/pom.xml package first.")
    if not (ROOT / "frontend/node_modules/vite/bin/vite.js").is_file():
        raise SystemExit("Install frontend dependencies with npm --prefix frontend ci first.")
    for port in (DB, AI, WEB, *SERVICES.values()):
        with socket.socket() as sock:
            try:
                sock.bind((HOST, port))
            except OSError:
                raise SystemExit(f"Port {port} is busy. Check for a running instance of AquaSmart.")
    HOME.mkdir(parents=True, exist_ok=True, mode=0o700)
    password = start_database(stack)
    operator = secrets.token_hex(16)
    (HOME / "local-operator.txt").write_text(operator)
    print(f"Login: operator | Password file: {HOME / 'local-operator.txt'}")
    import base64
    services = {f"{name.upper()}_SERVICE_URL": url(port) for name, port in SERVICES.items()}
    java = dict(os.environ, **services, AQUASMART_JWT_SECRET=base64.b64encode(secrets.token_bytes(32)).decode(), MANAGEMENT_HEALTH_RABBIT_ENABLED="false", SERVER_ADDRESS=HOST, AI_INFERENCE_URL=url(AI),
                SPRING_DATASOURCE_URL=f"jdbc:postgresql://{HOST}:{DB}/aquasmart",
                SPRING_DATASOURCE_USERNAME="aquasmart", SPRING_DATASOURCE_PASSWORD=password,
                AQUASMART_API_USER="viewer", AQUASMART_API_PASSWORD=secrets.token_hex(24),
                AQUASMART_API_ADMIN_USER="operator", AQUASMART_API_ADMIN_PASSWORD=operator,
                FORECAST_REGISTRY_IMPORT="true", ALERT_NOTIFIER_WEBHOOK_URL="")
    processes = [launch(stack, "inference", [sys.executable, "-m", "uvicorn",
                        "aquasmart_inference.main:app", "--host", HOST, "--port", str(AI)],
                        ROOT / "ai-inference", os.environ, url(AI) + "/health")]
    for name, port in SERVICES.items():
        processes.append(launch(stack, name, ["java", "-jar", jars[name]], ROOT,
                                dict(java, SERVER_PORT=str(port)), url(port) + "/actuator/health"))
    if kit:
        import_kit(operator)
    web = dict(os.environ, **services)
    processes.append(launch(stack, "frontend", ["node", "node_modules/vite/bin/vite.js",
                            "--host", HOST, "--port", str(WEB), "--strictPort"],
                            ROOT / "frontend", web, url(WEB)))
    print(f"Open {url(WEB)}   |   Ctrl+C to stop   |   Logs in {HOME}", flush=True)
    return processes


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kit", action="store_true", help="Load the KIT dataset once.")
    parser.add_argument("--stop", action="store_true", help="Stop the local stack from another terminal.")
    args = parser.parse_args()
    stop_request = HOME / "stop.request"
    if args.stop:
        if (HOME / "pgdata/postmaster.pid").is_file():
            stop_request.touch()
            print("Requested local shutdown.")
        else:
            print("No local stack is running.")
        sys.exit()
    try:
        with ExitStack() as stack:
            children = start(stack, args.kit)
            while not stop_request.exists():
                if any(child.poll() is not None for child in children):
                    raise SystemExit(f"A service stopped. Check the logs in {HOME}.")
                time.sleep(1)
            stop_request.unlink()
    except KeyboardInterrupt:
        pass
