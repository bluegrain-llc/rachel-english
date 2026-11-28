# CI/CD speed plan

## Baseline

Measured on 2026-11-28 before these changes. Durations include queue and job
startup time; runner and network variation make single-run comparisons approximate.

| Run | Scope | Total | Build job | Device job |
| --- | --- | --- | --- | --- |
| [46176417806](https://github.com/bluegrain-llc/rachel-english/actions/runs/46176417806) | PR | 4m57s | 3m25s | 4m53s |
| [46177034100](https://github.com/bluegrain-llc/rachel-english/actions/runs/46177034100) | PR | 4m59s | 3m21s | 4m55s |
| [46177992944](https://github.com/bluegrain-llc/rachel-english/actions/runs/46177992944) | PR | 6m33s | 5m29s | 6m29s |
| [46178603072](https://github.com/bluegrain-llc/rachel-english/actions/runs/46178603072) | main | 6m40s | 4m53s | 6m36s |

The latest signed release, [46177605873](https://github.com/bluegrain-llc/rachel-english/actions/runs/46177605873),
took 10m42s, including 4m51s for signing, verification and publication.
Website publication alone took 54s in [46178645552](https://github.com/bluegrain-llc/rachel-english/actions/runs/46178645552).

The build job spends 25–52s installing and running Chromium before starting
Gradle. Both Android jobs compile debug and instrumentation code independently.
Gradle task output caching is disabled. The basic Gradle Actions provider restores
no state on the most recent main run, so merely adding a cache flag is insufficient.

## Stages

1. **Separate website checks.** Run Python tooling tests, signed-APK website
   verification, four Chromium viewport checks and site artifacts in their own
   parallel job. Preserve Android job names, commands and reports. Cancel superseded
   PR runs, with separate concurrency groups for reusable release checks.
   Acceptance: all three jobs pass on the PR commit; inspect the merge run too.
2. **Reuse Android build work.** Enable Gradle task output caching and repair
   cross-run cache reuse if needed. Only trusted main runs populate the shared
   cache; PRs restore it read-only. Use per-commit, per-job cache keys with
   dependency-hash and job fallback prefixes so entries refresh after source
   changes instead of retaining the first build forever. Keep cache misses functional, emulator tests executing, and signing
   builds isolated with their existing clean/no-cache verification.
   Acceptance: complete Android tests and lint pass on cold and warm hosted runs;
   logs show restored state and cached tasks; compare build and device times.
3. **Scope Android checks to relevant changes.** Skip Android work only when every
   changed path is explicitly known to affect the website or documentation alone.
   Unknown paths, app/build changes, release metadata and workflow changes must
   run the full suite. Manual and reusable release checks always run the full suite.
   Keep website/tooling tests running and provide one always-evaluated CI gate.
   Acceptance: classifier regression tests, a real full-suite PR run and a real
   website/documentation-only PR run all pass before merge.

Each stage has its own PR and merges only after the current commit passes all
applicable checks. Revert a stage PR to roll it back. Do not weaken signing,
artifact provenance, unit/lint coverage or Android 36 device coverage to save time.
Do not publish a new app release just to benchmark these workflow changes.

## Follow-up measurements

Record PR and main run links, total time, Gradle build time, emulator time and
cache hits for each stage. Separate cold-cache costs from warm-cache results.
Avoid emulator snapshot caching, extra shards or larger runners until these
measurements show that their transfer, scheduling or billing cost is justified.

The cache implementation follows [Gradle task caching](https://docs.gradle.org/8.13/userguide/build_cache.html)
and [GitHub cache key matching](https://docs.github.com/en/actions/reference/workflows-and-actions/dependency-caching).
The pinned Gradle action's basic provider uses a dependency-only immutable key
with no fallback keys. Its first cache entry cannot gain new task outputs, and
a build-script change produces a cold cache. Stage 2 uses the pinned open-source
Actions restore/save actions and leaves setup-gradle responsible for wrapper
validation and build reporting with its external-cache mode.
