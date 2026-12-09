"""Exercise production Live V2 handoff and ON leases with a deterministic Android platform."""
from pathlib import Path
import subprocess
import tempfile
import sys

root = Path(__file__).resolve().parents[1]
java = root / 'app/src/main/java/org/duofold/live'
tools = root / 'tools'
fake_power = tools / 'b8-power-tests'
sources = list((tools / 'live-screen-v2-tests').rglob('*.java'))
sources += list((fake_power / 'android').rglob('*.java'))
sources += [fake_power / 'FrameworkServices.java']
sources += [tools / 'endpoint-trace-tests/android/os' / (name + '.java')
            for name in ['Handler', 'HandlerThread', 'Looper', 'ServiceManager']]
sources += [tools / 'b8-live-tests/android/os' / (name + '.java') for name in ['SystemClock', 'Process']]
sources += [java / (name + '.java') for name in ['CoverHandoff', 'ClosureDeviceState', 'PhysicalHingeGate', 'ClosedHingeGate', 'OpenHingeGate', 'DirectHandoffPolicy',
            'HandoffPolicy', 'LiveV2SourcePolicy', 'HandoffSettings', 'DeviceCompatibility', 'FoldThreshold',
            'ClosingPrewarmPolicy', 'ClosingReleaseDelay', 'ContinuityProbePolicy', 'StaleHandoffGrace', 'HandoffBaseline']]
sources += [java / 'experimental/b8' / (name + '.java') for name in ['LiveScreenV2Power', 'LiveB8Power']]
with tempfile.TemporaryDirectory(prefix='live-screen-v2-') as classes:
    subprocess.run(['javac', '-d', classes, *map(str, sources)], check=True)
    subprocess.run(['java', '-cp', classes, 'org.duofold.live.LiveScreenV2HandoffTest', *sys.argv[1:]], check=True, timeout=20)

if len(sys.argv) > 1:
    sys.exit(0)

with tempfile.TemporaryDirectory(prefix='live-v2-window-') as classes:
    sources = list((tools / 'b8-task-tests').rglob('*.java'))
    sources += list((tools / 'live-v2-window-tests').rglob('*.java'))
    sources += [java / (name + '.java') for name in ['LiveV2WindowReadiness', 'HomeWindowEvidence',
                'EndpointWindowState', 'MultiWindowTasks', 'DiagnosticWindow']]
    sources += [java / 'experimental/b8' / (name + '.java') for name in ['OutgoingCaptureSource',
                'LiveB8Task', 'TaskGuard', 'TaskLayoutPolicy']]
    subprocess.run(['javac', '-d', classes, *map(str, sources)], check=True)
    subprocess.run(['java', '-cp', classes, 'org.duofold.live.LiveV2WindowReadinessTest'], check=True, timeout=20)
