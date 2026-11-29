# Follow-up verification — 0.4.1

Status: completed for the documented scope. The follow-up records the user's confirmed Impeccable settings, live-account checks, TalkBack interaction review and requested inline video widget.

## Confirmed product and workflow choices

The user confirmed the enrolled Academy audience, preserved branding and learning features, the focused and spacious practice-studio direction, and code-first as the standing workflow default. PRODUCT.md and the surface brief now record confirmed choices. `.impeccable/config.json` contains the code-first default.

## Live-account integration

An existing first-party session from the connected phone's older debuggable build was reused privately on an isolated Android 36 x86_64 emulator. The phone's app data and accessibility settings were not changed. This establishes authenticated account integration; it does not test entering a fresh password or every expired-session flow.

The completed 0.4.0 checks imported 44 courses and 7,004 lessons, resolved native video and a timed caption track, and saved nine real section lessons plus one soundboard. The transfer contained 76 required assets and 78,620,614 transferred bytes. WorkManager paused at nonzero progress, the persisted pause state was read through a separate Room instance, progress remained stable, and the transfer resumed to Ready.

A force-stop and actual network-disabled cold start verified all 76 required files, decoded a video frame, exercised Media3 video/audio/normal/slow playback and found the persisted quiz. Tests asserted that they made no completion writes. Opposite-mode tests are assumption-skipped: the connected run reports three cases with two executed; the offline run reports three cases with one executed.

The same isolated app was upgraded in place to the final 0.4.1 debug build. The authenticated library/native-video check passed again, and the network-disabled cold-start test again verified the retained downloaded package and actual media playback. This checks upgrade retention as well as the current playback implementation.

## TalkBack interaction method

This is an agent-driven interactive pass using native touch exploration, swipes and double-taps. Announcements are checked through the visible speech overlay and actual TalkBack utterance logs. It is not a human listening study or blind-learner usability study. The setup follows Android's [TalkBack testing guidance](https://developer.android.com/guide/topics/ui/accessibility/testing), including its developer speech-output option.

The isolated emulator uses F-Droid's [TalkBack for Partners build 2021-04-23](https://f-droid.org/en/packages/com.android.talkback/) (`com.android.talkback`) and [eSpeak 1.52.0](https://f-droid.org/en/packages/com.reecedunn.espeak/). The current phone's ARM-only TalkBack package cannot be installed as-is on this x86_64 emulator. No current-phone TalkBack pass is claimed. The older build's boot receiver crashed during setup; disabling that receiver on the test emulator allowed the actual TalkBack service to bind and run. This is a test-environment workaround, not an application change.

| Surface | Interaction checked |
| --- | --- |
| Sign-in | Named button, double-tap into the first-party WebView, close/back and website traversal |
| Dashboard | Heading, current lesson, course context, resume control and settings in reading order |
| Main menu | Named destinations, selected dashboard state and opening Offline courses |
| Settings | Switch names, state changes, whole-row activation and offline-management destination |
| Storage dialog | Current value and field label, explanation, Cancel and Apply limit are reachable |
| Offline courses | Storage progress, search, clearing the search and indexed course actions |
| Transfer details | Heading, selection state and saved-material information |
| Course contents | Search, clear action, expanded section state and accessible lesson choices |
| Quiz | Choice label, radio-button role and selected-state announcement after double-tap; local practice only |
| Phrase playback | Normal and slow actions announce their phrase/action label once; slow playback activates |
| Video | Initial inline play icon announces “Play video, Button”; real cached content renders in the native widget |

## Changes from the review

| Finding or requirement | Implementation |
| --- | --- |
| Preference names were spoken twice | Let native text supply ordinary labels; keep the distinct Wi-Fi accessibility label once |
| Section headings repeated their title | Keep the named expand/collapse action and completion count without a second title announcement |
| Quiz choices repeated their answer label | Expose the descriptive answer label once while preserving the row's radio/checkbox role and state |
| Phrase buttons combined a complete description with duplicate visible action text | Keep the phrase/action description once and retain the button action |
| Videos initially appeared as a separate Play video text button | Render the native 16:9 video widget immediately with a centered play icon; start playback only after activation |

Native video retains seeking, captions, retry, fullscreen, and pause on leaving the lesson. The final video regression checks that the widget is visible before playback, no separate Play video text button exists, playback waits for activation, seeking works, fullscreen opens/closes, and leaving pauses playback. Its test uses a real synthetic MP4, not a mocked player.

Final 0.4.1 utterances confirmed single preference labels with switch state, one section title with expanded state, one answer label with selected/radio state, and single normal/slow phrase-action descriptions. Whole-row settings activation continued to change and announce state. The final native-video integration checks verify real downloaded playback; native-player traversal with the older screen reader is not certified exhaustively.

## Build and visual evidence

The debug/instrumentation builds, 88 unit tests, lint and 31 Python tooling tests passed. The full synthetic emulator suite passed all 74 reported cases; opt-in connected/showcase cases are skipped in that normal run. A focused native-video test also passed after the final fullscreen background adjustment.

The capture matrix uses production components, original sample content and a real synthetic video. It covers 15 states in phone light, phone dark, 200% text, tablet, and landscape with 130% text. The video states show the initial play overlay, an active native player paused on an actual frame, and fullscreen controls. Runtime captures remain under ignored `.impeccable/review/followup-*`; public sample images have their own committed provenance. The existing DESIGN.md token system and `.impeccable/design.json` remain the visual authority; this patch extends the existing native media component and changes accessibility semantics.

Account captures, original lessons, media, session material and verbose TalkBack logs are private and are not committed. Only synthetic sample images and non-identifying verification results are suitable for publication.

All four responsive download-site checks passed at 320, 390, 768 and 1440 pixels. An independent Impeccable finish reviewer returned `ship` after inspecting the five configuration contact sheets, the required patch captures and current implementation. That verdict covers visual fidelity and the bounded implementation; the separately documented account and screen-reader checks provide their own evidence.
