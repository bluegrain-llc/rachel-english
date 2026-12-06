# Android releases

The public app and source live at https://github.com/bluegrain-llc/rachel-english.
Install the APK from [the latest release](https://github.com/bluegrain-llc/rachel-english/releases/latest).
Each stable version has an immutable Git tag, reviewed release notes, a signed APK,
a signed AAB, SHA-256 checksums, and a source/signing manifest. Google Play is not
configured; GitHub is the current distribution channel.

## Prepare a version

1. Update `version.properties`: increment `versionCode` for every release and choose
   a new stable `versionName` using `MAJOR.MINOR.PATCH`. Never reuse a published
   version or tag. Leave `signingCertificateSha256` unchanged.
2. Write `releases/v<VERSION>.md` with changes, requirements, and migration notes.
3. Run the checks below, commit the source, and push `main`. Wait for Android checks.
4. Tag that exact commit and push the tag:

```sh
git tag -a v0.2.0 -m 'Rachel English 0.2.0'
git push origin v0.2.0
```

The tag workflow runs the unit/lint/build checks and Android 36 emulator tests.
Only after every check passes does its signing job receive the signing secrets.
The release APK is checked for package ID, version, non-debuggability, and the
pinned certificate. The bundle's signer is checked too. Publication creates a
draft, uploads all four files, downloads them to verify the bytes, and then makes
the release public. Existing published versions cannot be overwritten.

## Local checks and signed build

Use JDK 17 and Android SDK 36 with build-tools 36.0.0:

```sh
python3 -m unittest discover -s scripts/tests -v
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
./gradlew :app:connectedDebugAndroidTest
python3 scripts/release.py build --tag v0.2.0 --signing-config /private/path/signing.json
```

The last command also runs release lint. Files appear under `dist/v0.2.0/`.
The build must start from clean, committed source. It cleans and rebuilds both
signed artifacts without cached task outputs, then records their source commit
and hashes in the ignored `.release/build.json`. The `package` command accepts
only outputs matching that record and the current clean source. Both the APK
and AAB are checked for the expected package, version and non-debuggability.
Signing data stays outside the repository. The private JSON file contains:

```json
{
  "ANDROID_KEYSTORE_PATH": "/private/path/release.p12",
  "ANDROID_KEYSTORE_PASSWORD": "secret reference resolved locally",
  "ANDROID_KEY_ALIAS": "rachel-english-release",
  "ANDROID_KEY_PASSWORD": "secret reference resolved locally"
}
```

Alternatively, set the four environment variables. Gradle fails closed if release
signing is missing. Debug builds need no release credentials and install as
`com.rachelenglish.companion.debug`, separately from the release app.

## Signing custody

The initial key and private configuration are stored on the release maintainer's
machine under `~/.local/share/rachel-english-release/`, restricted to its owner.
Keep an encrypted offline backup of that directory in a maintainer-controlled
password vault or backup service. Losing the key prevents compatible app updates.
Neither the key, passwords nor that private JSON belongs in Git, release assets,
website content, logs, or CI artifacts.

The GitHub repository has these Actions secrets:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 bytes of the dedicated PKCS12 release keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Release alias |
| `ANDROID_KEY_PASSWORD` | Key password |

The certificate fingerprint in `version.properties` is public and checked against
each build. Signing jobs use an isolated temporary keystore and disable Gradle
caching. Pull-request and ordinary branch checks never receive signing secrets.
Actions and the Gradle distribution are pinned to verified commits/checksums.

## Recovery and updates

Fix failed checks on a new source commit before assigning an unpublished version.
If a tag job stops after creating a draft, fix the external failure and rerun it
from the same tag. A manual recovery run must select that tag as the workflow ref:

```sh
gh workflow run release.yml --repo bluegrain-llc/rachel-english --ref v0.2.0 -f tag=v0.2.0
```

Draft assets can be replaced during recovery. Public release assets are immutable
under the release tool; corrections require a new version. Install a newer signed
APK over the old release to preserve account-local downloads and study history.
For a regression, publish a forward version containing a revert; do not retag or
force a downgrade. The first dedicated-key release cannot replace old debug-signed
APKs in place; see its release notes before uninstalling a debug build.

When GitHub Actions is unavailable, run the same checks and signed build locally,
push the exact tag, then explicitly publish the verified package:

```sh
python3 scripts/release.py publish --tag v0.2.0 --repo bluegrain-llc/rachel-english
```

Live-account tests remain opt-in. CI uses synthetic content and never signs in to
an Academy account or bundles paid lesson data.

## Download website

After publishing the signed release, `release.yml` calls `publish-site.yml` in this
public repository. The site builder downloads the published APK, verifies its
SHA-256, tagged source, package/version, minimum SDK and pinned certificate using
`apksigner`, then deploys only the static site to GitHub Pages. Website jobs receive
no signing secrets. Only the latest stable release can be promoted, preventing a
manual run from advertising an obsolete APK. Stable releases are serialized.

This repository owns the complete standalone website: `site/index.template.html`
is the editable page source, `site/style.css` is its styling, and `site/*.png`
contains the screenshots. `scripts/site.py` verifies releases and builds the site;
`.github/workflows/publish-site.yml` deploys it to this repository's own Pages site.
No other repository, template export or cross-repository token is involved.

Edit the website files directly here, then refresh the asset manifest and preview:

```sh
python3 scripts/site.py refresh-assets
python3 scripts/site.py build --tag v0.2.0
python3 -m http.server 8090 --directory dist/site
```

The asset refresher accepts only the page, stylesheet, icon and showcase PNGs;
unexpected files are rejected. Commit the source and manifest together. The
builder fills release placeholders only after verifying the published signed APK.
PR checks build a downloadable `app-download-site-preview` artifact and run
responsive browser checks from `site-tests/` in this repository. To run them locally
against `dist/site`, install the pinned development tools and Chromium:

```sh
npm --prefix site-tests ci --ignore-scripts
npx --prefix site-tests playwright install chromium
npm --prefix site-tests test
```

One-time activation after merging this workflow:

```sh
gh api --method PUT repos/bluegrain-llc/rachel-english/pages -f build_type=workflow
# Add main (branch) and v* (tag) to the github-pages environment's allowed refs.
gh api --method POST repos/bluegrain-llc/rachel-english/environments/github-pages/deployment-branch-policies -f name=main -f type=branch
gh api --method POST repos/bluegrain-llc/rachel-english/environments/github-pages/deployment-branch-policies -f 'name=v*' -f type=tag
```

Keep the custom hostname `rachel-english.apps.bluegrain.org`. Its DNS CNAME must
point at `bluegrain-llc.github.io`; enable HTTPS after GitHub issues the matching
certificate. Do not change the main Bluegrain website's Pages configuration.

To deploy a website-only update or retry a failed website job, run from `main`
with the current release tag; do not rebuild or replace the published APK:

```sh
gh workflow run publish-site.yml --repo bluegrain-llc/rachel-english --ref main -f tag=v0.2.0
```

A website failure leaves the signed GitHub release intact. Retry the website
workflow after fixing the external failure. For a presentation regression, revert
the kit changes through a PR and republish against the same latest release.

## Capture website screenshots

`ShowcaseCaptureTest` renders production Compose screens with original sample
courses, an isolated database and no live account. It is skipped in ordinary CI.
Use a dedicated emulator, then explicitly opt in:

```sh
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.rachelenglish.companion.ShowcaseCaptureTest \
  -Pandroid.testInstrumentationRunnerArguments.captureShowcase=true
adb pull /sdcard/Android/data/com.rachelenglish.companion.debug/files/showcase /tmp/rachel-showcase
```

The PNGs show the dashboard, populated course library, expanded course contents,
phrase soundboard, quiz feedback, offline preferences and course removal. Review the captures, copy them directly into `site/` in this repository,
then run `python3 scripts/site.py refresh-assets`. Keep the sample-data label
and meaningful image descriptions on the page. Do not capture an enrolled user's
profile or paid Academy materials for the public website.

## Verify the signed release interface

Build the instrumentation APK against the release variant with the same private
signing environment used for the app:

```sh
./gradlew -PtestBuildType=release :app:assembleReleaseAndroidTest
adb -s emulator-5584 install -r app/build/outputs/apk/release/app-release.apk
adb -s emulator-5584 install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
adb -s emulator-5584 shell am instrument -w \
  -e class com.rachelenglish.companion.ShowcaseCaptureTest \
  -e captureShowcase true \
  com.rachelenglish.companion.test/androidx.test.runner.AndroidJUnitRunner
```

Choose the dedicated emulator serial explicitly. Capture phone and tablet, light
and dark appearance, and enlarged system text. This test replaces MainActivity
content with production screens and synthetic course data; the capture fixture
and audio live only in the test APK. The release APK uses the same production
components and contains no showcase mode or sample account. Verify the published
APK again after download, including its pinned certificate and captured interface.
