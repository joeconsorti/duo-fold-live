"""Run the compiled production early-capture owner against deterministic fake Android APIs."""
from pathlib import Path
import os, subprocess, tempfile
root=Path(__file__).resolve().parents[1]
production=root/'app/build/tmp/kotlin-classes/githubDebug'
assert production.is_dir(), 'Compile githubDebug Kotlin first'
stdlib=list((Path(os.environ['GRADLE_BIN']).resolve().parent.parent/'lib').glob('kotlin-stdlib-*.jar'))
assert len(stdlib)==1
with tempfile.TemporaryDirectory(prefix='outgoing-prefetch-') as tmp:
    classes=Path(tmp)/'classes';classes.mkdir()
    cp=os.pathsep.join(map(str,[classes,production,stdlib[0]]))
    sources=list((root/'tools/outgoing-prefetch-tests').rglob('*.java'))
    sources += [root/'app/src/main/java/org/duofold/live'/f'{name}.java' for name in
                ['RenderQuality','OutgoingPrefetchPolicy','ClosedHingeGate','OpenHingeGate','FoldThreshold','PanelIdentityPolicy','HomeContentPolicy']]
    subprocess.run(['javac','-cp',cp,'-d',str(classes),*map(str,sources)],check=True)
    subprocess.run(['java','-cp',cp,'org.duofold.live.OutgoingPrefetchTest'],check=True,timeout=20)
