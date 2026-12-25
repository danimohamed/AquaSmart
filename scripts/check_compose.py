"""Exercise a full local Compose round trip with the KIT demo. Requires httpx."""
from pathlib import Path
import time
import httpx

root = Path(__file__).resolve().parents[1]
env = dict(line.split("=", 1) for line in (root / "infrastructure/.env").read_text(encoding="utf-8-sig").splitlines()
           if "=" in line and not line.startswith("#"))
c = httpx.Client(base_url="http://127.0.0.1:8080", timeout=600, trust_env=False)


def login(admin):
    prefix = "AQUASMART_API_" + ("ADMIN_" if admin else "")
    name = env.get(prefix + "USER", "operator" if admin else "viewer")
    result = c.post("/auth/api/auth/login", json={"username": name, "password": env[prefix+"PASSWORD"]})
    result.raise_for_status()
    print(name, result.json()["roles"])
    c.headers["Authorization"] = "Bearer " + result.json()["token"]


def get(path):
    return c.get(path).raise_for_status().json()


def send(path, **params):
    result = c.post(path, **params)
    if not result.is_success:
        print(path, result.status_code, result.text[:300])
    return result.raise_for_status().json()


assert c.get("/activity/api/activity").status_code == 401
login(False)
assert c.get("/measurement/api/datasets").is_success
login(True)
name = "Hourly Water Demand of a Mixed District (KIT / Siemens AG)"
if not any(d["name"] == name for d in get("/measurement/api/datasets")):
    import subprocess
    import io
    subprocess.run(["docker","compose","exec","-T","ai-inference","python","-m","scripts.export_reference_csv",
                    "--dataset","instructor","--out","/tmp/kit"], check=True)
    csv = subprocess.check_output(["docker","compose","exec","-T","ai-inference","cat","/tmp/kit/instructor_export.csv"])
    with io.BytesIO(csv) as file:
        send("/measurement/api/data/import", files={"file": ("instructor.csv", file, "text/csv")},
             data={"datasetName": name, "datasetKind": "WATER_CONSUMPTION", "targetVariable": "Consumption",
                   "unit": "m3/h", "frequency": "PT1H", "source": "https://doi.org/10.5281/zenodo.11045013"})
dataset = next(d for d in get("/measurement/api/datasets") if d["name"] == name)
target = next(s for s in dataset["series"] if s["target"])
print("KIT", target["observationCount"], "models", len(get("/forecast/api/models")))
sid = target["id"]
payload = {"seriesId": sid, "model": "TCN", "sequenceLength": 48, "inputSource": "SERIES",
           "horizon": 1, "beforeTimestamp": "2021-04-01T10:00:00Z"}
login(False)
assert c.post("/forecast/api/predictions", json=payload).status_code == 403
login(True)
rules = get("/alert/api/alerts/rules")
if isinstance(rules, dict):
    rules = rules["content"]
if not any(r["seriesId"] == sid and r["metric"] == "FORECAST" for r in rules):
    send("/alert/api/alerts/rules", json={"seriesId": sid, "datasetKind": "WATER_CONSUMPTION",
         "seriesLabel": "KIT demand", "metric": "FORECAST", "eventSource": "FORECAST",
         "upperWarning": 3500, "upperCritical": 3800, "sustainedPoints": 1, "unit": "m3/h", "enabled": True})
prediction = send("/forecast/api/predictions", json=payload)
pid = prediction["id"]
assert prediction["status"] == "COMPLETED"
print("forecast", pid, str(get("/forecast/api/predictions/"+pid+"/comparison"))[:460])
for _ in range(40):
    events = get("/activity/api/activity")
    if any(e["predictionId"] == pid for e in events) and get("/alert/api/alerts")["totalElements"] > 0:
        print("PASS: protected APIs, KIT, forecast, activity and alert")
        break
    time.sleep(1)
else:
    raise RuntimeError("Missing event or alert")
