"""Pinned Android/ARM64 Node packages; no installed Termux is used by the APK.
pip install lief==0.17.6; npm ci --prefix backend/whatsapp --omit=optional --ignore-scripts
python android/prepare-runtime.py
"""
import hashlib
import io
import json
from pathlib import Path
import tarfile
import urllib.request
import urllib.error
import zipfile
import lief

root = Path(__file__).resolve().parent
lock = json.loads((root / 'runtime-lock.json').read_text())
cache = root.parent / '.work/runtime'
cache.mkdir(parents=True, exist_ok=True)
output = root / 'app/src/main/jniLibs/arm64-v8a'
output.mkdir(parents=True, exist_ok=True)
libs = {}
aliases = {}
cert = None
certificates = []
notices = {}

def write_bridge_bundle(ca, license_files):
    assets = root / 'app/src/main/assets/bridge'
    assets.mkdir(parents=True, exist_ok=True)
    project = root.parent / 'backend/whatsapp'
    if not (project / 'node_modules').is_dir():
        raise RuntimeError('Run npm ci first')
    with zipfile.ZipFile(assets / 'bridge.zip', 'w', zipfile.ZIP_DEFLATED) as bundle:
        for name in ['server.js', 'package.json', 'package-lock.json']:
            bundle.write(project / name, name)
        for file in (project / 'node_modules').rglob('*'):
            if file.is_file() and '.bin' not in file.parts:
                if file.suffix == '.node':
                    raise ValueError(f'Unexpected native npm addon: {file}')
                bundle.write(file, file.relative_to(project).as_posix())
        if not ca:
            raise ValueError('CA bundle missing')
        bundle.writestr('ca.pem', ca)
        for name, content in license_files.items():
            bundle.writestr('licenses/' + name, content)
        bundle.write(root / 'runtime-lock.json', 'runtime-lock.json')


def recover_published_runtime():
    # Old Termux archives may disappear. Reuse only individually pinned ELF,
    # CA and licence bytes; always rebuild the JS bridge from current sources.
    expected = json.loads((root / 'runtime-fallback-sha256.json').read_text())
    apk = root.parent / 'dist/winterhold-demo-debug.apk'
    with zipfile.ZipFile(apk) as published:
        artifacts = {name: published.read(name) for name in expected if name.startswith('lib/arm64-v8a/')}
        with zipfile.ZipFile(io.BytesIO(published.read('assets/bridge/bridge.zip'))) as bridge:
            if bridge.read('runtime-lock.json') != (root / 'runtime-lock.json').read_bytes():
                raise ValueError('Published runtime lock does not match')
            for name in expected:
                if name.startswith('bridge-resources/'):
                    artifacts[name] = bridge.read(name.removeprefix('bridge-resources/'))
    for name, data in artifacts.items():
        if hashlib.sha256(data).hexdigest() != expected[name]:
            raise ValueError(f'Published runtime hash mismatch: {name}')
    for name, data in artifacts.items():
        if name.startswith('lib/arm64-v8a/'):
            (output / Path(name).name).write_bytes(data)
    licenses = {name.removeprefix('bridge-resources/licenses/'): content for name, content in artifacts.items()
                if name.startswith('bridge-resources/licenses/')}
    write_bridge_bundle(artifacts['bridge-resources/ca.pem'], licenses)
    print('Recovered hash-verified runtime and rebuilt bridge from current sources')

for package in lock['packages']:
    archive = cache / Path(package['Filename']).name.replace(':', '_')
    if not archive.exists():
        print('Downloading', package['Package'], flush=True)
        try:
            urllib.request.urlretrieve(lock['repository'] + package['Filename'], archive)
        except urllib.error.HTTPError as error:
            if error.code != 404:
                raise
            recover_published_runtime()
            raise SystemExit(0)
    assert hashlib.sha256(archive.read_bytes()).hexdigest() == package['SHA256'], archive
    data = archive.read_bytes()
    assert data[:8] == b'!<arch>\n'
    position = 8
    while position < len(data):
        header = data[position:position + 60]
        size = int(header[48:58])
        name = header[:16].decode().strip().rstrip('/')
        payload = data[position + 60:position + 60 + size]
        position += 60 + size + size % 2
        if not name.startswith('data.tar'):
            continue
        with tarfile.open(fileobj=io.BytesIO(payload)) as tar:
            for member in tar.getmembers():
                if member.issym() and '/lib/lib' in member.name:
                    aliases[Path(member.name).name] = Path(member.linkname).name
                if not member.isfile():
                    continue
                filename = member.name
                if filename.endswith('/bin/node') or '/lib/lib' in filename and '.so' in filename:
                    content = tar.extractfile(member).read()
                    if content[:4] == b'\x7fELF':
                        libs[Path(filename).name] = content
                if filename.endswith('/etc/tls/cert.pem'):
                    cert = tar.extractfile(member).read()
                elif '/share/ca-certificates/' in filename and filename.endswith('.crt'):
                    certificates.append(tar.extractfile(member).read())
                if '/share/doc/' in filename and any(x in filename.lower() for x in ['copyright', 'license']):
                    notices[package['Package'] + '-' + Path(filename).name] = tar.extractfile(member).read()

# Rewrite all private dependencies to APK-compatible lib*.so names. Android's installer
# extracts only those names. Strip Termux RUNPATHs; never search another app's directory.
parsed = {name: lief.ELF.parse(list(content)) for name, content in libs.items()}
sonames = {}
for name, elf in parsed.items():
    sonames[name] = name.split('.so')[0] + '.so' if name != 'node' else 'libwinterhold_node.so'
    for entry in elf.dynamic_entries:
        if isinstance(entry, lief.ELF.DynamicSharedObject):
            sonames[entry.name] = sonames[name]
system = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so'}
for alias, target in aliases.items():
    if target in sonames:
        sonames[alias] = sonames[target]
needed = ['node']
visited = set()
while needed:
    name = needed.pop()
    if name in visited:
        continue
    visited.add(name)
    elf = parsed[name]
    for entry in list(elf.dynamic_entries):
        if isinstance(entry, lief.ELF.DynamicEntryLibrary) and entry.name not in system:
            original = entry.name
            assert original in sonames, original
            target = sonames[original]
            match = next(n for n in parsed if sonames[n] == target)
            needed.append(match)
            entry.name = target
        elif isinstance(entry, (lief.ELF.DynamicEntryRunPath, lief.ELF.DynamicEntryRpath)):
            elf.remove(entry)
        elif isinstance(entry, lief.ELF.DynamicSharedObject):
            entry.name = sonames[name]
    for requirement in elf.symbols_version_requirement:
        if requirement.name in sonames:
            requirement.name = sonames[requirement.name]
    elf.write(str(output / sonames[name]))
write_bridge_bundle(cert or b'\n'.join(certificates), notices)
print('Prepared', len(visited), 'ELFs and bridge')
