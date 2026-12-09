"""Run the compiled V2 live stream with controlled captures and remaps (no handset)."""
from pathlib import Path
import os, subprocess, sys, tempfile
root=Path(__file__).resolve().parents[1]
production=root/'app/build/tmp/kotlin-classes/githubDebug'
stdlib=list((Path(os.environ['GRADLE_BIN']).resolve().parent.parent/'lib').glob('kotlin-stdlib-*.jar'))
assert production.is_dir() and len(stdlib)==1
shared=root/'tools/outgoing-prefetch-tests'
with tempfile.TemporaryDirectory(prefix='live-incoming-') as tmp:
    classes=Path(tmp)/'classes';classes.mkdir()
    cp=os.pathsep.join(map(str,[classes,production,stdlib[0]]))
    sources=list((root/'tools/live-incoming-tests').rglob('*.java'))
    sources += [shared/f for f in ['android/os/SystemClock.java','android/os/Bundle.java','android/app/KeyguardManager.java','android/view/Display.java',
        'android/hardware/display/DisplayManager.java','android/graphics/Point.java',
        'android/graphics/Bitmap.java','org/duofold/live/B8PanelGeometry.java',
        'org/duofold/live/PanelIdentity.java']]
    sources += [root/'app/src/main/java/org/duofold/live'/(f+'.java') for f in ['B8RasterGeometry','LiveIncomingStreamPolicy','LiveV2SourcePolicy','GlassFramePolicy','RenderQuality','PanelIdentityPolicy','B8SnapshotPolicy']]
    android_api=Path(os.environ['ANDROID_HOME'])/'platforms/android-36/android.jar'
    subprocess.run(['javac','-cp',cp+os.pathsep+str(android_api),'-d',str(classes),*map(str,sources)],check=True)
    subprocess.run(['java','-cp',cp,'org.duofold.live.B8LiveIncomingTest'],check=True,timeout=20)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2OutgoingTest'],check=True,timeout=20)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2PrimaryCaptureTest'],check=True,timeout=20)
    # Earlier tests inject a fake physical identity. Exercise the real snapshot
    # gate separately with the mixed-geometry rows from alpha.22.
    subprocess.run(['javac','-cp',cp,'-d',str(classes),
                    str(root/'tools/live-v2-startup-tests/android/graphics/Canvas.java'),
                    str(root/'tools/live-v2-startup-tests/android/graphics/Paint.java'),
                    str(root/'tools/home-frame-tests/android/graphics/Rect.java'),
                    str(root/'tools/b8-buffer-tests/android/graphics/PorterDuff.java'),
                    str(root/'app/src/main/java/org/duofold/live/PanelIdentity.java'),
                    str(root/'tools/live-v2-panel-tests/LiveV2PanelMappingTest.java'),
                    str(root/'tools/live-v2-panel-tests/LiveV2OwnPanelTest.java')],check=True)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2PanelMappingTest'],check=True,timeout=20)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2OwnPanelTest'],check=True,timeout=20)
    # Run the compiled one-buffer presenter with separate app display, shell
    # sample, UI queue and compositor. Keep these doubles local to this JVM.
    startup = list((root / 'tools/live-v2-startup-tests').rglob('*.java'))
    startup += [root / 'tools/b8-buffer-tests/android/graphics' / (name + '.java')
                for name in ('Rect', 'PorterDuff')]
    b8_android = root / 'tools/b8-buffer-tests/android'
    startup += [b8_android / 'hardware' / (name + '.java') for name in ('HardwareBuffer', 'SyncFence', 'DataSpace')]
    startup += [b8_android / 'graphics' / (name + '.java') for name in ('ColorSpace', 'RecordingCanvas')]
    startup.append(shared / 'android/os/Looper.java')
    subprocess.run(['javac', '-cp', cp, '-d', str(classes), *map(str, startup)], check=True)
    events = Path(tmp) / 'startup-events.txt'
    subprocess.run(['java', '-cp', cp, 'org.duofold.live.LiveV2StartupLayerTest', str(events)], check=True, timeout=20)
    subprocess.run([sys.executable, str(root/'tools/check_live_screen_v2.py'), str(events)], check=True, timeout=45)
    subprocess.run([sys.executable, str(root/'tools/check_live_screen_v2.py'), '--direct', str(events)+'.direct'], check=True, timeout=45)
    # Exercise onDraw itself. Source-selection tests alone cannot detect a
    # renderer that draws only when a 31 Hz hinge callback invalidates the View.
    draw_sources=list((root/'tools/live-v2-draw-tests').rglob('*.java'))
    draw_sources += [fake for fake in (root/'tools/b8-power-tests/android/os').glob('*.java')
                     if fake.name in ('Binder.java','IBinder.java')]
    subprocess.run(['javac','-cp',cp,'-d',str(classes),*map(str,draw_sources)],check=True)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2OutgoingDrawTest'],check=True,timeout=20)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2DepartingHostTest'],check=True,timeout=20)
    # Exercise the actual prepared host while its parent retains outgoing bounds.
    # Draw validation remains covered separately by the native mapping/raster tests.
    host_sources=list((root/'tools/live-v2-host-tests').rglob('*.java'))
    subprocess.run(['javac','-cp',cp,'-d',str(classes),*map(str,host_sources)],check=True)
    subprocess.run(['java','-cp',cp,'org.duofold.live.LiveV2PreparedHostTest'],check=True,timeout=20)
