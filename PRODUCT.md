# Rachel English

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Enrolled Rachel’s English Academy learners studying on Android, including short practice sessions and travel without internet. This is inferred from README.md and the existing implementation; the setup question was offered during initialization and had no answer before work continued.

## Product Purpose

Help learners resume their current lesson, listen and repeat, practise with recordings and quizzes, and return to saved courses without a connection.

## Operating Context

Native Kotlin / Jetpack Compose app, Android 8 and later. Learners sign in on the Academy’s first-party page. Courses, outlines, learning history and supported downloaded content remain account-scoped on the device. The companion is unofficial. GitHub distributes signed APKs; Google Play is not configured.

## Capabilities and Constraints

- Preserve My Dashboard, Essentials, Daily Plan and All Courses.
- Save opened courses before selected courses, then other enrolled courses when automatic saving is enabled. Defaults are Wi-Fi, supported video and a 5 GiB limit.
- Preserve native audio/video, captions, phrase soundboards, local recording and supported quiz practice.
- Clearly distinguish local completion and practice from official Academy progress. Academy write-back is unavailable.
- External activities and unsupported media need internet. Never label incomplete content as completely available offline.
- Preserve accounts, downloads, recordings, progress, database compatibility and the release signing identity.

## Brand Commitments

Existing Academy names, imported educational content and original covers remain recognizable. Preserve the green family and bundled licensed Montserrat and Source Sans fonts while improving the native presentation. These constraints come from the existing design documentation and are assumptions pending user correction.

## Evidence on Hand

README.md, DESIGN.md, UI_PLAN.md, SOURCE_CAPABILITIES.md, synthetic instrumented UI tests and opt-in ShowcaseCaptureTest. Showcase content is original sample material and must remain labelled as such on the public website. No paid course packages, user profiles or credentials belong in public captures.

## Product Principles

- Resume study with few decisions.
- Keep learning available during network failure.
- Make offline coverage and recovery understandable.
- Protect recordings and study history during removal and sign-out.

## Accessibility & Inclusion

Support TalkBack labels and headings, system font scaling, keyboard insets, phone and tablet windows, at least 48 dp touch targets, and sufficient contrast in light and dark appearances. Do not communicate status through color alone.
