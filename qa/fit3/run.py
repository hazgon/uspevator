"""Run Android timer/remote-command transitions on the JVM and compare Repeat to the web core."""
import argparse
import hashlib
import os
from zipfile import ZipFile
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
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--hap', type=Path, help='compiled watch HAP')
parser.add_argument('--assistant', type=Path, help='personal Assistant source directory')
parser.add_argument('--signed-hap', type=Path, help='signed Uspеvator HAP for checking the signer in the bridge')
args = parser.parse_args()
if any((args.hap, args.assistant, args.signed_hap)) and not all((args.hap, args.assistant, args.signed_hap)):
    parser.error('pass --hap, --assistant and --signed-hap together')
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

    if args.hap:
        sources.extend([native / 'WatchSession.java'])
        bridge = repo / 'watch_fit3/assistant/src/com/watch/assistant/bridge'
        platform = Path(os.environ.get('PLAT', android / 'sdk/android-35/android.jar'))
        shared = native.parent / 'fit3/BridgeContract.java'
        subprocess.run(['java','-jar',ecj,'-1.8','-proc:none','-nowarn','-classpath',platform,
                        '-d',classes,shared],check=True)
        cp = os.pathsep.join(map(str, (classes, jar)))
        subprocess.run(['java','-jar',ecj,'-17','-proc:none','-nowarn','-classpath',cp,'-d',classes,
                        here/'pair', *sources, bridge/'PlanWire.java', bridge/'WatchPeer.java', bridge/'WatchCertificate.java',
                        args.assistant/'src/com/watch/assistant/bridge/HuaweiProtocol.java',
                        *[args.assistant/'src/com/wlaz'/f for f in ('P7b.java','HapSigner.java','Der.java','MiniJson.java')]],check=True)
        with ZipFile(args.hap) as package:
            for name in ('app','pages/index/index','pages/plan/plan'):
                (work/(name.split('/')[-1]+'.js')).write_bytes(package.read('assets/js/default/'+name+'.js'))
        subprocess.run(['node',here/'pair.cjs',cp,work,args.signed_hap.resolve()],check=True)
