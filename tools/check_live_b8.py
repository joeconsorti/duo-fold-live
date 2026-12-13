"""Execute the real live controller against a deterministic fake Android platform."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[1]
source=root/'app/src/main/java/org/duofold/live/experimental/b8'
# Architectural regression: the production shield must never create a mirror graph,
# even if a future change keeps it hidden beneath screenshot buffers.
bridge=(source/'LiveB8Bridge.java').read_text()
for forbidden in ('mirrorDisplay', 'mirrorSurface', 'LiveWindowBridge', 'ScreenshotOnlyBridge'):
 assert forbidden not in bridge, f'Unsafe mirror backend restored: {forbidden}'

with tempfile.TemporaryDirectory(prefix='live-b8-test-') as tmp:
 classes=Path(tmp)/'classes'; reports=Path(tmp)/'reports';classes.mkdir();reports.mkdir()
 files=list((root/'tools/b8-live-tests').rglob('*.java'))+[source/'LiveB8Controller.java',source/'LiveB8TickScheduler.java',source/'LiveB8Policy.java',source/'LiveB8EndpointCheck.java']+[source.parent.parent/(name+'.java') for name in ['ClosingReleaseDelay','HingePausePolicy','V2Settle','B8PauseAnimation','FoldThreshold','ClosedHingeGate','OpenHingeGate','PhysicalHingeGate']]
 files += [root/'tools/b8-scene-tests'/name for name in ['android/view/SurfaceControl.java','android/graphics/Rect.java','android/annotation/TargetApi.java']]
 files += [source/'SceneMapping.java',source/'LiveB8IdleBlack.java']
 files.append(source.parent.parent/'DiagnosticWindow.java')
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8ControllerTest',str(reports)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveIncomingControllerTest',str(reports)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.EndpointJitterReplayTest',str(reports)],check=True)
with tempfile.TemporaryDirectory(prefix='live-b8-cleanup-') as tmp:
 classes=Path(tmp)/'classes';reports=Path(tmp)/'reports';classes.mkdir();reports.mkdir()
 files=list((root/'tools/b8-cleanup-tests').rglob('*.java'))+[source/(name+'.java') for name in ['LiveB8Bridge','BridgePlan','CaptureCompletion','DisplayCaptureApi']]+[source.parent.parent/(name+'.java') for name in ['DarkFrameEvidence','PanelIdentityPolicy']]
 files.append(source.parent.parent/'DiagnosticWindow.java')
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8BridgeCleanupTest',str(reports)],check=True)
with tempfile.TemporaryDirectory(prefix='live-b8-brightness-') as tmp:
 classes=Path(tmp)/'classes';reports=Path(tmp)/'reports';classes.mkdir();reports.mkdir()
 files=list((root/'tools/b8-brightness-tests').rglob('*.java'))+[source/(name+'.java') for name in ['LiveB8Brightness','BrightnessSamples','BrightnessLogSource']]
 files.append(source.parent.parent/'DiagnosticWindow.java')
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8BrightnessTest',str(reports)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.BrightnessLogSourceTest',str(reports)],check=True)
with tempfile.TemporaryDirectory(prefix='live-b8-brightness-refresh-') as tmp:
 classes=Path(tmp)/'classes';reports=Path(tmp)/'reports';classes.mkdir();reports.mkdir()
 files=list((root/'tools/b8-brightness-refresh-tests').rglob('*.java'))+[source/(name+'.java') for name in ['LiveB8BrightnessRefresh','BrightnessSamples']]+[root/'tools/b8-brightness-tests/android/os/SystemClock.java']
 files.append(source.parent.parent/'DiagnosticWindow.java')
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8BrightnessRefreshTest',str(reports)],check=True)
with tempfile.TemporaryDirectory(prefix='live-b8-scene-') as tmp:
 classes=Path(tmp)/'classes';classes.mkdir()
 files=list((root/'tools/b8-scene-tests').rglob('*.java'))+list((root/'tools/b8-opening-tests').glob('*.java'))+[source/(name+'.java') for name in ['LiveB8Scene','SceneMapping','LiveB8IdleBlack']]
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8SceneTest'],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8OpeningSceneTest'],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8IdleBlackTest'],check=True)

with tempfile.TemporaryDirectory(prefix='live-b8-tasks-') as tmp:
 classes=Path(tmp)/'classes';reports=Path(tmp)/'reports';classes.mkdir();reports.mkdir()
 files=list((root/'tools/b8-task-tests').rglob('*.java'))+[source/(name+'.java') for name in ['LiveB8Task','TaskGuard','TaskLayoutPolicy','OutgoingCaptureSource']]+[source.parent.parent/'MultiWindowTasks.java']
 files.append(source.parent.parent/'DiagnosticWindow.java')
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8TaskTest',str(reports)],check=True)

with tempfile.TemporaryDirectory(prefix='live-b8-power-') as tmp:
 classes=Path(tmp)/'classes';classes.mkdir()
 files=list((root/'tools/b8-power-tests').rglob('*.java'))+[source/'LiveB8Power.java']
 subprocess.run(['javac','-source','8','-target','8','-d',str(classes),*map(str,files)],check=True)
 subprocess.run(['java','-cp',str(classes),'org.duofold.live.experimental.b8.LiveB8PowerTest'],check=True)
