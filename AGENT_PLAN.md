# Parallel implementation assignments

The coordinator and at most four workers run concurrently (five agents total). Each worker owns its listed files, coordinates through the shared contracts, and preserves changes made by others.

| Agent | Ownership | Deliverable |
| --- | --- | --- |
| Coordinator | Build, manifest, application wiring, shared models/repository, emulator/device verification, integration fixes | Installable app and end-to-end evidence |
| Source integration | `data/source/` and its tests | Real enrolled library, authenticated typed content parsing, asset and capability discovery |
| Offline downloads | `data/download/` and its tests | Durable selected-material downloads, recovery, completeness, removal, storage/network controls |
| Lesson and practice | `ui/lesson/`, `media/` and their tests | Lesson rendering, playback, soundboards, quizzes, recording |
| Library and app UI | `ui/library/`, `ui/components/`, `ui/theme/` | Dashboard, course collections/contents, downloads/account screens, website-like styling |

Shared interfaces are defined in `app/src/main/java/com/rachelenglish/companion/domain/Models.kt` and `data/AcademyRepository.kt`. The coordinator owns those files. Workers request additive contract changes instead of editing shared contracts concurrently.

Delivery proceeds through integration proof, connected UI, durable offline study, then complete control verification and APK packaging. Build/test failures and uncovered interactions return to the owning worker. Full offline-video readiness remains subject to an available source; no download or sync capability is fabricated.
