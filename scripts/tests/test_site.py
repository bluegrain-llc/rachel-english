import importlib.util
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).parents[1]))
SPEC = importlib.util.spec_from_file_location('download_site', Path(__file__).parents[1] / 'site.py')
site = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(site)


class SiteTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        shutil.copytree(site.ROOT / 'site', self.root / 'site')
        shutil.copy(site.ROOT / 'version.properties', self.root / 'version.properties')
        self.identity = site.kit(self.root)['signingCertificateSha256']
        self.sha = 'b' * 64
        self.apk = 'rachel-english-0.2.0.apk'
        self.base = f'https://github.com/{site.REPOSITORY}/releases'
        self.manifest = {'tag': 'v0.2.0', 'versionName': '0.2.0', 'versionCode': 2,
                         'sourceCommit': 'a' * 40, 'minSdk': 26, 'packageId': site.release.PACKAGE,
                         'signingCertificateSha256': self.identity, 'artifacts': {self.apk: self.sha}}
        self.remote = {'tag_name': 'v0.2.0', 'draft': False, 'prerelease': False, 'assets': [
            {'name': self.apk, 'size': 3, 'browser_download_url': f'{self.base}/download/v0.2.0/{self.apk}', 'digest': f'sha256:{self.sha}'}]}

    def verify(self, manifest=None, sha=None):
        manifest = json.dumps(manifest or self.manifest).encode()
        sums = f'{site.hashlib.sha256(manifest).hexdigest()}  release.json\n{self.sha}  {self.apk}\n'.encode()
        with patch.object(site, 'api', side_effect=[self.remote, {'sha': 'a' * 40}]), patch.object(site, 'fetch', side_effect=[manifest, sums, b'apk']), patch.object(site.release, 'digest', return_value=sha or self.sha), patch.object(site.release, 'verify_apk', return_value="sdkVersion:'26'\n") as verifier:
            snapshot = site.verified_snapshot('v0.2.0', self.identity)
            verifier.assert_called_once()
            return snapshot

    def test_verified_site_contains_exact_asset_hash_and_no_credentials(self):
        output = site.render(self.verify(), self.root)
        html = (output / 'index.html').read_text()
        self.assertIn(f'{self.base}/download/v0.2.0/{self.apk}', html)
        self.assertIn(self.identity, html)
        self.assertIn(self.sha, html)
        self.assertNotIn('{{', html)
        self.assertFalse((output / 'site.json').exists())
        self.assertFalse(any(p.suffix in ('.p12', '.apk') for p in output.iterdir()))

    def test_rejects_extra_private_file_and_modified_presentation(self):
        (self.root / 'site/key.p12').write_text('private')
        with self.assertRaisesRegex(ValueError, 'Unexpected site files'):
            site.kit(self.root)
        (self.root / 'site/key.p12').unlink()
        (self.root / 'site/style.css').write_text('changed')
        with self.assertRaisesRegex(ValueError, 'checksum'):
            site.kit(self.root)

    def test_rejects_draft_and_old_release(self):
        for update in ({'draft': True}, {'tag_name': 'v0.3.0'}):
            with patch.object(site, 'api', return_value={**self.remote, **update}), patch.object(site, 'fetch') as fetch:
                with self.assertRaisesRegex(ValueError, 'latest published stable'):
                    site.verified_snapshot('v0.2.0', self.identity)
                fetch.assert_not_called()

    def test_local_site_edits_refresh_hashes_without_another_repository(self):
        css = self.root / 'site/style.css'
        css.write_text(css.read_text() + '\n/* Local website edit */\n')
        with self.assertRaisesRegex(ValueError, 'checksum'):
            site.kit(self.root)
        site.kit(self.root, refresh=True)
        self.assertEqual(site.release.digest(css), site.kit(self.root)['files']['style.css'])
        (self.root / 'site/key.p12').write_text('private')
        with self.assertRaisesRegex(ValueError, 'asset name'):
            site.kit(self.root, refresh=True)

    def test_rejects_wrong_source_and_signer(self):
        for key, value in [('sourceCommit', 'c' * 40), ('signingCertificateSha256', 'd' * 64)]:
            with self.assertRaisesRegex(ValueError, 'source, package, version, or signer'):
                self.verify({**self.manifest, key: value})

    def test_rejects_modified_apk(self):
        with self.assertRaisesRegex(ValueError, 'APK checksum/size'):
            self.verify(sha='c' * 64)

    def test_requires_valid_apk_signature_even_when_hashes_match(self):
        with patch.object(site.release, 'verify_apk', side_effect=ValueError('bad signature')):
            # Use real download fixtures, but retain the signature rejection.
            manifest = json.dumps(self.manifest).encode()
            sums = f'{site.hashlib.sha256(manifest).hexdigest()}  release.json\n{self.sha}  {self.apk}\n'.encode()
            with patch.object(site, 'api', side_effect=[self.remote, {'sha': 'a' * 40}]), patch.object(site, 'fetch', side_effect=[manifest, sums, b'apk']), patch.object(site.release, 'digest', return_value=self.sha):
                with self.assertRaisesRegex(ValueError, 'bad signature'):
                    site.verified_snapshot('v0.2.0', self.identity)


if __name__ == '__main__':
    unittest.main()
