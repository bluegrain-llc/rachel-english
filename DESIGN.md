# Android app design description

Status: product design and implementation decisions, updated after authenticated source investigation on 28 November 2026. Read this first, followed by [UI_PLAN.md](UI_PLAN.md) and [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md). [UI_CONTROL_AUDIT.md](UI_CONTROL_AUDIT.md) separates code coverage from verified behaviour.

Build an Android companion for studying enrolled Rachel's English Academy courses, downloading video, audio, and practice materials, and watching and practising without a connection. Keep the Academy's course structure, language, lesson sequence, and visual identity. The initial delivery is for one student's account; distribution to other students remains a separate scope decision.

## Background offline saving update

The current download interaction supersedes the original manual download entry points described below and in the earlier UI plans. Automatic saving defaults to all enrolled courses, with opened courses first, explicitly selected courses next, and remaining enrolled courses last. Opening a course raises its pending priority and yields lower-priority transfers without discarding partial files. Available videos default to enabled, with Wi-Fi only and a 5 GiB limit. Background filling pauses when capacity is reached and can resume after a limit increase or course removal. Existing selections cover their lessons even when paused or failed, so navigation does not duplicate them or resume manual pauses.

Settings & Help supports manual saving (automatic saving off), opened and selected courses only (all-enrolled saving off), or prioritized saving of all enrolled courses. It also contains video inclusion, network/storage preferences, and Manage offline courses. Management groups all saved selections by course, reports full-lesson offline coverage, allows explicit saving, confirms whole-course removal, and keeps transfer/repair details one level deeper. Removal persists an account-specific exclusion before deleting files, retains dependencies of other courses, and preserves recordings and study history. Explicit saving clears the exclusion, promotes background work to a manual selection, and retries incomplete plans. Disabling automatic saving pauses its active tasks; enabling it resumes only tasks paused by that setting. Android's foreground transfer notification remains silent. The complete imported library and curriculum remain local; startup validation checks both lesson metadata and required asset registrations before retaining a Ready status.

## What the investigation established

The signed-in website has three main learning collections: Essentials, Daily Plan, and All Courses. Its dashboard emphasises My Current Lesson and My Latest Activity. The lesson player combines a curriculum, lesson content, and Complete & Continue.

| Inspected area | Observed behaviour | Design consequence |
| --- | --- | --- |
| Essentials Module 1 | 90 lessons, 12 sections; 28 video, 22 audio, 37 text, 3 quiz items | Preserve mixed lesson types and their order. A text item can contain an interactive soundboard. |
| Daily Plan Unit 1 | 45 lessons across 9 sections | Display the Daily Plan as its actual units and sections. |
| Pronunciation Foundation and Consonants | Mixed text, audio, and video; Consonants also has quizzes | Keep one lesson framework across collections. |
| Soundboard sample | 12 phrases with separate normal and slow MP3 recordings | Preserve phrase order and both original recordings. |
| Repetition audio sample | Visible Download action and download-enabled metadata | Support offline audio. A 1 KiB range request succeeded; the full sample is about 28 MiB. |
| Website video export controls | Six sampled videos have the website's download/export button disabled | Preserve that source flag separately; it does not determine whether an ordinary playback source supports private in-app caching. |
| Native video playback source | The inspected original viewer exposed ordinary unprotected, public, completed Wistia MP4 variants; a normal range GET returned HTTP 206 with video/mp4 | Resolve supported native playback sources and save selected video inside the app for offline watching. Protected or unsupported sources retain the original online viewer fallback. |
| Timed captions | A declared caption language's normal VTT endpoint returned a WEBVTT document with real cue timestamps | Attach actual timed tracks when available; a plain transcript is not a timed caption track. |
| Quiz sample | Five questions, choices, explanations, and embedded audio are structured data | Import supported question types, their media, and verified grading information for native offline practice. |
| Recording challenge | Instructions to record, listen, and reflect | Provide local recording and comparison playback. |
| Daily Plan Unit 9 | Multimedia items include an embedded Google Form | External forms remain online; local practice logging is a separate function. |
| Progress instructions | Completion is explicitly saved with Complete & Continue | Opening, downloading, or playing a lesson must not silently complete it. |
| Community | Separate Circle website | Open the existing community online. |

These are representative source checks, not an audit of every video or proof of Android offline playback. Read-only library discovery subsequently found 44 enrolled courses and 7,004 curriculum items. The [source capability report](SOURCE_CAPABILITIES.md) records the scope and native-video evidence. No quiz answers were submitted and no Complete & Continue controls were pressed during source investigation. Opening lessons may update the website's activity records or initialise a quiz attempt.

## Visual design

Use the website as the reference, with small changes for Android touch interaction:

- White content surfaces, light grey curriculum panels, thin dividers, restrained shadows, and the original course covers when available.
- Dark green headings and primary actions. The dashboard's measured colours include dark green `#0E3327` and bright green `#71D343`. Use bright green for accents with readable dark text, rather than small white text.
- Match the lesson player's measured slate text `#36394D` and curriculum background `#F2F3F5`; keep its typography distinct from the dashboard rather than applying the dashboard style everywhere.
- Montserrat on dashboard and collection screens; the Source Sans family in the lesson player, matching the inspected website's typography. The implementation bundles licensed Montserrat and Source Sans 3 resources for offline use.
- Keep familiar labels: My Dashboard, Essentials, Daily Plan, All Courses, My Current Lesson, My Latest Activity, Go to Dashboard, and Complete & Continue.
- Preserve educational illustrations, transcripts, emphasis, lists, and phrase tables when they convey lesson content. A large dashboard welcome illustration becomes a compact welcome block so the current lesson is easy to reach.
- Support large text, screen readers, system insets, and touch targets of at least 48 dp. Meaning must not depend on colour alone.

Phones use a single content column and a curriculum drawer, like the website's mobile lesson player. Tablets and wide windows show the curriculum beside the lesson; the current adaptive threshold is 840 dp. A compact dark green native header keeps the Academy name and navigation available. There is no new bottom navigation system to learn. Large-text and landscape fit remain explicit verification requirements.

## Navigation and information architecture

The main navigation contains My Dashboard, Essentials, Daily Plan, All Courses, Downloads, Community, Live Events, and Account & Help. Downloads is the principal addition to the website's learning navigation.

The lesson player has its own curriculum drawer. It contains Go to Dashboard, the course title and progress, lesson-title search, expandable sections, and lesson rows. On a wide screen this becomes a persistent left panel.

Community and Live Events open their existing website destinations. Account & Help contains the Academy website, account, subscription, and support links plus the app's download preferences and sign-out action. Ancillary website pages remain reachable through Open Academy website; do not manufacture native instructor, promotions, or billing screens without verified destinations and data.

Navigation preserves the selected collection, expanded section, list position, lesson scroll position, and playback position. Android Back dismisses an overlay first, then returns through the navigation history. Go to Dashboard is an explicit shortcut, independent of Back.

## Core learning behaviour

### Courses and lessons

Import stable course, section, and lesson identifiers, titles, ordering, content types, prerequisites, and release/access state. Keep the website's displayed labels, even when a source slug has an unexpected name. Search uses the imported titles and works offline for indexed courses.

Course cards open their current or first eligible lesson. A labelled Course contents action opens the overview. The overview presents the full ordered curriculum and a Download materials action. Already indexed but unavailable lessons remain visible with a reason; cached titles must not imply access.

### Watching and listening

Selected supported videos and audio play from app-private local storage after download, including after an offline restart. Native video uses a validated ordinary MP4 playback source and actual VTT tracks when present. Online playback uses the same native source when supported, with the original lesson viewer as a fallback. There is no video share/export action, DRM bypass, or change to the website's export controls.

Audio has play/pause, seeking, elapsed/duration time, speed selection, and repeat. Video has native playback, seeking, fullscreen, and controls for provided timed captions. Existing repetition tracks keep their built-in pauses and repetitions. A user's added repeat setting defaults to off.

Only one audio source plays at a time. Background lesson audio has Android media controls and an in-app mini-player only while playback exists. Normal lesson navigation pauses video; background video playback is outside the initial scope.

### Soundboards and recording

Show phrase text followed by Normal and Slow playback controls. Slow uses the supplied slow recording. Tapping a playing clip stops it; tapping another clip stops the first and starts the selected clip. Optional repeat is an explicit setting, not an automatic behaviour change.

A Record yourself action opens a focused recording panel associated with the current lesson or phrase. It offers record, stop, listen to original, listen to recording, and delete. Request microphone access when Record is first used. Recordings remain on the device unless the user explicitly exports one. No automatic upload or invented pronunciation score is shown.

### Quizzes

Supported quizzes retain question order, wording, media, choices, and explanations. Selecting an answer enables Confirm; confirmation records the local answer and shows available feedback. Next advances to the following question. Finish practice saves a local result. Retry creates a new local attempt without deleting previous results.

Official quiz submission, grades, certificates, and prerequisite fulfilment are distinct from local practice. Unsupported quiz types open the original lesson online. Offline quizzes require the complete question package and all required media.

## Download behaviour

Allow selection by lesson, section, or course. Audio and practice materials are the base selection. When selected lessons include video, offer Include videos where offline playback is available without requiring each video to have been opened first. This is the user's download intent; the planner resolves each video's actual capability before transfer and reports any unavailable portion. Display selected lesson counts and known size or Size not yet known, then the verified resulting coverage.

A download follows Queued → Downloading → Ready, with explicit Paused, Failed, Needs sign-in, and Waiting for Wi-Fi states. Ready means every required asset for the resolved selection is present and validated. If video was omitted or a compatible source could not be resolved, say which materials were saved and which remain online. Never describe a partial course as fully available offline. Website download-button settings are not used as a blanket offline-video restriction.

Use Wi-Fi only by default, with an explicit per-download override. Downloads support progress, pause/resume, cancellation, retry, and removal. Protect downloaded lessons from ordinary streaming-cache eviction. Include course artwork and learning dependencies when saving a selection. Shared assets are deleted only when nothing else references them. Removing course materials does not delete recordings or learning history. The selection dialog scrolls its information and lesson list while keeping its action footer reachable.

If storage runs out, pause and explain the required action. If a URL expires, refresh it through the authenticated source before retrying. A `HEAD` probe failed for the sample CDN file while a range `GET` succeeded, so size detection and resumability must not depend on `HEAD` support.

## Offline and progress rules

The app must cold-start into downloaded learning content in airplane mode. Cached content does not wait for login or a network timeout. Online-only actions explain that internet is needed; they do not fail silently.

Store explicit local completions, playback positions, recordings, quiz attempts, and practice logs immediately. Complete & Continue records local study completion and moves to the next eligible lesson. At the end of a course it opens the course overview with the actual completion result.

Maintain the imported Academy progress separately from local study progress. Label device-only changes On this device. A Pending Academy sync indicator is allowed only after a working write-back integration exists; unavailable sync must say Academy sync unavailable. Preserve the website's quiz and prerequisite rules for official completion. Downloads and local quiz practice do not automatically satisfy them.

If official synchronisation becomes available, send explicit user actions through a durable queue, deduplicate retries, and reconcile remote changes without silently erasing local work. Do not treat network loss as sign-out or erase downloads because a session cannot be refreshed offline. Download retention after entitlement expiry must follow a verified school policy rather than an invented expiry period.

## Every visible control has a purpose

Every control specified in [UI_PLAN.md](UI_PLAN.md) must have a real handler, meaningful state, and visible outcome. In production, omit optional controls whose capability is unavailable. Retain a disabled control only when its reason is useful and shown beside it.

No mock progress, fabricated course counts, decorative charts, dead search fields, placeholder notifications, empty social feeds, or unsupported download buttons. Educational images and course artwork are content, not evidence of an implemented feature. Errors offer an action that can actually recover the current condition.

## Integration boundaries

The authenticated website provides readable course-player JSON and structured lesson resources. The current implementation uses the real first-party WebView session for this personal account connector. It verifies the parsed account identity before importing courses; cookie presence alone is insufficient. These are internal website endpoints, not a stable public API contract, so failures must remain recoverable and cached learning must remain available.

Thinkific's documented OAuth integration requires installation on the school before students can authorise it. That remains an alternative if school cooperation is available, rather than a prerequisite invented for personal website-session access. The Android sign-in, refresh, and offline-return journeys must be verified against the actual build. A desktop export/import path would not fulfil direct in-app downloading by itself.

The source keeps the website's video-export flag as `sourceVideoDownloadEnabled`, separate from `downloadableVideo`, which describes a verified private native playback/cache source. Resolve only ordinary supported unprotected media and real caption tracks, keep files inside the account-scoped app storage, and retain an honest fallback when resolution fails.

The Academy's terms restrict redistribution and use of its branding. This design remains personal account access; a public product requires a separate agreement. Official progress writes and external form submission remain separate capabilities and are not inferred from successful local practice.

## Design acceptance criteria

1. A website user recognises the collections, curriculum, lesson content, and completion action without learning a new course hierarchy.
2. Every visible control is covered by the interaction inventory and has loading, unavailable, error, and success behaviour where relevant.
3. A complete selected study section containing supported video, audio, teaching text/images, soundboard variants, and supported quiz media can be downloaded, opened after an app restart in airplane mode, watched, practised, and completed locally.
4. Offline video playback, seeking, fullscreen, and supplied timed captions are verified using real downloaded assets. Any unavailable video and external forms are clearly distinguished from downloaded content; one successful sample does not establish every source variant.
5. Official Academy completion is never represented by an unsynchronised local practice result.
6. No credentials, cookies, tokens, or copied paid course packages are stored in this repository.

## Reference sources

- [Academy dashboard](https://www.rachelsenglishacademy.com/enrollments) and authenticated lesson pages inspected in the separate research browser.
- [Essentials Module 1 public curriculum](https://www.rachelsenglishacademy.com/courses/accent-essentials-1).
- [Academy overview and downloadable audio](https://rachelsenglish.com/academy/).
- [Academy terms](https://www.rachelsenglishacademy.com/pages/terms).
- [Thinkific OAuth authorisation](https://support.thinkific.dev/hc/en-us/articles/4422658129175-OAuth-Authorization).
- [Thinkific mobile FAQ](https://support.thinkific.com/hc/en-us/articles/10114502955671-Mobile-App-FAQ-Frequently-Asked-Questions): downloadable individual materials are distinct from full offline course delivery.
- [Current source capability report](SOURCE_CAPABILITIES.md): enrolled catalogue, native MP4/VTT evidence, source flag separation, and verification boundaries.
