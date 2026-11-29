# Android screen and interaction plan

Read the [product context](PRODUCT.md), [app behavior](APP_BEHAVIOR.md), and [visual design system](DESIGN.md) first. This specifies where each element goes, what it does, and how it behaves when data or connectivity is missing. It includes implementation decisions made during development; [UI_CONTROL_AUDIT.md](UI_CONTROL_AUDIT.md) records actual code coverage and verification separately. Code and an APK do not by themselves prove every interaction is ready.

## Current implementation — 0.4.0

The current-lesson dashboard has direct collection and Offline courses shortcuts. Offline courses is also in the main drawer and opens indexed courses directly. Settings puts offline preferences before account links. Whole preference rows are actionable, answer rows expose selected state, and navigating between lessons or back to a course does not duplicate Back history. System dark appearance and system font scaling apply to native screens and lesson HTML.

The automatic-saving design in APP_BEHAVIOR.md and the actual review in UI_REDESIGN_AUDIT.md take precedence over older download-selection proposals below. The original control inventory is retained for traceability.

## Shared layout

Use a 56 dp minimum top bar, 24 dp horizontal library content padding (16 dp in the lesson player), 8 dp spacing increments, and 48 dp minimum interactive targets. Content and controls expand with large text. A fixed footer must reserve matching space in the scrolling content and sit above Android navigation insets.

On phones, the menu opens a drawer over the current screen. On wide windows, starting at a proposed 840 dp available width, show a 280–320 dp navigation or curriculum panel beside the main content. Validate that threshold with long lesson titles and large text; fall back to the drawer when the panes cannot fit. Fullscreen playback temporarily hides navigation and lesson chrome.

Preserve the website's two contexts: dashboard navigation on library screens and curriculum navigation inside a course. Keep themed reading surfaces, green actions, tonal curriculum rows, progress indicators, and the selected lesson highlight. The current app uses a compact dark green native header, Montserrat library headings, Source Sans body text, and Source Sans throughout the lesson player. Course artwork resolves to its app-private saved file when available, with a plain titled fallback if an image cannot load.

## Navigation map

```mermaid
flowchart TD
    A[Sign in] --> B[My Dashboard]
    B --> C[Essentials / Daily Plan / All Courses]
    B --> D[Current lesson]
    C --> E[Course contents]
    C --> D
    E --> D
    D --> F[Curriculum drawer]
    F --> D
    E --> G[Download selection]
    D --> G
    G --> H[Downloads]
    H --> E
    D --> I[Record yourself]
    B --> J[Account and Help]
    B --> K[Community / Live Events website]
```

The main drawer is available from every library screen. Go to Dashboard is available inside the curriculum drawer. Downloads does not create a duplicate course library: its items lead back to the same course and lesson screens.

## 1. Sign in and returning offline

Show the Academy name, a short explanation of account access, and Sign in to Academy. The current implementation opens the Academy's real sign-in form in a first-party WebView and uses its authenticated session for course access. Do not place a second password collection form in native UI. A school-installed OAuth integration would be a separate supported route if available.

After authentication, show Importing your courses and actual activity while the initial library metadata loads. If this fails, offer Retry and Sign out. Do not display sample courses as if they belong to the user.

| ID | Element | Action and visible result |
| --- | --- | --- |
| U1 | Sign in to Academy / Sign in again | Start the validated authentication flow; success imports or refreshes the real account library and restores the intended destination. Cancellation returns to the prior screen. |
| U2 | Retry initial import | Retry the actual library request; authentication failures offer U1, and connection failures retain a usable explanation. |
| U3 | Sign out after failed initial import | Clear the incomplete connection and return to sign-in without inventing an empty successful library. |

On later launches, show locally stored content immediately. If the session has expired, downloaded content remains accessible subject to the verified entitlement policy. Reauthentication is requested when the user invokes an online operation. There is no sign-in wall on every offline launch.

## 2. My Dashboard and main menu

Phone layout:

```text
[Menu]  Rachel's English Academy       [Account]

Welcome, <name>

My Current Lesson
[course cover]  Course title
                Current lesson title
                Resume Course
                Course contents

My Latest Activity
[real recent course / lesson entries]

[mini-player only while background audio exists]
```

The welcome block is compact. The current lesson precedes recent activity, matching the website's emphasis. If no lesson has been started, the primary card points to the first eligible Essentials lesson with Start Course. The recent list is absent when empty; it is not populated with recommendations disguised as history.

The drawer lists My Dashboard, Essentials, Daily Plan, All Courses, Downloads, Community, Live Events, and Account & Help, in that order. Show the current destination with a text-and-background selection state. Community and Live Events have a small external-link indicator and open the inspected online destinations. The drawer closes after selection and returns focus to the destination heading.

| ID | Element | Action and visible result |
| --- | --- | --- |
| N1 | Menu / close / outside scrim / Back | Open or dismiss the drawer without changing the selected course or playback. |
| N2 | Learning destination | Open the corresponding collection; My Dashboard restores its remembered scroll position. |
| N3 | Downloads | Open download management, including a useful empty state. |
| N4 | Community / Live Events | Open the existing Circle destination. Offline: explain Internet required and offer Back; do not open an empty web panel. |
| N5 | Account icon / Account & Help | Open the same account and app preferences screen. |
| D1 | Course cover, title, Start Course / Resume Course | Open the same current or first eligible lesson. Active hit regions do not overlap Course contents. |
| D2 | Course contents | Open the course overview without starting another lesson. |
| D3 | Recent lesson entry | Reopen that actual lesson at its saved position. |

For an initial sign-in import failure, retain Retry. With cached data, refresh automatically while the app is in the foreground and has validated internet access. Refresh metadata after 15 minutes, retry temporary failures after one minute, and keep saved courses usable offline without a manual refresh control. Device-only current-lesson changes are labelled On this device when Academy synchronisation is unavailable.

## 3. Essentials, Daily Plan, and All Courses

Place the collection title under the top bar, followed by Search courses and the ordered course cards. Essentials keeps its module sequence. Daily Plan keeps its unit sequence and section names. All Courses keeps the imported grouping/order; do not alphabetise sequences into the wrong learning order.

Each card contains the original cover when available, title, short source description, actual progress with its origin label, Start Course or Resume Course, and Course contents. A download status line appears only when downloads exist. Missing artwork uses a plain titled surface, not a stock illustration. A finished course offers Review course.

| ID | Element | Action and visible result |
| --- | --- | --- |
| C1 | Search courses | Filter the current collection's indexed course titles as text changes. Clear restores the list; zero results names the query. Search works offline against indexed data. |
| C2 | Course card actions | Same behaviour as D1 and D2. A finished course offers Review course rather than pretending there is an unfinished current lesson. |
| C3 | Automatic library updates | Fetch due metadata on foreground or connectivity recovery and periodically while online. Retry transient failures automatically, preserve local progress, and retain Sign in again for session recovery. |

Do not add category chips, sorting controls, notification bells, or filters unless a real use case and working data source are added to this plan.

## 4. Course contents

At the top: course title, source description, progress, Resume Course or Start Course, and Download materials. Below: section headers with completed/total counts and expandable ordered lesson rows. The overview and curriculum drawer share the same row design and search behaviour.

Each lesson row shows its title, content type, source duration when known, completion marker, and downloaded/online-only state. Soundboards retain their source lesson position but can use the more helpful Soundboard label. A prerequisite or access restriction includes its reason. Completion and download markers are separate indicators.

| ID | Element | Action and visible result |
| --- | --- | --- |
| O1 | Section header and chevron | Expand/collapse that section; preserve the state and announce it for accessibility. |
| O2 | Lesson row | Open that lesson. Offline, show the actual locally available portion immediately, with missing-media explanations beside the affected material. When no lesson content is saved, show the connection requirement and Back to course contents. This keeps available study content reachable without an extra reveal step. |
| O3 | Search by lesson title | Filter matching rows while preserving section context. Query changes expand matching sections; their chevrons must still collapse them. Clearing restores pre-search expanded sections and list position. |
| O4 | Download materials | Open the selection sheet described in screen 8. If no downloadable material exists, replace the action with explanatory status text. |
| O5 | Start / Resume / Review course | Open the correct eligible lesson or the last reviewed lesson for a completed course. |

## 5. Lesson player and curriculum

Phone layout:

```text
[Curriculum]  Rachel's English Academy
Lesson title
[Download lesson, only for available material]
------------------------------------------------
Scrollable lesson content:
  media / teaching images / text / soundboard
  recording action where appropriate
------------------------------------------------
[mini-player only if its player is off this screen]
[             Complete & Continue             ]
```

The lesson title remains available above the scrolling content. The dark green primary footer remains reachable. Preserve the source content order and lesson illustrations; scale large banners to fit without replacing teaching material with generic cards.

On tablets, the left curriculum starts with Go to Dashboard, course title and progress, Search by lesson title, and expandable sections. On phones, Curriculum opens the equivalent panel, automatically revealing the selected lesson. Selecting a lesson closes the drawer and updates the title and content. Keep a single navigation history; the overview and drawer must not create competing current lessons.

| ID | Element | Action and visible result |
| --- | --- | --- |
| L1 | Curriculum | Open/close the course panel; search, sections, and rows behave as O1–O3. |
| L2 | Go to Dashboard | Return to My Dashboard while retaining playback and course positions. |
| L3 | Download lesson | Open a lesson-scoped selection sheet. The download manager reuses an identical existing selection; Downloads shows its actual status and recovery controls. |
| L4 | Complete & Continue | Persist explicit local study completion before advancing. Show On this device or a verified sync state. The final lesson returns to the overview. For supported quizzes, use their Finish practice flow and show an explicit Continue action after results; do not bypass official pass requirements. |
| L5 | Lesson content link | Resolve an Academy lesson link internally when its target is known. Otherwise open the original URL online. Offline missing targets show their actual availability. |
| L6 | Open original lesson | Open the website lesson when a content type is unsupported, an online form is needed, or the user chooses the website. Offline: explain the connection requirement. |

Back closes a drawer or fullscreen player first. Leaving a playing video pauses it and saves position. Audio can continue with the visible media session. No completion is triggered by Back, a download, or playback ending.

### Video and audio

Place the player where the website places it, followed by the source transcript/description. Supported ordinary unprotected MP4 sources play natively online and from their app-private file after download. The website's separate export/download-button flag does not determine this playback capability. Keep seeking and speed in player controls rather than adding a separate tools dashboard.

| ID | Element | Action and visible result |
| --- | --- | --- |
| M1 | Play / Pause | Start or pause the loaded media; show buffering only during actual buffering. Offline playback selects the verified local asset. |
| M2 | Seek bar / time | Seek within available media; preserve position. Disable seeking with a visible explanation for a non-seekable source. |
| M3 | Speed | Open the supported speed choices and show the active value. Do not show native speed controls over an external viewer that cannot honour them. |
| M4 | Repeat, for audio | Toggle repeat off/on for the current track. Keep the setting visible; default off. |
| M5 | Fullscreen / captions, for video | Enter/leave fullscreen; choose actual supplied timed caption tracks. Saved VTT files work offline. Hide captions when no tracks exist; do not invent timing from a plain transcript. External viewers use their own working controls. |
| M6 | Mini-player title / Play-Pause / Close | Reopen the playing lesson, control its playback, or stop and dismiss the player. Never show an empty mini-player. |

For a supported video that is not saved yet, show Download required for offline playback and offer the real material-selection action. After download, playback resolves the local video and available caption files. If a compatible native source cannot be resolved, retain Watch video online and explain that this particular source still needs internet. Do not describe all videos as streaming-only because their website export buttons are disabled. A media error offers Retry for transient failure or Sign in again for expired access, while retaining the surrounding lesson text.

### Soundboard

Retain the website's phrase/normal/slow structure. On a narrow phone each phrase is a compact row with its text above or beside two sufficiently large controls:

```text
Phrase text
[Play normal]       [Play slow]
```

Place the selected phrase status and Repeat clip immediately above the phrase list. Before a phrase is selected, Repeat clip is disabled with Select a phrase first. Place Record yourself directly below that status, keeping the current phrase context visible when its recording sheet opens.

| ID | Element | Action and visible result |
| --- | --- | --- |
| S1 | Play normal / Play slow | Play the selected original clip; the active control becomes Stop. Stop the previous clip before starting another. Labels identify both phrase and version to a screen reader. |
| S2 | Repeat clip | Repeat the selected clip until stopped. Changing phrases transfers the selection, not overlapping audio. |
| S3 | Record yourself | Open recording for the selected phrase, or for the lesson when no phrase is selected. |

If one version was not downloaded, show its specific unavailable state. Never mark the whole soundboard ready while a required normal or slow clip is missing.

## 6. Record yourself

Use a full-height sheet on phones, with the lesson/phrase title, original playback, Record, elapsed recording time, and saved takes for this lesson. Keep this within the lesson context rather than adding a recording dashboard to main navigation.

| ID | Element | Action and visible result |
| --- | --- | --- |
| R1 | Record | Request microphone access if needed, stop original playback, then start a real local recording. Replace Record with Stop and a running elapsed time. |
| R2 | Stop | Finalise the recording, persist it, and add it to the take list. Zero-length or failed recordings show an error instead of a playable fake take. |
| R3 | Listen to original / Listen to recording | Play the selected real source; stop the other source first. Hide original comparison when no compatible original source exists. |
| R4 | Delete take | Ask to delete that named take, then remove only its local file and metadata. Cancel leaves it intact. |
| R5 | Close / Back | Close immediately when idle. During recording, offer Stop and save or Discard recording; do not lose it silently. |
| R6 | Open microphone settings | Offered after permanent permission denial; open Android settings. The rest of the lesson remains usable. |

Pause recording safely on interruption and show the actual saved outcome. Do not record while the app is in the background in the initial version. A saved take is private until an explicit future export feature is specified.

## 7. Quiz practice and external forms

Show the lesson title, Question x of y, the original prompt and media, answer choices, and Confirm. Once confirmed, show available explanation/feedback and Next. The final screen contains the real local practice result, Retry practice, and Continue. Label it Practice result on this device.

| ID | Element | Action and visible result |
| --- | --- | --- |
| Q1 | Answer choice | Select the allowed number of answers using the source question rules; show selected state. |
| Q2 | Confirm | Enabled only for a valid selection. Save the local answer and reveal supported feedback; prevent repeated submission of the same answer. |
| Q3 | Next / Finish practice | Advance or save the completed local attempt. The results screen distinguishes locally graded results from official Academy grades. |
| Q4 | Retry practice | Start a new local attempt with cleared choices and the previous result retained. |
| Q5 | Continue | Advance to the next eligible lesson. It does not claim official quiz submission. |
| Q6 | Back during an attempt | Preserve the local attempt so it can be resumed; explain any online-only attempt limitation before leaving. |

Native quiz controls appear only for question and grading types the importer supports. Missing required media prevents starting offline and lists what is missing.

For Google Forms and other external embeds, show the source title and Open form online. A separate local practice log may offer Log practice time and Save with an actual duration field and local history. It must say This does not submit the Academy form. Form submission is never queued as though it were a supported native operation.

| ID | Element | Action and visible result |
| --- | --- | --- |
| Q7 | Open form online | Open the actual source URL; offline, show Internet required and Back. |
| Q8 | Log practice time / duration / Save / Cancel | Open the local log form, validate a positive duration, persist a lesson-linked entry, and show it in local history. Cancel closes without saving. This optional group appears only when local logging is implemented. |

## 8. Download selection and Downloads

The selection sheet starts with the course/lesson title and selectable sections/lessons. Audio and practice materials are the base selection. If selected lessons include video, expose Include videos where offline playback is available even before those lessons have been opened. This records intent; the planner resolves each actual source and reports what could be saved. Never invent an available-video count from a course title or website export flag.

The sheet's explanation, material options, and lesson list scroll below its heading. Cancel and Download selected stay in a reachable footer, with the per-download mobile-data option above them. Present a real size estimate or Size not yet known. Video size remains unknown until relevant source assets and lengths are known; a partially known estimate is not presented as the whole course size.

If materials require other assets, the selection includes those dependencies automatically and explains the resulting size. Metadata download is distinct from complete lesson readiness.

| ID | Element | Action and visible result |
| --- | --- | --- |
| T1 | Section / lesson checkbox | Include or exclude the corresponding material; update counts, dependencies, and estimated bytes. Indeterminate state represents partial section selection. |
| T2 | Include videos where offline playback is available | Toggle video intent for the selected lessons while retaining base audio/practice materials. Unknown video metadata is checked by the planner, including older cached source verdicts. The website's export-button flag is preserved separately. |
| T3 | Download selected | Enabled for a nonempty eligible selection. Check the actual sources and storage, enqueue durable jobs, close to download progress, and show any connection requirement. A native video is saved privately inside the app rather than exposed through a file-export control. |
| T4 | Use mobile data for this download | Explicitly override Wi-Fi only for the selected job; show its size and preserve the global preference. |
| T5 | Close / Cancel selection | Dismiss without starting downloads or modifying existing downloads. |

The Downloads screen shows active jobs first, followed by stored course materials. Each entry contains title, covered lesson/material counts, actual bytes/progress, and a plain state. Tapping an entry opens details with lesson-level coverage and the following contextual controls:

| ID | Element | Action and visible result |
| --- | --- | --- |
| T6 | Pause / Resume | Persist the chosen state and stop/resume network transfer; incomplete material remains labelled incomplete. |
| T7 | Cancel download | Cancel the pending selection and clean partial assets no other job needs. Previously ready materials remain. |
| T8 | Retry | Resume recoverable failed transfers; expired authentication instead offers Sign in again. Preserve successful assets. |
| T9 | Remove downloaded materials | Show the actual space that can be reclaimed and request deletion confirmation. Remove only selected offline assets, preserving shared assets, progress, and recordings. |
| T10 | Open course / lesson | Open its normal overview/player, using local content when ready. |
| T11 | Browse courses, in the empty state | Open All Courses. An empty screen does not show fake download entries. |

A low-storage failure offers management/removal of stored material and Open Android storage settings. Download details identify known materials using their lesson, kind, and phrase/normal/slow variant where available; they do not expose raw media URLs or opaque asset IDs. Large detail lists can show a subset with a working Show all action. A corrupt or otherwise selected known asset offers Redownload for that asset. A partial course states which materials are saved and which are not. Course rows distinguish actual saved video files from available online video.

| ID | Element | Action and visible result |
| --- | --- | --- |
| T12 | Manage downloads / Open Android storage settings | Open this app's Downloads screen or the available Android storage-settings destination. If the specific settings intent is unavailable, open app settings. |
| T13 | Redownload | In a task's material details, invalidate the selected known asset, resolve a current source URL, and queue its replacement while preserving unrelated assets. The replacement's actual transfer state remains visible through the task. |

## 9. Account and Help

Separate Academy account actions from app storage preferences in two labelled groups. Show the connected account identity only when available from the authenticated session.

| ID | Element | Action and visible result |
| --- | --- | --- |
| A1 | My Account / Your Subscription / Open Academy website | Open the corresponding existing website destination online. Billing changes happen there. |
| A2 | Contact Academy support | Open the email app addressed to the inspected Academy support address; if no email handler exists, allow copying the address. |
| A3 | Wi-Fi only switch | Persist the actual network constraint; apply it to queued transfers and explain when an active job will pause. |
| A4 | Download storage limit | Choose a limit and enforce it before new transfers. A limit below current usage explains the conflict and offers Manage downloads; it does not silently delete material. |
| A5 | Automatic library updates / Sign in again | Explain automatic metadata updates and start the actual sign-in flow for session recovery. There is no manual refresh button or always-spinning sync icon. |
| A6 | Sign out | Confirm the account action and whether to remove its downloaded course materials. Clear credentials and isolate all remaining data by account; retained materials are accessible again only to that account. Keep recordings/history unless explicitly selected for deletion. |

Offline launches while still signed in retain access to downloaded content. Explicit sign-out is a separate user action and returns to sign-in. Confirmation dialogs are reserved for destructive user actions and recording-loss decisions, not every normal tap.

## Cross-screen state and accessibility checks

- Loading displays real pending work. Cached screens remain readable during refresh. Timeouts lead to recovery actions, not indefinite spinners.
- Disabled controls have an adjacent reason, such as Download required or Select an answer. Optional unsupported controls are omitted.
- Download readiness, local study completion, and official Academy completion use separate text labels and icons.
- Error messages preserve the current lesson and entered work. Reauthentication does not reset the course position.
- Keyboard focus and screen-reader focus move to the new heading, question, result, or error. Drawers and sheets trap focus until dismissed.
- Large text must not clip lesson names, answer choices, Normal/Slow controls, or the completion footer. Portrait, landscape, split-screen, and system Back are part of acceptance testing.
- Each visible control maps to an ID above. Adding an element requires adding its action, data source, state behaviour, and verification case; an attractive placeholder is not sufficient.
