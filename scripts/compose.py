"""Build host artifacts and start the isolated AquaSmart Compose environment."""
import argparse
from pathlib import Path
import os
import subprocess

root = Path(__file__).resolve().parents[1]
os.chdir(root)
parser = argparse.ArgumentParser()
parser.add_argument("--ci", action="store_true", help="Include the local Jenkins controller")
parser.add_argument("--stop", action="store_true")
args = parser.parse_args()

def run(*command):
    subprocess.run(command, check=True)

import configure  # initialise missing local settings before Compose parses the file
compose = ["docker", "compose", "--profile", "ci"] if args.ci or args.stop else ["docker", "compose"]
if args.stop:
    run(*compose, "down")
else:
    run("mvn.cmd" if os.name == "nt" else "mvn", "-B", "-ntp", "-f", "backend/pom.xml", "package", "-DskipTests")
    npm = "npm.cmd" if os.name == "nt" else "npm"
    run(npm, "--prefix", "frontend", "ci")
    run(npm, "--prefix", "frontend", "run", "build")
    run(*compose, "up", "-d", "--build", "--wait", "--wait-timeout", "420")
    print("AquaSmart: http://127.0.0.1:8080  |  accounts: infrastructure/.env")
