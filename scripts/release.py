#!/usr/bin/env python3
"""Build verified, signed releases and publish the exact tagged commit."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "com.rachelenglish.companion"
SECRET_NAMES = ("ANDROID_KEYSTORE_PATH", "ANDROID_KEYSTORE_PASSWORD", "ANDROID_KEY_ALIAS", "ANDROID_KEY_PASSWORD")


def run(*args, capture=False, env=None, cwd=ROOT):
    result = subprocess.run(args, cwd=cwd, env=env, check=True, text=True,
                            stdout=subprocess.PIPE if capture else None)
    return result.stdout.strip() if capture else None


def version(root=None):
    root = root or ROOT
    values = dict(line.split("=", 1) for line in (root / "version.properties").read_text().splitlines()
                  if line.strip() and not line.startswith("#"))
    if not re.fullmatch(r"(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)", values.get("versionName", "")):
        raise ValueError("versionName must be a stable X.Y.Z version")
    if not values.get("versionCode", "").isdigit() or not 1 <= int(values["versionCode"]) <= 2100000000:
        raise ValueError("versionCode must be between 1 and 2100000000")
    if not re.fullmatch(r"[0-9a-f]{64}", values.get("signingCertificateSha256", "")):
        raise ValueError("Pin the release signing certificate SHA-256 in version.properties")
    return values


def validate(tag, root=None):
    root = root or ROOT
    values = version(root)
    if tag != "v" + values["versionName"]:
        raise ValueError("Tag must exactly match versionName in version.properties")
    if not (root / "releases" / f"{tag}.md").is_file():
        raise ValueError("Write reviewed release notes in releases/<tag>.md first")
    return values


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def android_tools():
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        local = ROOT / "local.properties"
        if local.exists():
            sdk = next((line.removeprefix("sdk.dir=") for line in local.read_text().splitlines() if line.startswith("sdk.dir=")), None)
    if not sdk:
        raise ValueError("Set ANDROID_HOME to the Android SDK")
    tools = Path(sdk) / "build-tools" / "36.0.0"
    if not tools.is_dir():
        raise ValueError("Install Android SDK build-tools;36.0.0")
    return tools


def verify_apk(apk, values):
    tools = android_tools()
    signed = run(str(tools / "apksigner"), "verify", "--verbose", "--print-certs", str(apk), capture=True)
    fingerprints = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-f]+)", signed)
    if fingerprints != [values["signingCertificateSha256"]]:
        raise ValueError("APK signing certificate does not match the pinned release identity")
    info = run(str(tools / "aapt"), "dump", "badging", str(apk), capture=True)
    expected = f"package: name='{PACKAGE}' versionCode='{values['versionCode']}' versionName='{values['versionName']}'"
    if not info.startswith(expected) or "application-debuggable" in info:
        raise ValueError("Release APK package/version/debuggability verification failed")
    return info


def verify_bundle_signature(aab, values):
    try:
        bundle_check = run("jarsigner", "-J-Duser.language=en", "-verify", "-strict", str(aab), capture=True)
    except subprocess.CalledProcessError as error:
        # Code 4 covers certificate trust warnings for the pinned, self-signed
        # Android identity. Unsigned entries set bit 16 and must always fail.
        if error.returncode != 4:
            raise ValueError("Release bundle signature verification failed") from error
        bundle_check = error.stdout or ""
    if "jar verified" not in bundle_check.lower():
        raise ValueError("Release bundle signature verification failed")
    certificate = run("keytool", "-printcert", "-jarfile", str(aab), capture=True)
    fingerprints = [value.replace(":", "").lower() for value in re.findall(r"SHA256:\s*([0-9A-F:]+)", certificate)]
    if fingerprints != [values["signingCertificateSha256"]]:
        raise ValueError("Bundle signing identity differs from the pinned release identity")


def verify_bundle(aab, values):
    verify_bundle_signature(aab, values)
    # AAB base modules contain protobuf XML. Convert it with the pinned SDK tools
    # so package/version checks inspect the bundle itself, independently of the APK.
    tools = android_tools()
    with tempfile.TemporaryDirectory() as temporary:
        proto = Path(temporary) / "base.apk"
        binary = Path(temporary) / "binary.apk"
        with zipfile.ZipFile(aab) as source, zipfile.ZipFile(proto, "w") as target:
            for name in source.namelist():
                if name == "base/manifest/AndroidManifest.xml":
                    target.writestr("AndroidManifest.xml", source.read(name))
                elif name == "base/resources.pb" or name.startswith("base/res/"):
                    target.writestr(name.removeprefix("base/"), source.read(name))
        run(str(tools / "aapt2"), "convert", "--output-format", "binary", "-o", str(binary), str(proto))
        info = run(str(tools / "aapt"), "dump", "badging", str(binary), capture=True)
    expected = f"package: name='{PACKAGE}' versionCode='{values['versionCode']}' versionName='{values['versionName']}'"
    if not info.startswith(expected) or "application-debuggable" in info:
        raise ValueError("Release bundle package/version/debuggability verification failed")


def clean_source():
    if run("git", "status", "--porcelain", "--untracked-files=all", capture=True):
        raise ValueError("Commit all source changes before building or packaging a release")
    return run("git", "rev-parse", "HEAD", capture=True)


def build_outputs():
    return [ROOT / "app/build/outputs/apk/release/app-release.apk",
            ROOT / "app/build/outputs/bundle/release/app-release.aab"]


def package(tag):
    values = validate(tag)
    commit = clean_source()
    provenance_file = ROOT / ".release/build.json"
    if not provenance_file.is_file():
        raise ValueError("Build the release through this tool before packaging existing outputs")
    provenance = json.loads(provenance_file.read_text())
    if provenance.get("sourceCommit") != commit or provenance.get("tag") != tag or provenance.get("artifacts") != {p.name: digest(p) for p in build_outputs()}:
        raise ValueError("Release outputs do not match their build source; rebuild the release")
    output = ROOT / "dist" / tag
    output.mkdir(parents=True, exist_ok=True)
    apk = ROOT / "app/build/outputs/apk/release/app-release.apk"
    aab = ROOT / "app/build/outputs/bundle/release/app-release.aab"
    verify_apk(apk, values)
    verify_bundle(aab, values)
    assets = {}
    for source, suffix in [(apk, "apk"), (aab, "aab")]:
        target = output / f"rachel-english-{values['versionName']}.{suffix}"
        target.write_bytes(source.read_bytes())
        assets[target.name] = digest(target)
    if clean_source() != commit:
        raise ValueError("Source changed while packaging the release")
    metadata = {"tag": tag, "versionName": values["versionName"], "versionCode": int(values["versionCode"]),
                "packageId": PACKAGE, "sourceCommit": commit, "minSdk": 26, "targetSdk": 36,
                "signingCertificateSha256": values["signingCertificateSha256"], "artifacts": assets}
    manifest = output / "release.json"
    manifest.write_text(json.dumps(metadata, indent=2) + "\n")
    assets[manifest.name] = digest(manifest)
    (output / "SHA256SUMS").write_text("".join(f"{sha}  {name}\n" for name, sha in sorted(assets.items())))
    print(f"Verified release package: {output}")


def build(tag, signing_config):
    validate(tag)
    commit = clean_source()
    provenance = ROOT / ".release/build.json"
    provenance.unlink(missing_ok=True)
    env = os.environ.copy()
    if signing_config:
        config = json.loads(Path(signing_config).expanduser().read_text())
        env.update({key: config[key] for key in SECRET_NAMES})
    if any(not env.get(key) for key in SECRET_NAMES):
        raise ValueError("Release signing variables are missing; see RELEASE.md")
    run(str(ROOT / "gradlew"), ":app:clean", ":app:assembleRelease", ":app:bundleRelease", ":app:lintRelease", "--no-build-cache", "--rerun-tasks", env=env)
    if clean_source() != commit:
        raise ValueError("Source changed during the release build")
    provenance.parent.mkdir(parents=True, exist_ok=True)
    provenance.write_text(json.dumps({"sourceCommit": commit, "tag": tag, "artifacts": {p.name: digest(p) for p in build_outputs()}}) + "\n")
    package(tag)


def publish(tag, repository):
    values = validate(tag)
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository):
        raise ValueError("Specify GitHub owner/repository")
    commit = run("git", "rev-parse", "HEAD", capture=True)
    if run("git", "rev-parse", f"{tag}^{{commit}}", capture=True) != commit:
        raise ValueError("Publish only the exact checked-out release tag")
    if run("git", "status", "--porcelain", "--untracked-files=all", capture=True):
        raise ValueError("Commit all source changes before publishing")
    remote_tag = run("git", "ls-remote", "origin", f"refs/tags/{tag}", f"refs/tags/{tag}^{{}}", capture=True)
    if commit not in [line.split()[0] for line in remote_tag.splitlines()]:
        raise ValueError("Push and verify the release tag before publishing")
    output = ROOT / "dist" / tag
    metadata = json.loads((output / "release.json").read_text())
    expected = {f"rachel-english-{values['versionName']}.apk", f"rachel-english-{values['versionName']}.aab"}
    if metadata.get("sourceCommit") != commit or metadata.get("tag") != tag or set(metadata.get("artifacts", {})) != expected:
        raise ValueError("Build the release package from the exact tagged source")
    run("sha256sum", "--check", "SHA256SUMS", cwd=output)
    for name, sha in metadata["artifacts"].items():
        if digest(output / name) != sha:
            raise ValueError("Artifact differs from the release manifest")
    verify_apk(output / f"rachel-english-{values['versionName']}.apk", values)
    verify_bundle(output / f"rachel-english-{values['versionName']}.aab", values)
    # Stable versions must move forward. A rerun may resume its own draft.
    pages = json.loads(run("gh", "api", "--paginate", "--slurp", f"repos/{repository}/releases?per_page=100", capture=True))
    releases = [item for page in pages for item in page]
    own = next((item for item in releases if item["tag_name"] == tag), None)
    if own and not own["draft"]:
        raise ValueError("This version is already published; never overwrite released binaries")
    for item in releases:
        other = re.fullmatch(r"v(\d+)\.(\d+)\.(\d+)", item["tag_name"])
        if other and not item["draft"] and tuple(map(int, other.groups())) >= tuple(map(int, values["versionName"].split("."))):
            raise ValueError("Release version must increase beyond every published stable release")
    stable = [item for item in releases if not item["draft"] and re.fullmatch(r"v\d+\.\d+\.\d+", item["tag_name"])]
    if stable:
        previous = max(stable, key=lambda item: tuple(map(int, item["tag_name"][1:].split("."))))
        previous_source = json.loads(run("gh", "api", f"repos/{repository}/contents/version.properties?ref={previous['tag_name']}", capture=True))
        previous_values = dict(line.split("=", 1) for line in base64.b64decode(previous_source["content"]).decode().splitlines() if "=" in line)
        if int(values["versionCode"]) <= int(previous_values["versionCode"]):
            raise ValueError("versionCode must increase beyond the previous stable release")
    if own is None:
        run("gh", "release", "create", tag, "--repo", repository, "--verify-tag", "--draft", "--title", f"Rachel English {values['versionName']}",
            "--notes-file", str(ROOT / "releases" / f"{tag}.md"))
    files = [output / name for name in sorted(expected)] + [output / "release.json", output / "SHA256SUMS"]
    run("gh", "release", "upload", tag, *(str(path) for path in files), "--repo", repository, "--clobber")
    # Verify the actual uploaded bytes before making the draft public.
    with tempfile.TemporaryDirectory() as temporary:
        run("gh", "release", "download", tag, "--repo", repository, "--dir", temporary)
        for path in files:
            if digest(Path(temporary) / path.name) != digest(path):
                raise ValueError("Uploaded asset checksum mismatch; release remains a draft")
    run("gh", "release", "edit", tag, "--repo", repository, "--draft=false", "--latest")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["validate", "build", "package", "publish"])
    parser.add_argument("--tag", required=True)
    parser.add_argument("--signing-config", help="Private JSON signing configuration; never commit it")
    parser.add_argument("--repo", default="bluegrain-llc/rachel-english")
    args = parser.parse_args()
    try:
        if args.command == "validate":
            validate(args.tag)
        elif args.command == "build":
            build(args.tag, args.signing_config)
        elif args.command == "package":
            package(args.tag)
        else:
            publish(args.tag, args.repo)
    except (ValueError, subprocess.CalledProcessError, OSError, KeyError, zipfile.BadZipFile) as error:
        print(f"Release failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
