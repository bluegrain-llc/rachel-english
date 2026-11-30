# Rachel English for Android

An unofficial Android companion for Rachel’s English Academy. Sign in using the Academy’s own page, browse enrolled courses in the familiar Dashboard / Essentials / Daily Plan / All Courses structure, and quietly save courses for offline study.

Your course list updates automatically while the app is open and online. The app refreshes metadata when it is more than 15 minutes old and retries temporary failures after one minute. Saved courses remain available without internet; no manual refresh is needed.

The app supports ordinary native video and timed captions, lesson audio, teaching text/images, normal/slow soundboards, microphone recordings, and supported multiple-choice practice. Downloaded material and study history are private to the device and account. Local completion and quiz scores do not update official Academy progress. Community, live events, external forms, and unsupported embeds open their original online pages.

## Install

Download the APK from [the latest public release](https://github.com/bluegrain-llc/rachel-english/releases/latest). Android 8.0 or later is required. Allow installation from the app used to open the APK, install, then sign in. Credentials are entered on the first-party Academy page; the app does not store your password or ship with an account session.

Automatic saving prioritizes courses you open, then courses you explicitly select, then other enrolled courses while space allows, including supported videos. It defaults to Wi-Fi only and a 5 GiB storage limit. Opening a course raises its pending downloads ahead of lower-priority work. There are no download dialogs or progress-page redirects during study.

In **Settings & Help**, turn off **Save courses automatically** for manual control, or turn off **Save all enrolled courses** to save only opened and selected courses. You can also configure video inclusion, Wi-Fi/mobile data, and the storage limit. **Offline courses** in the main menu and dashboard lets you open a saved course, explicitly select a course before travelling, or remove all of its offline selections with confirmation. **Manage offline courses** in Settings opens the same screen. Removed courses stay excluded from automatic saving until you explicitly save them again. **Details** contains transfer progress, pause/resume, retry, and file repair. Mode changes preserve manual pauses. Background filling pauses at the storage limit and resumes when you raise the limit or remove a course. Existing materials, recordings, and study progress are kept.

The course list, collection labels, and lesson outlines are stored locally after import and open without a network session. Course cards and offline management show how many lessons are fully available offline, including any activities that still need internet. Once saving finishes, supported content works after restarting without internet. Android may show a silent notification while transfers run. Recording needs microphone permission. Find your installed version and build number in **Settings & Help → About this app**.

The app follows your system light or dark appearance. It supports larger system text and keeps a readable content width beside navigation on wide windows. The dashboard puts your current lesson first, with direct links to your collections and offline courses. Course contents returns to the course without repeating screens in Back history.

Original videos or third-party activities without a supported offline source retain an **Open original lesson** action. A materials-only download is labelled separately from downloaded video/audio.

## Build and verify

Requires JDK 17 and Android SDK 36. Set `sdk.dir` in your untracked `local.properties`, or configure `ANDROID_HOME`.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
./gradlew :app:connectedDebugAndroidTest
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. Device tests use synthetic content and independent test databases. Live-account tests are opt-in and skipped by default; no credentials or paid content fixtures are checked into this project.

After signing into an emulator, a real-account download check can be run with:

```sh
adb shell am instrument -w \
  -e class com.rachelenglish.companion.data.source.ConnectedAcademyTest \
  -e connected true \
  com.rachelenglish.companion.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Then force-stop the app, disable actual device networking, and run the same command with `-e offline true` instead of `-e connected true`. Restore networking afterward. The online check downloads a real section and writes an app-private marker; the offline check validates that persisted package and decodes/plays actual local video, audio, captions, and normal/slow clips. These checks do not submit official quizzes or complete lessons.

CI runs website verification alongside the Android checks and reuses cached
Gradle task outputs. Website/documentation-only changes skip Android jobs; manual
and release checks run the full suite. See the [CI performance plan and measurements](CI_PERFORMANCE.md).

## Releases

See [the release process](RELEASE.md) for versioning, CI, signing, publication, and recovery. Release builds install separately from development builds.

## Design and implementation

- [Visual design system](DESIGN.md)
- [Learning and offline behavior](APP_BEHAVIOR.md)
- [Product context](PRODUCT.md)
- [Screen and interaction plan](UI_PLAN.md)
- [Implementation plan](IMPLEMENTATION_PLAN.md)
- [Agent ownership](AGENT_PLAN.md)
- [Source capabilities](SOURCE_CAPABILITIES.md)
- [Control audit](UI_CONTROL_AUDIT.md)
- [Redesign review and verification](UI_REDESIGN_AUDIT.md)
- [0.4.1 live-account, TalkBack and inline-video verification](UI_FOLLOWUP_VERIFICATION.md)
- [Executed acceptance checks](ACCEPTANCE.md)

The source adapter uses observed Academy course-player interfaces, which can change. Authentication errors retain existing offline material and provide sign-in recovery. The project includes bundled open-source font licences under `app/src/main/res/raw/`.

## App website

The standalone download site is `rachel-english.apps.bluegrain.org`, hosted by
GitHub Pages in this repository. Its complete editable source and screenshots
live in `site/`; `scripts/site.py` verifies the published signed APK and renders
the page. The app's release workflow deploys it through `publish-site.yml`.
See [website operations](RELEASE.md#download-website) to edit, preview or publish.
