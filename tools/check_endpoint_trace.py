"""Replay real endpoint polling across mode/episode changes with fake Android services."""
from pathlib import Path
import subprocess, tempfile
root = Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory(prefix="duo-endpoint-trace-") as tmp:
    files = list((root/"tools/endpoint-trace-tests").rglob("*.java"))
    files += [root/"app/src/main/java/org/duofold/live"/(n+".java")
              for n in ("DiagnosticWindow", "EndpointPowerTrace", "EndpointTiming", "HandoffTracePolicy")]
    subprocess.run(["javac", "-source", "8", "-target", "8", "-d", tmp, *map(str, files)], check=True)
    subprocess.run(["java", "-cp", tmp, "org.duofold.live.EndpointPowerTraceTest"], check=True)
