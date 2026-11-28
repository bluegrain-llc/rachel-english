# Android implementation plan

Read after [DESIGN.md](DESIGN.md) and [UI_PLAN.md](UI_PLAN.md). The design defines the product; the UI plan defines the controls. This document orders the engineering work needed to make them real. The implementation now lives in `app/`. See `ACCEPTANCE.md` for executed checks and `UI_CONTROL_AUDIT.md` for the control inventory. This document retains the engineering sequence and records the final implementation choices.

## Delivery scope and unresolved capabilities

The first delivery is a personal Android companion for the enrolled account: website-like navigation, course content, downloadable audio, soundboards, supported quiz practice, local recording, and local study progress. It must continue working after a cold launch without internet.

Full offline video is included. Further investigation separated the website export-button flag from native playback capability: the enrolled viewer exposes ordinary public, unprotected progressive Wistia MP4 sources and timed VTT captions. These are privately cached for the personal companion; protected sources remain online-only. External forms and the Circle community remain online destinations.

Direct Android account access, soundboard parsing, and supported quiz grading have implementations and focused tests. Official progress write-back remains unavailable; study completion and practice grades are local and labelled accordingly. A documented Thinkific integration requires installation on the school; an ordinary student cannot install it alone. The observed website course-player endpoints are technically useful but are internal and can change.

## Proposed technical structure

Implemented with Kotlin 2.2.21, Jetpack Compose, coroutines/Flow, Room 2.8.3, Media3 1.8.0, WorkManager 2.10.5, OkHttp 4.12, and Jsoup 1.21.2. AGP 8.13.2 targets SDK 36; minimum Android is 8.0/API 26. Preferences are stored transactionally with account-local state in Room.

| Component | Responsibility |
| --- | --- |
| Compose screens and observable repository state | Implement the exact screens and interaction IDs in UI_PLAN.md; observe local state. |
| Room | Account-scoped library metadata, lesson ordering, local progress, quiz attempts, recordings, asset references, download plans, and any verified sync outbox. |
| Account-local Room state | Download network preference, storage limit, and small UI preferences. |
| Academy source adapter | Authentication boundary, enrolled course discovery, content decoding, temporary media URL resolution, and per-lesson capabilities. |
| Media3 player and media session | Local/online playback where sources are supported, saved positions, background audio, and Android media controls. |
| WorkManager and resumable OkHttp transfer engine | Persistent media transfers with range/validator checks, SHA-256 validation, atomic publication, private files, and reconciliation. |
| Asset importer | Fetch teaching text, images, soundboard clips, quiz resources, and other non-media dependencies; validate and publish complete packages. |
| WorkManager | One durable task per selected lesson package, bounded sequential transfers, foreground notification, network constraints, and restart reconciliation. |
| Platform recording APIs | Microphone capture, interruptions, local take files, and playback comparison. |

Start with one Android application module and clear `data/source`, `data/local`, `data/download`, `domain`, and `ui` packages. Add modules when build size or ownership requires them, rather than scaffolding empty modules.

The dependency direction is UI → repositories → local storage/source adapters. Screens render the local database and files, including while refresh is running. A network failure must not make existing local content disappear. Android's [offline-first architecture guidance](https://developer.android.com/topic/architecture/data-layer/offline-first) describes this approach; [Media3 download guidance](https://developer.android.com/media/media3/exoplayer/downloading-media) covers persistent media transfers.

## 0. Prove the integration before building the full UI

1. Prove authentication on a real Android device. Use a supported school-installed OAuth flow if available; otherwise validate a personal website-session flow with session refresh and expiry handling. Browser/Custom Tab cookies are not automatically interchangeable with WebView cookies.
2. Read the enrolled collections and one full course using that session. Preserve the distinction between the curriculum lesson ID and its typed resource ID. Observed resources include `Lesson`, `Audio`, `HtmlItem`, `Quiz`, and `Iframe`.
3. Retrieve a lesson's metadata, audio URL, soundboard structure, quiz package, and images. Report download capability from actual fields and content, never from file-extension guesses or the presence of a streaming URL.
4. Verify an entire representative audio download, an interrupted/resumed transfer, and local playback. The investigation only read a 1 KiB range; it did not establish whole-file offline playback. The successful sample response was `206 Partial Content`; a `HEAD` request failed, so implement size discovery with a range-GET fallback.
5. Parse the sample soundboard into phrase/normal/slow relationships. Verify every clip and image dependency, then prove playback with networking disabled.
6. Decode the sample quiz's choice/credit format and grading rules. Confirm that all question media and explanations can be represented. Do not submit an official quiz attempt while developing read/import behaviour.
7. Record the supported route for video downloads and progress writes. If either remains unavailable, set its capability to unavailable and keep the limitation explicit.

Deliverable: a capability matrix backed by device results and minimal sanitised contract fixtures. Never commit account credentials, session cookies, tokens, copied course media, or full paid lesson text. Synthetic fixtures should reproduce the structure needed for testing.

Exit condition: direct Android access plus one audio/soundboard/quiz package works. If device authentication fails, assess desktop export/import as a fallback and explicitly record that it changes the direct-download experience. Do not build the rest of the app around an unproved login assumption.

Implement U1–U3 from UI_PLAN.md against this proven flow. Never store the account password. Keep OAuth tokens protected with Android Keystore-backed storage when applicable; keep website cookies within the app-owned session mechanism and scope their use to the Academy origin. Validate resolved media destinations and never forward Academy credentials to a media CDN or arbitrary lesson link. A website change should produce a recoverable source error, not an empty successful import.

## 1. Establish the local data model and navigation shell

Create the build, application structure, fonts, colours, spacing, and adaptive shell from DESIGN.md. Implement real routing and Back handling before introducing screen controls. Build the dashboard/menu and curriculum panel as distinct contexts.

Persist these concepts:

- Account/source identity and last successful library refresh.
- Collection → course → section → lesson, preserving stable source IDs and ordering.
- Typed lesson payloads and capability flags: stream, download, offline practice, external-only, official completion write, and access/release restrictions.
- Asset and lesson-asset relationships, asset version/content identity, local paths, bytes, and readiness.
- A download plan with selected lessons/categories, dependencies, transfer references, and aggregate coverage.
- Local completion events and current lesson, separate from the imported Academy progress snapshot.
- Playback position, local quiz attempts, recording takes, and local practice logs.
- A sync outbox only for operations with a verified remote implementation.

A media URL is a temporary locator, not a stable primary key. Deduplicate by source asset identity and variant/revision, then record a content digest where appropriate. Namespace all state by account and source.

Deliverable: working navigation and locally stored library data from the proven adapter. During development, synthetic fixtures may populate a development build, but they must not appear as a signed-in user's real course library.

## 2. Implement the website-like library and lesson reader

Implement N1–N5, D1–D3, C1–C3, O1–O5, and the navigation/content portions of L1–L6 from UI_PLAN.md.

Build My Dashboard with the actual current lesson and recent activity; Essentials, Daily Plan, and All Courses with imported order; and the course overview/curriculum with real expansion, search, selection, and access states. Use actual covers when available and labelled fallbacks when absent.

Render lesson text and teaching images in their source order. Parse known interactive patterns into native components. Use a sanitised local HTML renderer only where necessary, with app-controlled local asset resolution. Keep login/original-website views separate from downloaded content. Do not execute arbitrary imported scripts or enable unrestricted file access to reproduce a soundboard.

Resolve internal course links using imported stable identities; preserve the original URL as an online fallback. Unsupported embeds display their title and working Open original lesson action. Implement the actual Community, Live Events, account, subscription, and support links.

Deliverable: a user can sign in, find a course, open a lesson, search its curriculum, navigate back, and resume the same place. Every rendered action has its real handler; unsupported optional actions are absent.

## 3. Implement playback and reliable downloads

Implement M1–M6 and T1–T13, plus L3 and download preferences A3–A4. Use the platform's current foreground-service and background-execution requirements for the selected target SDK; transfers must persist progress and tolerate suspension rather than assuming unlimited background runtime.

For downloads:

1. Resolve the selected lesson capabilities into a dependency graph: text, images, audio variants, quiz media, and any enabled video sources.
2. Calculate known size and coverage before queueing. Represent unknown size honestly and enforce storage limits incrementally.
3. Queue bounded sequential transfers in a WorkManager task. Room owns selection, state, and package readiness; the resumable OkHttp engine owns finite-file transfer. Reconcile files and persisted state on process restart rather than trusting an in-memory callback.
4. Write partial data separately from published ready material. Validate transfer completion, expected length where available, basic readability, and local integrity before publishing readiness atomically.
5. Handle range-resume correctly: a `200` response to a resumed request restarts the file; a `206` response must match the expected offset. Changed validators or changed source versions restart the affected asset. An expiring URL is re-resolved through the source adapter.
6. Maintain reference counts so cancelling one plan or deleting one course does not remove assets used elsewhere.
7. Reconcile partial failures at lesson/capability level. Audio ready does not imply video ready, and metadata ready does not imply soundboard ready.
8. Keep downloaded assets out of an evictable streaming cache, account for actual disk usage, and expose meaningful pause/retry/removal controls.

For playback, use the local asset first when ready, retain positions, support audio focus and headphone disconnection, and avoid overlapping sounds. Supply a real Android media notification for active background audio. Use the original video viewer when a native source has not been validated.

Deliverable: one full selected audio/practice section downloads, survives process death, and works after a cold start in airplane mode. A course's download status accurately reports any streaming-only lessons.

## 4. Implement soundboards, recording, and local quizzes

Implement S1–S3, R1–R6, and Q1–Q8 using the verified content forms. Q8 is optional and is omitted from the UI until its local storage and history are implemented.

Soundboards preserve all phrase labels, ordering, normal/slow variants, and source teaching notes. Add stop/selection/repeat state without rewriting the supplied slow recording through generic speed changes.

Recordings belong to a lesson or selected phrase. Finalise files safely, handle interrupted capture and permission denial, and keep original playback separate from microphone recording. Store takes outside removable downloaded-material folders. Deleting downloads must not delete takes.

For quizzes, support only verified question types and grading semantics. Persist question position and choices locally. Grade locally only where the available package establishes correct grading; otherwise use the online original. Distinguish local practice results from official results throughout the UI.

For external forms, implement a working online link. The optional local practice-time log has its own storage and Save action; it never claims to submit Google Forms.

Deliverable: a complete offline practice session with normal/slow clips, a real saved recording, a resumable quiz attempt, and honest local results.

## 5. Implement completion, reconciliation, and account lifecycle

Implement L4 and A1–A6 fully. Local Complete & Continue must durably store the action before moving to the next eligible lesson. Do not infer completion from downloading, watching, or opening a lesson.

Import remote progress as a separate snapshot. If official write-back is still unavailable, label local changes On this device and show Academy sync unavailable; do not leave a fictitious pending sync spinner.

If write-back is proven, introduce a durable outbox with operation identities, authentication recovery, bounded retries, and duplicate detection. Inspect remote state after an uncertain write before replaying it. Reconcile remote completions without losing newer local study history. Validate source prerequisite and quiz rules before enabling official completion writes. Test these writes only through an agreed test account or an explicitly selected real completion action, not as an invisible side effect of UI testing.

An offline session-refresh failure leaves local learning available. Explicit sign-out clears session credentials and isolates retained files by account. Confirm deletions and do not erase recordings/history as a side effect of removing course materials. Apply any entitlement-expiry rules only after the school's policy is established.

Deliverable: local learning state remains correct across offline use, restarts, session expiry, and reauthentication; any official state shown is backed by verified server behaviour.

## 6. Verify the complete UI and prepare the Android build

Use the UI_PLAN.md interaction IDs as the acceptance inventory. Record the implementation location and a verification result for each visible control. Optional unsupported controls should be absent; required unavailable content should have a meaningful explanation and working recovery path. A screenshot alone does not verify a control.

Run focused automated tests for the risky behaviour: source decoding, mixed lesson IDs, dependency completeness, range-resume, shared-asset removal, progress separation, and quiz-attempt persistence. Use Android UI/device checks for playback, recording, permission handling, focus, Back, and recovery. Avoid tests that merely mirror layout code.

Required acceptance journeys:

| Journey | Pass condition |
| --- | --- |
| Website familiarity | The same Essentials module, Daily Plan unit, lesson order, curriculum state, and completion action are easy to recognise against the reference site. |
| All controls | Every currently visible interaction ID performs its documented action; no placeholder data or dead targets. |
| Offline cold start | Restart the app in airplane mode; open a downloaded section, read images/text, play every required clip, record, practise a quiz, and save local completion. |
| Interrupted download | Lose connectivity, change network, kill the process, and restart; completed assets survive and unfinished ones resume safely. |
| Storage and integrity | Low storage pauses transfer; corrupt/missing files are never advertised ready; removal preserves shared assets and recordings. |
| Session expiry | Existing offline content works; online work requests reauthentication without discarding lesson state. |
| Quiz/progress honesty | A local result is visibly distinct from an official grade/completion, including after reconnecting. |
| External content | A Google Form and Circle destination open online and explain their unavailable state offline. |
| Accessibility and adaptation | Large text, screen reader, portrait, landscape, wide windows, system insets, and Back preserve usable controls and readable content. |
| Full offline video | Pass only after an enabled/approved source downloads and plays after restart in airplane mode. Otherwise report this requirement as unresolved. |

Produce an installable test APK and a concise capability report. Keep signing material and session data outside source control. Public store publication, school branding rights, and a multi-user service are separate work from this personal companion delivery.

## Milestone order

1. Integration proof and final capability matrix.
2. Real library, navigation, course reader, and website visual match.
3. Reliable audio/practice downloads and offline playback.
4. Complete soundboard, recording, and supported quiz experience.
5. Local completion and any verified official synchronisation.
6. Complete interaction verification and installable build.

The five-agent assignment is recorded in AGENT_PLAN.md. Build, control, source, transfer, and real-account device evidence is recorded separately so a passing synthetic test is not presented as proof of a live offline journey.

## Technical references

- [Android offline-first architecture](https://developer.android.com/topic/architecture/data-layer/offline-first).
- [Media3 media downloads](https://developer.android.com/media/media3/exoplayer/downloading-media).
- [Media3 DownloadService](https://developer.android.com/reference/androidx/media3/exoplayer/offline/DownloadService).
- [Thinkific OAuth installation, student roles, and PKCE](https://support.thinkific.dev/hc/en-us/articles/4422658129175-OAuth-Authorization). Do not embed a client secret or site-wide admin credential in the APK. Resolve any refresh-token requirement through a supported flow.
- [Thinkific stable GraphQL API](https://support.thinkific.dev/hc/en-us/articles/22111777531415-GraphQL-API-Introduction). Use the stable interface for a supported production integration and verify its actual fields/scopes; course download and progress-write capabilities must not be assumed.
