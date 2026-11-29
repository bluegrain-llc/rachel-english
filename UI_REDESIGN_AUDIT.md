# Android UI and user-flow review — 0.4.0

The subsequent [0.4.1 follow-up](UI_FOLLOWUP_VERIFICATION.md) records live-account and interactive TalkBack checks, their scope, additional label fixes and the inline video widget.

The review uses Impeccable 4.12.0's native Android guidance, the existing interaction inventory in UI_CONTROL_AUDIT.md, production Compose screens, synthetic interaction tests and emulator captures. The app is an Operate surface: learning tasks and native controls take priority over decoration.

## Findings addressed

| Finding | Change | Verification |
| --- | --- | --- |
| Dashboard gives course description, progress and actions similar weight | A green current-lesson surface puts the lesson and resume action first; recent activity remains secondary | Production dashboard capture; library UI tests |
| Offline management requires a trip through Settings | Direct dashboard and menu destinations; each indexed offline course has Open course | New dashboard/offline callback tests; MainActivity wiring inspection |
| Curriculum switches and course-return actions repeat screens in Back history | Replace the current lesson and return to existing course/dashboard destinations; stop video on navigation away | Six StudyNavigationTest cases; native video lifecycle test |
| Only the switch is actionable in preference rows | Make the whole labelled preference row a single switch action | Preference-label and existing preference callback tests |
| Quiz answers expose separate row and radio/checkbox actions | One selectable/toggleable row with selected state and a visible selected outline | Existing quiz persistence, grading, retry and rapid-selection tests |
| Application has only a light palette and fixed light lesson HTML | Explicit light/dark Material roles, themed lesson HTML and system-aware navigation bars | Dark emulator captures; HTML rendering tests |
| Lesson HTML ignores the Compose font scale | Derive reading size from system font scale and reload on appearance/scale changes | Large-text captures; retained reading-view resize test |
| Sign-in and long dialog text can overflow; audio controls share a rigid row | Scroll sign-in and dialog text; wrap audio controls; preserve video system insets | Large-text/landscape captures and existing dialog/media tests |
| Tablet content stretches to fill available width | Bound ordinary content, lesson reading, sign-in and recording measures; retain persistent navigation/curriculum | Tablet production-component captures |
| Embedded WebView drawing can cover quiz controls after wide-screen navigation | Clip the native reading view to its actual bounds | Multi-screen capture checks selected-answer pixels against the theme color |
| Search fields differ and offline search lacks a clear action | Shared search field, explicit clear controls and useful empty-state copy | Search filtering/clearing tests |
| Course cover is an unlabelled interactive image | Label the cover's lesson-opening action | Source accessibility inspection |
| Storage editor initially hides its current value in short windows | Put the value field before the explanatory copy, retaining scrolling and validation | Independent finish review and landscape recapture |
| Recent activity puts a course label above the lesson title | Put the actionable lesson first and course context below it | Independent finish review and dashboard recapture |
| Search-field border has weak contrast | Stronger semantic outline color in the light palette | Source contrast calculation and rendered captures |

## Screen and flow coverage

| Surface | Reviewed states and actions |
| --- | --- |
| Sign-in and Academy WebView | Initial screen, import failure/retry, close/back, loading/error wiring, keyboard insets; no live account login in this review |
| Dashboard and navigation | Current lesson, empty library, collection shortcuts, offline shortcut, recent activity, drawer and return history |
| Course collections | Populated/empty/search/no-results/clear, course start/resume and contents callbacks |
| Course contents and curriculum | Section expand/collapse, search/clear, lesson selection, completion/offline/access labels, selected-row semantics |
| Lesson player | Content loading/fallback wiring, native audio/video, seeking, captions, fullscreen, local completion, course return |
| Soundboard and recording | Normal/slow playback, repeat, permission/error recovery, original/take playback, save/discard/delete, empty saved takes |
| Quiz practice | Disabled confirmation before selection, selected/confirmed feedback, answer media, finish/result/retry and local-only scope |
| Offline management | Grouping, coverage, search/clear, course opening, save, removal confirmation and retained study data |
| Transfer details | Progress, pause/resume/retry, Wi-Fi/sign-in/storage recovery, file detail expansion and redownload callbacks |
| Settings and help | Automatic/manual/all-enrolled/video/Wi-Fi controls, storage validation, account/support destinations and sign-out retention |

Source inspection covers the routes and visible handlers. Synthetic tests verify the exercised callbacks, state transitions and local media behavior; they do not establish every remote Academy content variant or a complete manual TalkBack pass.

## Evidence and limits

- Debug app and instrumentation builds, 88 unit tests and Android lint pass. Lint reports zero errors; existing dependency/resource/style warnings remain.
- The full synthetic emulator suite reports 74 cases. Live-account and ordinary showcase cases remain opt-in and skip in the normal run.
- All 31 Python release/website tooling tests and all four responsive browser cases (320, 390, 768 and 1440 px) pass.
- The independent native finish review identified the storage-field ordering and recent-activity hierarchy issues above. Both were fixed and all 60 captures were refreshed. Its bounded verification returned `ship` for those fixes; this is not a claim of exhaustive manual device testing.
- A settled MainActivity cold-launch smoke check reaches the production sign-in screen successfully.
- ShowcaseCaptureTest renders original sample content using production components and an isolated account database. Public images have no enrolled user's profile, credentials or paid lessons.
- Render checks include phone light/dark, 200% system text, tablet layout, and landscape with 130% text. Captures are kept in ignored `.impeccable/review/`; public phone captures and their provenance are committed separately.
- Tests run on an Android 36 x86_64 emulator. The attached hardware refused installation with INSTALL_FAILED_USER_RESTRICTED. No live-account sign-in, official quiz submission, manual TalkBack session, foldable posture or hardware performance benchmark is claimed.
- Initial wide/landscape capture assertions assumed phone-only visibility. They were corrected to identify the actual heading and scroll the lazy course list. The same render review caught native WebView drawing outside its bounds and covering quiz controls; a real display pixel assertion now guards the selected-answer surface. Invalid early captures are superseded by the final review set. Android documents that embedded [AndroidView content needs explicit clipping](https://android.googlesource.com/platform/frameworks/support/+/e00249ed11e0fe15314bf26a2cc289ac58324060%5E%21/).

The historical 67-control inventory remains in UI_CONTROL_AUDIT.md. This document describes the redesign's additional review and does not replace the narrower evidence boundaries recorded there.
