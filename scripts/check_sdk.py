"""Compile the optional adapter with JDK 17, a packaged local JAR and the course SDK, without redistributing it."""
import argparse
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import os

parser = argparse.ArgumentParser()
parser.add_argument('repo', type=Path, help='JavaTool/repo in the JDK 17 sample')
args = parser.parse_args()
with TemporaryDirectory() as temp:
    with ZipFile('target/service-spaces-1.0.0.jar') as jar:
        for entry in jar.namelist():
            if entry.startswith(('BOOT-INF/classes/', 'BOOT-INF/lib/')):
                jar.extract(entry, temp)
    boot = Path(temp) / 'BOOT-INF'
    sdk = [next(args.repo.rglob(name)) for name in ('tool-sdk-jdk17-5.0.jar', 'tre-public-module-jdk17-2.0.0.jar')]
    cp = os.pathsep.join(map(str, [*sdk, boot / 'classes', boot / 'lib' / '*']))
    subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-proc:none', '-cp', cp,
                    '-d', temp, 'sdk/WetobandTool.java'], check=True)
    print('PASS: compiled WetobandTool against supplied SDK, no live platform call')
