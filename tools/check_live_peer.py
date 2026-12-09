"""Exercise V3's actual transfer, power and task APIs against the existing fake Android platform."""
from pathlib import Path
import subprocess
import tempfile

tools = Path(__file__).resolve().parent
src = tools.parent / "app/src/main/java/org/duofold/live"
power = tools / "b8-power-tests"
tasks = tools / "b8-task-tests"
sources = list((power / "android").rglob("*.java"))
sources += list((tasks / "android/app").glob("*.java"))
sources += [
    power / "FrameworkServices.java",
    tasks / "android/content/ComponentName.java",
    tools / "b8-live-tests/android/os/SystemClock.java",
    tools / "outgoing-prefetch-tests/android/os/Bundle.java",
    tools / "live-peer-tests/LivePeerHandoffTest.java",
    src / "DiagnosticWindow.java",
    src / "MultiWindowTasks.java",
]
sources += [src / "experimental/b8" / (name + ".java") for name in (
    "LivePeerHandoff", "LiveB8Power", "LiveB8Task", "TaskGuard",
    "TaskLayoutPolicy", "OutgoingCaptureSource", "ExperimentConfig",
)]
with tempfile.TemporaryDirectory() as out:
    subprocess.run(["javac", "-d", out, *map(str, sources)], check=True)
    subprocess.run(["java", "-cp", out, "org.duofold.live.experimental.b8.LivePeerHandoffTest"], check=True)
