import importlib.util
from pathlib import Path
import tempfile
import unittest
import json
import zipfile
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("release", Path(__file__).parents[1] / "release.py")
release = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(release)


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.properties = self.root / "version.properties"
        self.properties.write_text("versionName=0.2.0\nversionCode=2\nsigningCertificateSha256=" + "a" * 64 + "\n")
        (self.root / "releases").mkdir()
        (self.root / "releases/v0.2.0.md").write_text("Reviewed release notes")

    def test_tag_must_match_source_version(self):
        with self.assertRaisesRegex(ValueError, "exactly match"):
            release.validate("v0.1.0", self.root)
        self.assertEqual("2", release.validate("v0.2.0", self.root)["versionCode"])

    def test_rejects_invalid_android_version_codes(self):
        for code in ("0", "-1", "2100000001", "two"):
            self.properties.write_text("versionName=0.2.0\nversionCode=" + code + "\nsigningCertificateSha256=" + "a" * 64 + "\n")
            with self.assertRaisesRegex(ValueError, "versionCode"):
                release.version(self.root)

    def test_requires_reviewed_release_notes(self):
        (self.root / "releases/v0.2.0.md").unlink()
        with self.assertRaisesRegex(ValueError, "release notes"):
            release.validate("v0.2.0", self.root)

    def test_rejects_wrong_signing_identity_before_packaging(self):
        values = release.version(self.root)
        with patch.object(release, "android_tools", return_value=Path("/sdk")), patch.object(release, "run", return_value="Signer #1 certificate SHA-256 digest: " + "b" * 64):
            with self.assertRaisesRegex(ValueError, "signing certificate"):
                release.verify_apk(Path("fake.apk"), values)

    def test_rejects_debuggable_apk_with_correct_certificate(self):
        values = release.version(self.root)
        signed = "Signer #1 certificate SHA-256 digest: " + "a" * 64
        badging = "package: name='com.rachelenglish.companion' versionCode='2' versionName='0.2.0'\napplication-debuggable"
        with patch.object(release, "android_tools", return_value=Path("/sdk")), patch.object(release, "run", side_effect=[signed, badging]):
            with self.assertRaisesRegex(ValueError, "debuggability"):
                release.verify_apk(Path("fake.apk"), values)

    def test_rejects_an_apk_built_with_another_version(self):
        values = release.version(self.root)
        signed = "Signer #1 certificate SHA-256 digest: " + "a" * 64
        with patch.object(release, "android_tools", return_value=Path("/sdk")), patch.object(release, "run", side_effect=[signed, "package: name='com.rachelenglish.companion' versionCode='1' versionName='0.1.0'"]):
            with self.assertRaisesRegex(ValueError, "version"):
                release.verify_apk(Path("fake.apk"), values)

    def test_rejects_a_correctly_signed_bundle_from_another_version(self):
        bundle = self.root / "stale.aab"
        with zipfile.ZipFile(bundle, "w") as archive:
            archive.writestr("base/manifest/AndroidManifest.xml", b"synthetic protobuf")
        outputs = ["jar verified.", "SHA256: " + "A" * 64, None,
                   "package: name='com.rachelenglish.companion' versionCode='1' versionName='0.1.0'"]
        with patch.object(release, "android_tools", return_value=Path("/sdk")), patch.object(release, "run", side_effect=outputs):
            with self.assertRaisesRegex(ValueError, "bundle package/version"):
                release.verify_bundle(bundle, release.version(self.root))

    def test_bundle_metadata_is_checked_independently_of_the_apk(self):
        bundle = self.root / "current.aab"
        with zipfile.ZipFile(bundle, "w") as archive:
            archive.writestr("base/manifest/AndroidManifest.xml", b"synthetic protobuf")
        outputs = ["jar verified.", "SHA256: " + "A" * 64, None,
                   "package: name='com.rachelenglish.companion' versionCode='2' versionName='0.2.0'"]
        with patch.object(release, "android_tools", return_value=Path("/sdk")), patch.object(release, "run", side_effect=outputs):
            release.verify_bundle(bundle, release.version(self.root))

    def test_packaging_requires_a_record_of_the_build_source(self):
        with patch.object(release, "ROOT", self.root), patch.object(release, "clean_source", return_value="a" * 40):
            with self.assertRaisesRegex(ValueError, "before packaging"):
                release.package("v0.2.0")

    def test_build_source_and_artifact_hashes_must_still_match(self):
        with patch.object(release, "ROOT", self.root), patch.object(release, "clean_source", return_value="a" * 40):
            outputs = release.build_outputs()
            for path in outputs:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(b"synthetic signed output")
            provenance = self.root / ".release/build.json"
            provenance.parent.mkdir()
            record = {"sourceCommit": "b" * 40, "tag": "v0.2.0", "artifacts": {p.name: release.digest(p) for p in outputs}}
            provenance.write_text(json.dumps(record))
            with self.assertRaisesRegex(ValueError, "build source"):
                release.package("v0.2.0")
            record["sourceCommit"] = "a" * 40
            provenance.write_text(json.dumps(record))
            outputs[1].write_bytes(b"different bundle from another build")
            with self.assertRaisesRegex(ValueError, "build source"):
                release.package("v0.2.0")


if __name__ == "__main__":
    unittest.main()
