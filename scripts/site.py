#!/usr/bin/env python3
"""Build the download site only after verifying a published APK and its signer."""
import argparse
import hashlib
from html import escape
import json
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
from urllib.request import Request, urlopen

import release

ROOT = Path(__file__).resolve().parents[1]
REPOSITORY = 'bluegrain-llc/rachel-english'
HOSTNAME = 'rachel-english.apps.bluegrain.org'
TOKENS = {'apk_url', 'version', 'minimum_android', 'apk_size', 'notes_url', 'checksums_url', 'apk_sha256', 'signing_sha256'}


def kit(root=ROOT, refresh=False):
    folder = root / 'site'
    if folder.is_symlink() or (folder / 'site.json').is_symlink():
        raise ValueError('Site source and manifest cannot be symlinks')
    manifest = json.loads((folder / 'site.json').read_text())
    if set(manifest) != {'schemaVersion', 'id', 'hostname', 'repository', 'signingCertificateSha256', 'files'}:
        raise ValueError('Unexpected public site configuration fields')
    if (manifest['schemaVersion'], manifest['id'], manifest['repository'], manifest['hostname']) != ('1.0.0', 'rachel-english', REPOSITORY, HOSTNAME):
        raise ValueError('Wrong site identity')
    if manifest['signingCertificateSha256'] != release.version(root)['signingCertificateSha256']:
        raise ValueError('Site and app signing identities disagree')
    files = ({p.name: '' for p in folder.iterdir() if p.name != 'site.json'} if refresh else manifest['files'])
    if not {'index.template.html', 'style.css', 'icon.svg'} <= files.keys() or len(files) > 12:
        raise ValueError('Missing public presentation files')
    if folder.is_symlink() or {p.name for p in folder.iterdir()} != set(files) | {'site.json'}:
        raise ValueError('Unexpected site files')
    for name, sha in files.items():
        if name not in {'index.template.html', 'style.css', 'icon.svg'} and not re.fullmatch(r'showcase-[a-z-]+\.png', name):
            raise ValueError('Unexpected site asset name')
        path = folder / name
        if path.is_symlink() or not path.is_file() or path.stat().st_size > 5 * 1024 ** 2 or (not refresh and release.digest(path) != sha):
            raise ValueError('Site asset checksum/type mismatch')
    template = (folder / 'index.template.html').read_text()
    if set(re.findall(r'\{\{([a-z_0-9]+)\}\}', template)) != TOKENS:
        raise ValueError('Site release placeholders differ from the supported contract')
    if refresh:
        manifest['files'] = {name: release.digest(folder / name) for name in sorted(files)}
        (folder / 'site.json').write_text(json.dumps(manifest, indent=2) + '\n')
    return manifest


def fetch(url, maximum=65536):
    with urlopen(Request(url, headers={'User-Agent': 'Rachel-English-Site/1.0'}), timeout=60) as response:
        data = response.read(maximum + 1)
    if len(data) > maximum:
        raise ValueError('Release asset exceeds size limit')
    return data


def api(endpoint):
    return json.loads(release.run('gh', 'api', f'repos/{REPOSITORY}/{endpoint}', capture=True))


def latest(tag):
    if not re.fullmatch(r'v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)', tag):
        raise ValueError('Use an explicit stable release tag')
    remote = api('releases/latest')
    if remote['tag_name'] != tag or remote['draft'] or remote['prerelease']:
        raise ValueError('Only the latest published stable release can be promoted')
    return remote


def verified_snapshot(tag, identity):
    remote = latest(tag)
    base = f'https://github.com/{REPOSITORY}/releases'
    download = f'{base}/download/{tag}'
    data = fetch(f'{download}/release.json')
    manifest = json.loads(data)
    sums = dict((name, sha) for sha, name in (line.split() for line in fetch(f'{download}/SHA256SUMS').decode().splitlines()))
    if sums.get('release.json') != hashlib.sha256(data).hexdigest():
        raise ValueError('Release manifest checksum mismatch')
    if (manifest['tag'], manifest['versionName'], manifest['packageId'], manifest['sourceCommit'], manifest['signingCertificateSha256']) != (
            tag, tag[1:], release.PACKAGE, api(f'commits/{tag}')['sha'], identity):
        raise ValueError('Release source, package, version, or signer mismatch')
    if type(manifest['versionCode']) is not int or not 1 <= manifest['versionCode'] <= 2100000000 or type(manifest['minSdk']) is not int or not 26 <= manifest['minSdk'] <= 99:
        raise ValueError('Invalid Android version requirements')
    name = f'rachel-english-{tag[1:]}.apk'
    if [item for item in manifest['artifacts'] if item.endswith('.apk')] != [name]:
        raise ValueError('Expected one versioned installable APK')
    sha = manifest['artifacts'][name]
    if not re.fullmatch(r'[0-9a-f]{64}', sha) or sums.get(name) != sha:
        raise ValueError('APK checksum disagreement')
    assets = [asset for asset in remote['assets'] if asset['name'] == name]
    if len(assets) != 1 or assets[0]['browser_download_url'] != f'{download}/{name}':
        raise ValueError('Unexpected APK download URL')
    asset = assets[0]
    if type(asset['size']) is not int or not 0 < asset['size'] <= 256 * 1024 ** 2 or asset.get('digest') not in (None, f'sha256:{sha}'):
        raise ValueError('Invalid GitHub APK size/digest')
    with tempfile.TemporaryDirectory(prefix='rachel-site-verify-') as temporary:
        apk = Path(temporary) / name
        apk.write_bytes(fetch(f'{download}/{name}', asset['size']))
        if apk.stat().st_size != asset['size'] or release.digest(apk) != sha:
            raise ValueError('Downloaded APK checksum/size mismatch')
        # Cryptographically verify the actual download; no private key is needed.
        info = release.verify_apk(apk, {**manifest, 'versionCode': str(manifest['versionCode'])})
        if re.search(r"^sdkVersion:'(\d+)'$", info, re.MULTILINE)[1] != str(manifest['minSdk']):
            raise ValueError('APK minimum Android version differs from manifest')
    return {'repository': REPOSITORY, **{key: manifest[key] for key in ('tag', 'versionName', 'versionCode', 'sourceCommit', 'packageId', 'minSdk', 'signingCertificateSha256')},
            'apk': {'name': name, 'url': f'{download}/{name}', 'sha256': sha, 'size': asset['size']},
            'notesUrl': f'{base}/tag/{tag}', 'checksumsUrl': f'{download}/SHA256SUMS'}


def render(snapshot, root=ROOT):
    manifest = kit(root)
    minimum = {26: '8.0', 27: '8.1', 28: '9', 29: '10', 30: '11', 31: '12', 32: '12L', 33: '13', 34: '14', 35: '15', 36: '16'}.get(snapshot['minSdk'], f'API {snapshot["minSdk"]}')
    values = {'apk_url': snapshot['apk']['url'], 'version': snapshot['versionName'], 'minimum_android': minimum,
              'apk_size': f'{snapshot["apk"]["size"] / 1024 ** 2:.1f} MB', 'notes_url': snapshot['notesUrl'],
              'checksums_url': snapshot['checksumsUrl'], 'apk_sha256': snapshot['apk']['sha256'],
              'signing_sha256': snapshot['signingCertificateSha256']}
    html = re.sub(r'\{\{([a-z_0-9]+)\}\}', lambda match: escape(values[match[1]], quote=True), (root / 'site/index.template.html').read_text())
    output = root / 'dist/site'
    if (root / 'dist').is_symlink() or output.is_symlink():
        raise ValueError('Site output cannot be a symlink')
    if output.exists():
        shutil.rmtree(output)
    output.mkdir(parents=True)
    (output / 'index.html').write_text(html)
    for name in manifest['files']:
        if name != 'index.template.html':
            shutil.copyfile(root / 'site' / name, output / name)
    (output / 'release.json').write_text(json.dumps(snapshot, indent=2) + '\n')
    (output / 'CNAME').write_text(HOSTNAME + '\n')
    (output / '.nojekyll').touch()
    print(f'Built site for verified signed APK {snapshot["tag"]}: {output}')
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('command', choices=['build', 'validate-kit', 'refresh-assets', 'check-latest'])
    parser.add_argument('--tag')
    args = parser.parse_args()
    try:
        manifest = kit(refresh=args.command == 'refresh-assets')
        if args.command not in ('validate-kit', 'refresh-assets'):
            if not args.tag:
                parser.error('--tag is required')
            if args.command == 'check-latest':
                latest(args.tag)
            else:
                render(verified_snapshot(args.tag, manifest['signingCertificateSha256']))
    except (ValueError, OSError, KeyError, TypeError, IndexError, subprocess.CalledProcessError) as error:
        print(f'Site publication failed: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
