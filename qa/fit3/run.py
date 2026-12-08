"""Run Android timer/remote-command transitions on the JVM and compare Repeat to the web core."""
import hashlib
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
import urllib.request

here = Path(__file__).resolve().parent
repo = here.parent.parent
android = repo / 'android_uspevator'
native = android / 'app/src/ru/uspevator/app'
ecj = android / 'tooling/ecj.jar'
if not ecj.is_file():
    raise SystemExit('Install ECJ as described in BUILD.md.')
url = 'https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar'
with TemporaryDirectory() as location:
    work = Path(location)
    jar = work / 'json.jar'
    urllib.request.urlretrieve(url, jar)
    if hashlib.sha256(jar.read_bytes()).hexdigest() != '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed':
        raise ValueError('Unexpected JSON library digest')
    classes = work / 'classes'
    classes.mkdir()
    sources = [native / name for name in ('PlanState.java', 'PlanStore.java', 'WatchProtocol.java')]
    subprocess.run(['java','-jar',ecj,'-17','-proc:none','-nowarn','-classpath',jar,'-d',classes,here / 'src',*sources],check=True)
    subprocess.run(['node',here / 'fixture.cjs','write',work],check=True)
    subprocess.run(['java','-classpath',f'{classes}:{jar}','ru.uspevator.app.Probe',
                    work/'input.json',work/'done.json',work/'repeat.json'],check=True)
    subprocess.run(['node',here / 'fixture.cjs','verify',work],check=True)
