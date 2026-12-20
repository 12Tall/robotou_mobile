"""Build portable Windows and macOS bundles from verified Temurin 17 JRE archives on Linux."""
from pathlib import Path
import hashlib
import os
import shutil
import subprocess
import sys
import tarfile
import tempfile
import zipfile

root = Path(__file__).resolve().parent
dist = root / 'build' / 'install' / 'robotou-remote'
out = root / 'build' / 'distributions'
# Eclipse Temurin jdk-17.0.21.1+2, https://github.com/adoptium/temurin17-binaries/releases
hashes = {
    'windows-x64': '739d8f2fd286dc2736d55cc8c9260980baefd275ad48cda242335bb0f08e0795',
    'mac-x64': '5b92ba9954ca63470e896cb50acd17c94dc95d03208803617d04dc53ea2c845b',
    'mac-aarch64': '398046289ca1acef2d3800d74c55a31f08b2fee32a17ee7c1c4e4ad7489f8311',
}
plist = """<?xml version="1.0" encoding="UTF-8"?>
<plist version="1.0"><dict>
<key>CFBundleIdentifier</key><string>io.github.robotou.remote</string>
<key>CFBundleName</key><string>Robotou</string>
<key>CFBundleExecutable</key><string>Robotou</string>
<key>CFBundlePackageType</key><string>APPL</string>
<key>NSLocalNetworkUsageDescription</key><string>Pair with your phone on your local network.</string>
</dict></plist>
"""
launcher = """#!/bin/sh
cd "$(dirname "$0")/../Resources" || exit 1
exec runtime/Contents/Home/bin/java -Xdock:name=Robotou -cp 'lib/*' io.github.robotou.remote.Assistant
"""

def pack(target, archive):
    if hashlib.sha256(archive.read_bytes()).hexdigest() != hashes[target]:
        raise ValueError(f'Unexpected {target} JRE hash')
    with tempfile.TemporaryDirectory(dir=out) as temp:
        stage = Path(temp)
        if target == 'windows-x64':
            data = stage / 'Robotou'
            data.mkdir()
            with zipfile.ZipFile(archive) as z:
                z.extractall(stage)
            subprocess.run([os.environ.get('WINCC', 'x86_64-w64-mingw32-gcc'), '-municode',
                            '-mwindows', '-Wall', '-Wextra', '-Werror', '-Os', '-s',
                            root/'launcher.c', '-o', data/'Robotou.exe'], check=True)
        else:
            app = stage / 'Robotou.app' / 'Contents'
            data = app / 'Resources'
            data.mkdir(parents=True)
            (app / 'Info.plist').write_text(plist)
            (app / 'MacOS').mkdir()
            entry = app / 'MacOS' / 'Robotou'
            entry.write_text(launcher)
            entry.chmod(0o755)
            with tarfile.open(archive) as t:
                t.extractall(stage, filter='data')
        (stage / 'jdk-17.0.21.1+2-jre').rename(data/'runtime')
        for folder in ('lib', 'licenses'):
            shutil.copytree(dist/folder, data/folder)
        path = shutil.make_archive(str(out / ('robotou-remote-'+target)), 'zip', stage)
        with zipfile.ZipFile(path) as z:
            assert z.testzip() is None
            assert any(n.endswith('/lib/desktop.jar') for n in z.namelist())
            assert any(n.endswith(('/bin/javaw.exe','/bin/java')) for n in z.namelist())
        print(path)

if __name__ == '__main__':
    out.mkdir(exist_ok=True)
    for platform in hashes:
        pack(platform, Path(sys.argv[1]) / (platform+'.archive'))
