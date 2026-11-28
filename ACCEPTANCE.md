# Personal Android build acceptance

Verified on 28 November 2026. The installable personal build is ready for use on Android 8.0/API 26 or later. It was built and exercised on a dedicated Android 16/API 36 emulator. No credentials, session, enrolled library, or downloaded course material is embedded in the APK.

## Deliverable

- [Installable APK: version 0.1.0](artifacts/rachel-english-0.1.0-debug.apk) — a signed debug build for personal installation, approximately 26 MB.
- [SHA-256 checksum](artifacts/SHA256SUMS).
- Package: `com.rachelenglish.companion`.
- SHA-256: `aaf8bbc69df90c9a639059ecc52f6f07c698431dec50023a091b66500ead091c`.

Sign in through the Academy page after installation. Open a course to save its available materials in the background. Configure saving and remove unwanted courses through Settings & Help → Manage offline courses. Check saving has finished before travelling offline. Build and installation instructions are in [README.md](README.md).

## Background saving update verification

The packaged APK includes automatic course preparation, settings-only download management, and persistent removal exclusions. Build, unit tests (58 passed), Android lint (no errors), and signature verification pass. The Android 16 emulator suite reports `OK (45 tests)`: 42 executed cases passed and three live-account cases were skipped by assumption. New checks cover hidden download controls during study, configuration callbacks, confirmed course removal, explicit saving after removal, durable exclusions after restart, deduplication, shared-file retention, and respecting manual pauses. See [build evidence](artifacts/verification/background-saving-build.log) and [device evidence](artifacts/verification/background-saving-device-tests.log).

The real-account and network-disabled media evidence below was collected before this interaction update; those live checks were not repeated for the updated APK.

## Earlier executed checks

| Check | Observed result |
| --- | --- |
| Build and Android lint | `assembleDebug`, `assembleDebugAndroidTest`, `testDebugUnitTest`, and `lintDebug` pass. Lint has no errors; advisory warnings remain, including pinned dependency versions and deliberately bundled font licences. APK signature verification passes. |
| Unit tests | 55 pass: 23 source parsing/video resolution, 26 transfer/dependency/integrity, 4 quiz grading, and 2 media-fallback text cases. |
| Standard device tests | 35 executed cases pass: 5 repository, 3 asset-replacement recovery, 8 lesson/media/practice, and 19 library/download/account UI cases. The runner reports `OK (38 tests)` because the three opt-in real-account cases are also discovered and skipped by assumption in this run. |
| Actual Android sign-in and library | The first-party login works. The live import contains 44 enrolled courses and 7,004 lessons, including native MP4 and a real timed VTT caption track. |
| Complete real section download | Nine lessons from a quiz-containing Essentials section, plus one adjacent normal/slow soundboard, reach Ready. The package has 76 required assets and 78,620,614 downloaded bytes. |
| Real pause/resume | A WorkManager transfer pauses after 25,077 bytes. A second Room repository confirms the committed PAUSED state, bytes remain stable, and resume reaches Ready. |
| Actual offline cold start | After force-stop, airplane mode, Wi-Fi off, and mobile data off: the library and package restore, all 76 required files pass SHA/length checks, an actual video frame decodes, Media3 plays video/audio and normal/slow clips, captions load, and native quiz questions persist. The test asserts that no internet-capable network exists. Repeated successfully against the final APK. |
| Actual replacement interrupted by process death | A visible Video Redownload action starts replacement of a shared real video. The app is force-stopped with 40,960 partial bytes. Cold launch resumes work; both affected selections return to Ready, the unique stored material total returns to 75.0 MiB, and partial files disappear. Another network-disabled cold start verifies all 76 files and actual playback afterward. |
| Persistence and scale | A synthetic 7,004-lesson library larger than Android's 2 MiB cursor window survives cold reopen, including Unicode. Legacy schema migration preserves assets/content/study work. Repeated position writes do not rewrite unchanged asset rows. Account switching isolates retained work; material removal preserves recordings/history. |
| Native media and practice | Device tests exercise real local audio/video/captions, seek and fullscreen controls, seek capability gating, actual microphone files, failed-save recovery, internal lesson links, durable quiz answers/results/retry, and device-only completion behaviour. |
| Control and layout checks | All 67 interaction groups have actual implementation mappings. Tests cover search/clear, section state, selection, storage validation/recovery, unique file repair targets, confirmation, and exact shared dependency removal. Manual real-account checks cover dashboard → Downloads → course search → offline video and lesson selection, notification permission, and large-text landscape layout. The observed status-inset overlap was fixed. |

These tests never submit an official quiz attempt or change official Academy completion. The app labels local practice and completion accordingly.

## Capability boundaries

Supported ordinary MP4/MP3, captions, teaching images/text, soundboard clips, and verified native quiz formats can be saved privately. The website's source export-button flag is retained separately from the app's private playback capability. Protected or unsupported sources keep an online fallback. Community, live events, external forms, billing/account pages, and unsupported embeds require internet.

Official progress write-back is unavailable. Completion, quiz practice results, playback position, and recordings remain device-local and account-scoped. The app does not publish, share, or export downloaded school media. The optional local practice-time log is omitted rather than exposing an unimplemented Save control.

The internal Academy interfaces can change. Broader phone/vendor coverage, full TalkBack traversal, permanent microphone-denial settings round trips, and every metered-network/session-expiry edge branch have not all been manually exercised. Their implemented paths and remaining verification limits are identified in [UI_CONTROL_AUDIT.md](UI_CONTROL_AUDIT.md). Store publication and multi-user distribution are outside this personal build.

## Evidence

The workspace contains synthetic fixtures only. Real course content and markers remain in the dedicated emulator's private app storage. A copy of the execution logs and unit-test totals is included in [artifacts/verification](artifacts/verification/). Original logs are retained locally at:

- `/tmp/rachel-final-build.log`
- `/tmp/rachel-device-tests.log`
- `/tmp/rachel-connected-tests.log`
- `/tmp/rachel-final-offline-tests.log`
- `/tmp/rachel-interrupted-download.log`
- `/tmp/rachel-recovery-offline-tests.log`
- `/tmp/rachel-packaged-offline-tests.log`

See [DESIGN.md](DESIGN.md), [UI_PLAN.md](UI_PLAN.md), [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md), and [SOURCE_CAPABILITIES.md](SOURCE_CAPABILITIES.md) for the product, interaction, engineering, and source decisions.
