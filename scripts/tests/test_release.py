import importlib.util
from pathlib import Path
import tempfile
import unittest
import json
import zipfile
import base64
import re
import shutil
import subprocess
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

    def test_publish_checks_later_pages_for_version_and_android_code_rollbacks(self):
        output = self.root / "dist/v0.2.0"
        output.mkdir(parents=True)
        artifacts = {}
        for suffix in ("apk", "aab"):
            path = output / f"rachel-english-0.2.0.{suffix}"
            path.write_bytes(b"synthetic signed output")
            artifacts[path.name] = release.digest(path)
        commit = "a" * 40
        (output / "release.json").write_text(json.dumps({"sourceCommit": commit, "tag": "v0.2.0", "artifacts": artifacts}))
        for stable_tag, expected_error in (("v0.3.0", "Release version must increase"), ("v0.1.0", "versionCode must increase")):
            with self.subTest(stable=stable_tag):
                pages = [[{"tag_name": f"draft-{i}", "draft": True} for i in range(100)], [{"tag_name": stable_tag, "draft": False}]]

                def command(*args, **kwargs):
                    if args[:2] == ("git", "rev-parse"):
                        return commit
                    if args[:2] == ("git", "status"):
                        return ""
                    if args[:2] == ("git", "ls-remote"):
                        return f"{commit}\trefs/tags/v0.2.0^{{}}"
                    if args[0] == "sha256sum":
                        return None
                    if args[:2] == ("gh", "api") and args[-1].endswith("/releases?per_page=100"):
                        self.assertIn("--paginate", args)
                        self.assertIn("--slurp", args)
                        return json.dumps(pages)
                    if args[:2] == ("gh", "api") and "/contents/version.properties" in args[-1]:
                        return json.dumps({"content": base64.b64encode(b"versionCode=3\n").decode()})
                    self.fail(f"Unexpected publication command: {args}")

                with patch.object(release, "ROOT", self.root), patch.object(release, "run", side_effect=command), \
                        patch.object(release, "verify_apk"), patch.object(release, "verify_bundle"):
                    with self.assertRaisesRegex(ValueError, expected_error):
                        release.publish("v0.2.0", "owner/repo")


@unittest.skipUnless(all(shutil.which(tool) for tool in ("keytool", "jarsigner")), "JDK signing tools required")
class BundleSignatureTest(unittest.TestCase):
    def test_pinned_self_signed_bundle_passes_but_appended_unsigned_dex_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            store = root / "synthetic.p12"
            bundle = root / "synthetic.aab"
            subprocess.run(["keytool", "-genkeypair", "-alias", "synthetic", "-keyalg", "RSA", "-keystore", str(store),
                            "-storepass", "synthetic-only", "-keypass", "synthetic-only", "-dname", "CN=Synthetic regression test", "-validity", "2"],
                           check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            with zipfile.ZipFile(bundle, "w") as archive:
                archive.writestr("base/dex/classes.dex", b"synthetic signed code")
            subprocess.run(["jarsigner", "-keystore", str(store), "-storepass", "synthetic-only", str(bundle), "synthetic"],
                           check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            certificate = release.run("keytool", "-printcert", "-jarfile", str(bundle), capture=True)
            fingerprint = re.search(r"SHA256:\s*([0-9A-F:]+)", certificate)[1].replace(":", "").lower()
            values = {"signingCertificateSha256": fingerprint}
            release.verify_bundle_signature(bundle, values)
            with zipfile.ZipFile(bundle, "a") as archive:
                archive.writestr("base/dex/classes2.dex", b"unsigned injected code")
            with self.assertRaisesRegex(ValueError, "signature verification failed"):
                release.verify_bundle_signature(bundle, values)
            subprocess.run(["keytool", "-genkeypair", "-alias", "other", "-keyalg", "RSA", "-keystore", str(store),
                            "-storepass", "synthetic-only", "-keypass", "synthetic-only", "-dname", "CN=Other synthetic signer", "-validity", "2"],
                           check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            subprocess.run(["jarsigner", "-keystore", str(store), "-storepass", "synthetic-only", str(bundle), "other"],
                           check=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            with self.assertRaisesRegex(ValueError, "signing identity"):
                release.verify_bundle_signature(bundle, values)


if __name__ == "__main__":
    unittest.main()
