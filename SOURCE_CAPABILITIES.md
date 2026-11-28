# Academy source capability report

Investigation and verification date: 28 November 2026. This report records read-only source evidence, implementation boundaries, and the completed Android integration checks against the signed-in account.

## Enrolled library

The authenticated dashboard and enrollment API exposed 44 enrolled courses. Three main theme collections provide their usual Essentials, Daily Plan, and All Courses ordering. Four auxiliary certificate/resource courses are absent from those collection cards. Their real published slugs can be discovered by matching the dashboard's enrolled course names against the public bundle catalogue, then validating returned course IDs against the enrollment API.

Using that method, all 44 actual course JSON responses were read successfully, exposing 7004 curriculum items. Observed resource types were Lesson, HtmlItem, Audio, Quiz, Survey, and Iframe. Numeric course IDs do not work as course-player slug URLs: they returned an empty HTTP 200 response during investigation. The implementation uses actual slugs and verifies complete enrollment coverage rather than accepting that empty response.

The adapter preserves curriculum lesson IDs separately from typed resource IDs, course/chapter ordering, release/payment restrictions, current-lesson identity, and explicitly completed remote records. Viewing a lesson does not count as completion. Survey and unsupported external types lead to their original online lesson.

## Learning content

| Capability | Source evidence and implementation |
| --- | --- |
| Audio | Main audio uses ordinary progressive MP3 playback. Among 12 sampled lessons across four courses, 10 had the website export flag enabled and two Unit 1 samples had it disabled. Both disabled samples returned ordinary MP3 bytes (HTTP 206, audio/mpeg) and loaded successfully in the browser audio decoder with a real duration. The adapter preserves the original flag in sourceAudioDownloadEnabled while audioDownloadable reports authorised app-private progressive MP3 caching. Explicitly protected or unverified stream formats are not enabled merely because they have a playback URL. A range GET succeeded where HEAD did not. |
| Soundboards | Both newer and older samples use HTML phrase tables containing normal/slow audio. The parser emits native phrase relationships and all media/image dependencies, removes the duplicate media table from HTML, and retains teaching notes. |
| Teaching HTML | Scripts, forms, embeds, event handlers, unsafe URLs, and executable CSS are removed. Teaching text, images, lists, tables, emphasis, and inline quiz audio are preserved. |
| Quiz practice | The sampled quiz has ordered questions/choices and credit values in the client-readable base64 digit/boolean/digit format. Valid single/multiple-choice structures can be practised locally; an unknown credit format disables grading, while unknown question structures fall back online. All prompt/choice/explanation media is included as dependencies. |
| External forms | Daily Plan includes Google Forms. These remain online links. No external form submission or official quiz write is performed by the source adapter. |
| Official progress | Completed records can be imported from the enrollment response. Official completion writes are not implemented or inferred from local study activity. |

## Native video and private offline playback

The original website download-button flag and technical native playback capability are separate facts. Six previously sampled video lessons had the website's downloadable flag disabled. That flag alone did not establish that private native playback or caching was technically impossible.

A read-only check of the enrolled original viewer found ordinary Wistia playback metadata. The sampled media declared protected=false and exposed five public, completed progressive MP4 playback variants. A normal 1 KiB range GET against one playback variant returned HTTP 206 with video/mp4 content. No DRM, access control, or encrypted media mechanism was bypassed.

Under the user's explicit request for private offline study, the adapter now resolves only those ordinary unprotected public completed variants. It prefers the highest useful resolution up to 720p/1280 pixels wide, avoids original master files, and retains the original viewer as a fallback when a compatible source is unavailable. The original source flag is preserved in sourceVideoDownloadEnabled; downloadableVideo reports the availability of the app's private offline playback source. This does not expose a share/export feature or enable the website's own download button.

The [published Academy terms](https://www.rachelsenglishacademy.com/pages/terms), updated 25 September 2025, restrict redistribution and unauthorised use of branding. No explicit private offline-cache clause was found in that page. That observation is not a legal conclusion or a grant of additional rights; the implementation remains personal account access with app-private media storage.

## Captions

The sampled Wistia metadata contains an embedded plain transcript without timing. It is not converted into invented timed captions. For declared caption languages, the normal Wistia VTT endpoint was checked: the sample returned HTTP 200, text/vtt, a WEBVTT header, and real cue timestamps. The adapter validates that format before exposing a CAPTION asset. The media layer can download and attach these actual timed tracks; missing captions do not prevent the video itself from opening.

## Session and transport

ThinkificSource uses the native WebView's default user agent, first-party CookieManager session cookies, and HTTPS. Academy cookies are sent only to the exact Academy origin; video metadata and captions are requested without Academy credentials. Known-host HTTP redirects are upgraded to HTTPS because the observed sign-in flow can emit such a redirect. Cookie presence is only a session candidate; a parsed authenticated current_user identity is required before a successful library import.

Source errors distinguish an unavailable network, authentication/access failure, and an unsupported or changed contract. The source preserves coroutine cancellation and does not log response bodies, credentials, cookies, or resolved paid media URLs. No account data, copied paid lessons, or course media is bundled with the app or committed to this repository.

## Automated verification

The coordinator's final unit suite passed all 55 tests, including 23 source parser/resolver tests. The build and lint checks also passed. Synthetic source tests cover account identity extraction, authentication absence, course/resource ID separation, restrictions/order, remote completion rules, collection/catalogue discovery, soundboard pairing, HTML sanitisation, source download flags, quiz dependencies/credit formats, unsafe URLs, unprotected progressive-video selection, protected/unknown fallback, trusted metadata hosts, and real timed-caption format detection.

The opt-in connected Android tests then exercised the actual signed-in application repository, WorkManager downloads, persisted Room state, and Media3 playback. They used no bundled account or paid-content fixtures and did not submit quizzes or write official completion.

| Android check | Observed result |
| --- | --- |
| Live library and native source resolution | Imported all 44 enrolled courses and 7004 curriculum items. Resolved an ordinary native MP4 source and one actual timed VTT caption track. |
| Complete section package | Downloaded the complete nine-lesson quiz section plus one adjacent normal/slow soundboard: ten selected lessons, 76 required assets, 78,620,614 bytes, durable READY status. |
| Real pause and resume | Paused the active WorkManager transfer after 25,077 bytes. Progress remained stable while PAUSED; a separate Room-backed repository read back the committed pause state. Resume completed the same package. |
| Cold start with networking disabled | After force-stop and actual network disablement, restored the saved account, lesson payloads, READY package, and quiz. All 76 required files passed size and SHA integrity checks. A downloaded video decoded a real frame; Media3 played the video, lesson audio, and both normal/slow phrase clips, and exposed the downloaded caption track. No lesson completion was written. |
| Final APK offline repeat | Repeated the cold-start offline check with the final APK; the same 76 files and native video/audio/practice playback passed. |

The coordinator retained the execution evidence in `/tmp/rachel-connected-tests.log`, `/tmp/rachel-offline-tests.log`, and `/tmp/rachel-final-offline-tests.log`. Connected cases require the explicit `connected=true` instrumentation argument; the offline case requires `offline=true` and verifies that device networking is actually disabled. Opposite-mode cases are skipped. These results establish the tested package and playback paths; unsupported external forms, protected media, and unavailable source variants retain their documented online fallback.
